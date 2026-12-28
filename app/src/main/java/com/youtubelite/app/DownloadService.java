package com.youtubelite.app;

import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

/** One foreground worker. Each job is private to the app, resumable and independently retryable. */
public final class DownloadService extends Service {
    private static final String CHANNEL="premium_files";
    private static final int NOTE=193;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean destroyed;
    static volatile String activeKey="",progressText="";
    private boolean arabic;
    private long lastNotice;
    private volatile String current="";
    private static SharedPreferences db(Context c){return c.getSharedPreferences("premium_downloads",MODE_PRIVATE);}
    static synchronized List<JSONObject> jobs(Context c){
        List<JSONObject> result=new ArrayList<>();
        for(Object value:db(c).getAll().values())try{result.add(new JSONObject((String)value));}catch(Exception ignored){}
        result.sort((x,y)->Long.compare(x.optLong("order"),y.optLong("order")));
        return result;
    }
    static synchronized void enqueue(Context c,List<JSONObject> jobs){
        SharedPreferences.Editor e=db(c).edit();long now=System.currentTimeMillis()*1000L;
        for(JSONObject j:jobs)try{j.put("order",now++);e.putString(j.getString("key"),j.toString());}catch(JSONException ignored){}
        e.apply();wake(c);
    }
    static void recover(Context c){
        if(!activeKey.isEmpty())return;
        for(JSONObject j:jobs(c))if("queued".equals(j.optString("status"))){wake(c);return;}
    }
    private static void wake(Context c){
        try{c.startForegroundService(new Intent(c,DownloadService.class));}
        catch(RuntimeException e){
            for(JSONObject j:jobs(c))if("queued".equals(j.optString("status")))
                finishJob(c,j,"failed",j.optBoolean("ar")?"افتح التطبيق وأعد المحاولة":"Open the app to retry");
        }
    }
    private static JSONObject lookup(Context c,String key){
        try{return new JSONObject(db(c).getString(key,""));}catch(Exception ignored){return null;}
    }
    static synchronized void remove(Context c,String key){
        if(!key.matches("[a-f0-9-]{36}"))return;
        db(c).edit().remove(key).apply();
        for(String suffix:new String[]{".part",".audio",".mux",".part.etag",".audio.etag",".part.ready",".audio.ready"})
            new File(c.getFilesDir(),key+suffix).delete();
    }
    static synchronized void change(Context c,String key,String state){
        JSONObject j=lookup(c,key);
        if(j==null||"done".equals(j.optString("status")))return;
        try{
            j.put("status",state);
            db(c).edit().putString(key,j.toString()).apply();
            if("queued".equals(state))wake(c);
        }catch(JSONException ignored){}
    }
    private static synchronized void finishJob(Context c,JSONObject j,String state,String reason){
        try{
            String key=j.getString("key");JSONObject original=lookup(c,key);
            if(original==null||(!"done".equals(state)&&!"queued".equals(original.optString("status"))))return;
            if("done".equals(state)){j.remove("url");j.remove("audio");}
            j.put("status",state).put("reason",reason);
            db(c).edit().putString(key,j.toString()).apply();
        }catch(Exception ignored){}
    }
    private static final class Halt extends IOException {}
    private void check()throws Halt{
        JSONObject j=lookup(this,current);
        if(destroyed||Thread.currentThread().isInterrupted()||j==null||!"queued".equals(j.optString("status")))throw new Halt();
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Downloads",NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notice(String title,String text,int percent){
        PendingIntent open=PendingIntent.getActivity(this,223,new Intent(this,MainActivity.class).setAction("com.youtubelite.premium.DOWNLOADS"),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setOnlyAlertOnce(true)
            .setOngoing(true).setProgress(100,Math.max(0,percent),percent<0);
        if(!current.isEmpty()){
            Intent pause=new Intent(this,DownloadService.class).setAction("pause").putExtra("key",current);
            PendingIntent p=PendingIntent.getService(this,224,pause,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,arabic?"إيقاف مؤقت":"Pause",p).build());
        }
        return b.build();
    }
    private void progress(String title,String text,int percent){
        progressText=percent<0?text:percent+"%  ·  "+text;
        getSystemService(NotificationManager.class).notify(NOTE,notice(title,text,percent));
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i!=null&&"pause".equals(i.getAction())){
            String k=i.getStringExtra("key");
            if(k!=null)change(this,k,"paused");
        }
        startForeground(NOTE,notice("Premium","Downloads",-1));
        worker.execute(()->{
            try{
                for(JSONObject j:jobs(this)){
                    if(destroyed)break;
                    if(!"queued".equals(j.optString("status")))continue;
                    JSONObject fresh=lookup(this,j.optString("key"));
                    if(fresh==null||!"queued".equals(fresh.optString("status")))continue;
                    j=fresh;
                    current=j.optString("key");
                    try{
                        check();
                        arabic=j.optBoolean("ar");
                        progressText="";activeKey=current;lastNotice=0;
                        process(j);
                    }catch(Halt ignored){}
                    catch(Exception e){
                        boolean ar=j.optBoolean("ar");
                        String message=e instanceof NoFile?(ar?"يوتيوب يوفّر بثًا فقط لهذا الفيديو. افتحه واختر الحفظ أثناء التشغيل.":"Streaming only. Open the video and choose Save during playback."):
                            e instanceof NoSpace?(ar?"المساحة غير كافية":"Insufficient storage"):
                            e instanceof SourceMissing?(ar?"لا يوجد ملف مباشر متاح":"No direct stream available"):
                            e instanceof Unsupported?(ar?"صيغة غير مدعومة":"Unsupported media"):
                            (ar?"تحقق من الاتصال والمساحة أو افتح الفيديو مجددًا":"Check network and storage or reopen video");
                        finishJob(this,j,"failed",message);
                    }
                }
            }finally{if(current.equals(activeKey)){activeKey="";progressText="";}current="";if(!destroyed)stopSelfResult(startId);}
        });
        return START_STICKY;
    }
    @Override public void onDestroy(){destroyed=true;worker.shutdownNow();stopForeground(true);super.onDestroy();}

    private static final class SourceMissing extends IOException {}
    private static final class NoFile extends IOException {}
    private static final class NoSpace extends IOException {}
    private static final class Unsupported extends IOException {}
    private static boolean publicAddress(String host)throws IOException{
        for(InetAddress ip:InetAddress.getAllByName(host)){
            if(ip.isLoopbackAddress()||ip.isLinkLocalAddress()||ip.isSiteLocalAddress()||ip.isAnyLocalAddress()||ip.isMulticastAddress())return false;
            byte[] bytes=ip.getAddress();
            if(bytes.length==16&&(bytes[0]&254)==252)return false;
        }
        return true;
    }
    private HttpURLConnection connect(String raw,long offset,String etag,boolean page)throws IOException{
        URL dest=new URL(raw);
        for(int n=0;n<6;n++){
            check();
            if(!Downloads.https(dest.toString(),false)||!publicAddress(dest.getHost()))throw new SourceMissing();
            if(page&&!dest.getHost().equals("www.youtube.com")&&!dest.getHost().equals("m.youtube.com"))throw new SourceMissing();
            HttpURLConnection c=(HttpURLConnection)dest.openConnection();
            c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);c.setRequestProperty("Accept-Encoding","identity");
            if(offset>0){c.setRequestProperty("Range","bytes="+offset+"-");c.setRequestProperty("If-Range",etag);}
            try{
                int status=c.getResponseCode();
                if(status>=300&&status<400){
                    String redirect=c.getHeaderField("Location");
                    if(redirect==null)throw new IOException();
                    dest=new URL(dest,redirect);c.disconnect();continue;
                }
                return c;
            }catch(IOException e){c.disconnect();throw e;}
        }
        throw new IOException();
    }
    private void resolve(JSONObject j)throws Exception{
        String id=j.getString("id");
        if(!id.matches("[A-Za-z0-9_-]{11}"))throw new SourceMissing();
        progress(j.optString("title"),arabic?"جارٍ فحص الصيغ المتاحة":"Checking available formats",-1);
        for(String host:new String[]{"www.youtube.com","m.youtube.com"}){
            try{resolvePage(j,host);return;}
            catch(NoFile|SourceMissing unavailable){if(host.startsWith("m."))throw unavailable;}
        }
    }
    private void resolvePage(JSONObject j,String host)throws Exception{
        String id=j.getString("id");
        if(!id.matches("[A-Za-z0-9_-]{11}"))throw new SourceMissing();
        HttpURLConnection c=connect("https://"+host+"/watch?v="+id,0,"",true);
        String html;
        try{
            if(c.getResponseCode()!=200)throw new SourceMissing();
            try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[16384];int n;
                while(out.size()<4000000&&(n=in.read(buf))!=-1){check();out.write(buf,0,n);}
                html=out.toString("UTF-8");
            }
        }finally{c.disconnect();}
        Matcher m=Pattern.compile("ytInitialPlayerResponse\\s*=\\s*\\{").matcher(html);
        if(!m.find())throw new SourceMissing();
        JSONObject response;
        try{response=(JSONObject)new JSONTokener(html.substring(m.end()-1)).nextValue();}catch(Exception e){throw new SourceMissing();}
        JSONObject details=response.optJSONObject("videoDetails"),data=response.optJSONObject("streamingData");
        if(details==null||!id.equals(details.optString("videoId"))||data==null||data.has("licenseInfos"))throw new SourceMissing();
        JSONArray items=new JSONArray();
        for(String type:new String[]{"formats","adaptiveFormats"}){
            JSONArray group=data.optJSONArray(type); if(group==null)continue;
            for(int n=0;n<group.length();n++)items.put(group.opt(n));
        }
        Downloads.Format f=choose(Downloads.formats(items,""),j.optInt("height"),"audio".equals(j.optString("mode")));
        if(f==null)throw new NoFile();
        String prefix=j.has("index")?String.format(Locale.ROOT,"%03d ",j.optInt("index")):"";
        j.put("title",prefix+Downloads.safe(details.optString("title",id))).put("url",f.url)
            .put("audio",f.audio).put("ext",f.ext).put("label",f.label);
    }
    static Downloads.Format choose(List<Downloads.Format> all,int max,boolean sound){
        if(sound){
            Downloads.Format audio=Downloads.best(all,true);
            if(audio!=null)return audio;
            Downloads.Format muxed=Downloads.best(all,false);
            return muxed==null?null:new Downloads.Format(muxed.audio.isEmpty()?muxed.url:muxed.audio,"m4a","M4A");
        }
        if(max<=0)return Downloads.best(all,false);
        for(Downloads.Format f:all)if(!f.sound()&&f.height>0&&f.height<=max)return f;
        return null;
    }
    private void fetch(String raw,File file,String title)throws IOException{
        File tag=new File(file+".etag"),ready=new File(file+".ready");
        if(ready.exists()&&file.isFile()&&file.length()>0)return;
        ready.delete();
        for(int attempt=0;attempt<4;attempt++){
            check();
            if(attempt>0)SystemClock.sleep(1000L<<attempt);
            String etag="";
            if(tag.exists())try(DataInputStream i=new DataInputStream(new FileInputStream(tag))){etag=i.readUTF();}catch(IOException ignored){}
            long offset=etag.isEmpty()?0:file.length();
            HttpURLConnection c=null;
            try{
                c=connect(raw,offset,etag,false);
                int status=c.getResponseCode();
                if(status==416){tag.delete();file.delete();throw new IOException();}
                if(status==401||status==403||status==404||status==410)throw new SourceMissing();
                if(status!=200&&status!=206)throw new IOException();
                String type=c.getContentType();
                if(type==null||!type.toLowerCase(Locale.ROOT).matches("(video/.*|audio/.*|application/octet-stream.*|application/ogg.*)"))throw new Unsupported();
                long total=c.getContentLengthLong();
                if(status==206){
                    Matcher range=Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)").matcher(String.valueOf(c.getHeaderField("Content-Range")));
                    if(!range.matches()||Long.parseLong(range.group(1))!=offset){tag.delete();throw new IOException();}
                    total=Long.parseLong(range.group(3));
                }else offset=0;
                if(total>0&&total-offset>file.getParentFile().getUsableSpace()-8388608L)throw new NoSpace();
                String newTag=c.getHeaderField("ETag");
                if(newTag==null||newTag.startsWith("W/"))newTag=c.getHeaderField("Last-Modified");
                if(offset>0&&newTag!=null&&!etag.equals(newTag)){
                    tag.delete();file.delete();throw new IOException();
                }
                tag.delete();
                try(InputStream in=new BufferedInputStream(c.getInputStream());FileOutputStream out=new FileOutputStream(file,offset>0)){
                    if(newTag!=null)try(DataOutputStream o=new DataOutputStream(new FileOutputStream(tag))){o.writeUTF(newTag);}
                    byte[] buf=new byte[65536];int count;
                    while((count=in.read(buf))!=-1){
                        out.write(buf,0,count);offset+=count;
                        if(SystemClock.elapsedRealtime()-lastNotice>=1000){
                            check();lastNotice=SystemClock.elapsedRealtime();
                            progress(title,String.format(Locale.US,"%.1f MB",offset/1048576d),total>0?(int)(100L*offset/total):-1);
                        }
                    }
                }
                if(offset==0||total>0&&offset!=total)throw new IOException();
                check();tag.delete();ready.createNewFile();return;
            }catch(Halt|SourceMissing|Unsupported|NoSpace e){throw e;}
            catch(IOException e){if(attempt==3)throw e;}
            finally{if(c!=null)c.disconnect();}
        }
    }

    private void process(JSONObject j)throws Exception{
        progress(j.optString("title"),j.optBoolean("ar")?"جارٍ التحضير":"Preparing",-1);
        boolean direct=j.has("url");
        if(j.has("id")&&!direct)resolve(j);
        try{transfer(j);}
        catch(SourceMissing expired){
            if(!direct||!j.has("id"))throw expired;
            j.remove("url");j.remove("audio");
            resolve(j);check();transfer(j);
        }
    }
    private void transfer(JSONObject j)throws Exception{
        String title=j.getString("title"),ext=j.getString("ext"),other=j.optString("audio");
        File file=new File(getFilesDir(),current+".part"),pair=new File(getFilesDir(),current+".audio");
        File output=new File(getFilesDir(),current+".mux");
        try{
            if(j.optBoolean("local")){
                if(!new File(file+".ready").isFile()||!file.isFile()||file.length()==0)throw new Unsupported();
            }else fetch(j.getString("url"),file,title);
            if(!other.isEmpty())fetch(other,pair,title);
            int from=j.optInt("start"),to=j.optInt("end");
            File src=file;
            if(!other.isEmpty()||from!=0||to!=0||"m4a".equals(ext)&&j.has("label")){
                check();progress(title,j.optBoolean("ar")?"جارٍ تجهيز الملف":"Processing",-1);
                combine(file,other.isEmpty()?null:pair,output,from,to,"m4a".equals(ext));
                src=output;
            }
            check();
            String name=Downloads.safe(title)+(from>0||to>0?" "+from+"-"+(to==0?"end":to):"")+"-"+current.substring(0,6)+"."+ext;
            String mime="mp4".equals(ext)?"video/mp4":"webm".equals(ext)?"video/webm":"m4a".equals(ext)?"audio/mp4":"mp3".equals(ext)?"audio/mpeg":"audio/ogg";
            if("weba".equals(ext))mime="audio/webm";
            if("opus".equals(ext))mime="audio/opus";
            if(src.getParentFile().getUsableSpace()<src.length()+8388608L)throw new NoSpace();
            check();progress(title,arabic?"جارٍ حفظ الملف":"Saving file",-1);
            Uri result=publish(src,name,mime);
            j.put("uri",result.toString());finishJob(this,j,"done","");
            file.delete();pair.delete();
        }catch(Halt e){throw e;}
        catch(Exception e){
            if(j.has("id")&&(e instanceof SourceMissing||e instanceof Unsupported)){j.remove("url");j.remove("audio");}
            if(e instanceof Unsupported||e instanceof SourceMissing){file.delete();pair.delete();}
            throw e;
        }finally{
            output.delete();
            if(!file.exists())new File(file+".ready").delete();
            if(!pair.exists())new File(pair+".ready").delete();
        }
    }

    private Uri publish(File src,String name,String mime)throws Exception{
        ContentResolver r=getContentResolver();
        if(Build.VERSION.SDK_INT>=29){
            ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Premium");
            values.put(MediaStore.MediaColumns.IS_PENDING,1);
            Uri uri=r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if(uri==null)throw new IOException();
            try{
                try(OutputStream out=r.openOutputStream(uri)){if(out==null)throw new IOException();copy(src,out);}
                values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(r.update(uri,values,null,null)!=1)throw new IOException();
                return uri;
            }catch(Exception e){r.delete(uri,null,null);throw e;}
        }
        File dir=getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);if(dir==null)throw new IOException();
        File destination=new File(dir,name);
        try{
            try(OutputStream out=new FileOutputStream(destination)){copy(src,out);}
            DownloadManager dm=getSystemService(DownloadManager.class);
            long id=dm.addCompletedDownload(name,name,true,mime,destination.getPath(),destination.length(),true);
            if(id<0)throw new IOException();
            Uri item=dm.getUriForDownloadedFile(id);
            if(item==null)throw new IOException();
            return item;
        }catch(Exception e){destination.delete();throw e;}
    }
    private void copy(File src,OutputStream out)throws IOException{
        try(InputStream in=new FileInputStream(src)){
            byte[] buf=new byte[131072];int count;long last=0;
            while((count=in.read(buf))!=-1){
                if(SystemClock.elapsedRealtime()-last>1000){check();last=SystemClock.elapsedRealtime();}
                out.write(buf,0,count);
            }
        }
    }
    private static int track(MediaExtractor m,String prefix){
        for(int i=0;i<m.getTrackCount();i++){
            String type=m.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if(type!=null&&type.startsWith(prefix))return i;
        }
        return -1;
    }
    private void combine(File src,File audio,File target,int begin,int end,boolean onlySound)throws Exception{
        MediaExtractor video=new MediaExtractor(),sound=new MediaExtractor();
        MediaMuxer mux=null;
        try{
            video.setDataSource(src.getPath());sound.setDataSource((audio==null?src:audio).getPath());
            int v=track(video,"video/"),a=track(sound,"audio/");
            if(a<0||(!onlySound&&v<0))throw new Unsupported();
            MediaFormat timing=onlySound?sound.getTrackFormat(a):video.getTrackFormat(v);
            if(timing.containsKey(MediaFormat.KEY_DURATION)&&timing.getLong(MediaFormat.KEY_DURATION)<=begin*1000000L)throw new Unsupported();
            mux=new MediaMuxer(target.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int vid=-1;
            long origin=begin*1000000L,limit=end==0?Long.MAX_VALUE:end*1000000L;
            if(!onlySound){
                MediaFormat vf=video.getTrackFormat(v);
                if(vf.containsKey(MediaFormat.KEY_ROTATION))mux.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION));
                vid=mux.addTrack(vf);video.selectTrack(v);video.seekTo(origin,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                if(video.getSampleTime()<0)throw new Unsupported();
                origin=video.getSampleTime();
            }
            int aud=mux.addTrack(sound.getTrackFormat(a));sound.selectTrack(a);
            sound.seekTo(origin,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            mux.start();
            ByteBuffer buffer=ByteBuffer.allocateDirect(8388608);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int vc=0,ac=0;
            while(true){
                long vt=onlySound?-1:video.getSampleTime(),at=sound.getSampleTime();
                if((vt<0||vt>=limit)&&(at<0||at>=limit))break;
                boolean picture=vt>=0&&(at<0||vt<=at);
                MediaExtractor m=picture?video:sound;
                long ts=m.getSampleTime();
                if((m.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new Unsupported();
                if(ts>=origin){
                    if(((vc+ac)&255)==0)check();
                    buffer.clear();int size=m.readSampleData(buffer,0);if(size<0)throw new Unsupported();
                    info.set(0,size,ts-origin,(m.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                    mux.writeSampleData(picture?vid:aud,buffer,info);
                    if(picture)vc++;else ac++;
                }
                m.advance();
            }
            if(ac==0||(!onlySound&&vc==0))throw new Unsupported();
            mux.stop();
        }catch(RuntimeException error){throw new Unsupported();}
        finally{video.release();sound.release();if(mux!=null)try{mux.release();}catch(RuntimeException ignored){}}
    }
}
