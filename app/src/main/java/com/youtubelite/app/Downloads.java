package com.youtubelite.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** All network work runs in DownloadService. The picker never reads account data. */
final class Downloads {
    static final String SCAN =
        "(function(){var v=document.querySelector('video.html5-main-video')||document.querySelector('video'),"+
        "u=new URL(location.href),id=u.searchParams.get('v')||u.pathname.split('/')[2]||'',"+
        "p=window.ytInitialPlayerResponse||{},m=document.getElementById('movie_player');"+
        "try{var cur=m&&m.getPlayerResponse&&m.getPlayerResponse();if(cur&&cur.videoDetails&&cur.videoDetails.videoId===id)p=cur}catch(e){}"+
        "if(!id||!p.videoDetails||p.videoDetails.videoId!==id)p={};"+
        "var f=p.streamingData||{},ids=[],list=u.searchParams.get('list');"+
        "if(list)document.querySelectorAll('a[href*=\"watch\"]').forEach(function(a){try{var h=new URL(a.href),k=h.searchParams.get('v');"+
        "if(k&&h.searchParams.get('list')===list&&!ids.includes(k)&&ids.length<500)ids.push(k)}catch(e){}});"+
        "if(list&&u.pathname==='/playlist'&&window.ytInitialData){var seen=0;"+
        "(function walk(x){if(!x||typeof x!=='object'||++seen>45000||ids.length>=500)return;"+
        "var item=x.playlistVideoRenderer;if(item&&item.videoId&&item.isPlayable!==false&&!ids.includes(item.videoId))ids.push(item.videoId);"+
        "else Object.keys(x).forEach(function(k){walk(x[k])})})(window.ytInitialData)}"+
        "return {id:id,title:(p.videoDetails||{}).title||document.title,playlist:ids,"+
        "direct:v&&!v.mediaKeys&&!v.srcObject&&id&&v.currentSrc.startsWith('https://')?v.currentSrc:'',"+
        "formats:(f.formats||[]).concat(f.adaptiveFormats||[]).filter(function(x){return x.url&&!x.drmFamilies&&!x.licenseInfos&&!x.signatureCipher&&!x.cipher}).map(function(x){"+
        "return {url:x.url,mimeType:x.mimeType,height:x.height,fps:x.fps,bitrate:x.bitrate,audioQuality:x.audioQuality,contentLength:x.contentLength}})}})()";

    static boolean https(String s,boolean youtube) {
        try {
            URI u=new URI(s);
            String h=u.getHost();
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getRawUserInfo()!=null||h==null||u.getPort()!=-1)return false;
            h=h.toLowerCase(Locale.ROOT);
            if(youtube)return h.endsWith(".googlevideo.com")||h.equals("googlevideo.com");
            return h.contains(".")&&!h.equals("localhost")&&!h.endsWith(".local")&&!h.matches("[0-9.]+")&&!h.contains(":");
        } catch(Exception e){return false;}
    }
    static String safe(String s){
        String name=s.replaceAll("[^\\p{L}\\p{M}\\p{N} _().-]"," ").replaceAll(" +"," ").replaceFirst("^[ .]+","").trim();
        if(name.length()>64)name=name.substring(0,64);
        return name.isEmpty()?"Video":name;
    }
    static int seconds(String raw) {
        if(raw.trim().isEmpty())return 0;
        StringBuilder normalized=new StringBuilder();
        for(char c:raw.trim().toCharArray())normalized.append(Character.isDigit(c)?(char)('0'+Character.digit(c,10)):c);
        String[] parts=normalized.toString().split(":",-1);
        if(parts.length>3)throw new IllegalArgumentException();
        int total=0;
        for(int i=0;i<parts.length;i++){
            if(!parts[i].matches("[0-9]{1,6}"))throw new IllegalArgumentException();
            int v=Integer.parseInt(parts[i]);
            if(i>0&&v>59)throw new IllegalArgumentException();
            total=total*60+v;
            if(total>604800)throw new IllegalArgumentException();
        }
        return total;
    }
    static final class Format {
        String url, audio="",label,ext;
        int height, fps, rate; long size;
        Format(String url,String ext,String label){this.url=url;this.ext=ext;this.label=label;}
        boolean sound(){return ext.equals("m4a")||ext.equals("mp3")||ext.equals("ogg")||ext.equals("opus");}
        String display(){return label+(size>0?String.format(Locale.US,"  ·  %.1f MB",size/1048576d):"");}
    }
    static List<Format> formats(JSONArray items,String direct){
        List<Format> out=new ArrayList<>();Format audio=null;
        if(items==null)items=new JSONArray();
        for(int n=0;n<items.length();n++){
            JSONObject o=items.optJSONObject(n);
            if(o==null||!https(o.optString("url"),true)||o.has("drmFamilies")||o.has("licenseInfos")||o.has("cipher")||o.has("signatureCipher"))continue;
            String mime=o.optString("mimeType");
            if(!mime.startsWith("audio/mp4")&&!mime.startsWith("video/mp4"))continue;
            boolean isAudio=mime.startsWith("audio");
            int height=o.optInt("height"),fps=o.optInt("fps"),rate=o.optInt("bitrate");
            Format f=new Format(o.optString("url"),isAudio?"m4a":"mp4",isAudio?"M4A  ·  "+rate/1000+" kbps":height+"p"+(fps>30?" "+fps+" fps":""));
            f.height=height;f.fps=fps;f.rate=rate;f.size=o.optLong("contentLength");
            if(isAudio){if(audio==null||rate>audio.rate)audio=f;}
            else if(!o.has("audioQuality")&&!mime.contains("mp4a"))f.audio="pair";
            out.add(f);
        }
        for(Iterator<Format> it=out.iterator();it.hasNext();){
            Format f=it.next(); if(!f.audio.equals("pair"))continue;
            if(audio==null){it.remove();continue;}
            f.audio=audio.url; f.size=f.size>0&&audio.size>0?f.size+audio.size:0;
        }
        out.sort((x,y)->x.height!=y.height?Integer.compare(y.height,x.height):
            x.fps!=y.fps?Integer.compare(y.fps,x.fps):
            x.audio.isEmpty()!=y.audio.isEmpty()?(x.audio.isEmpty()?-1:1):Integer.compare(y.rate,x.rate));
        Set<String> labels=new HashSet<>();out.removeIf(f->!labels.add(f.label));
        if(out.isEmpty()&&https(direct,true)&&direct.contains("mime=video%2Fmp4"))out.add(new Format(direct,"mp4","MP4"));
        return out;
    }
    static Format best(List<Format> all,boolean audio){
        Format fallback=null;
        for(Format f:all){
            if(f.sound()!=audio)continue;
            if(fallback==null)fallback=f;
            if(audio||(f.height<=720&&f.audio.isEmpty()))return f;
        }
        return fallback;
    }
    static void show(Activity a, WebView web, boolean ar, boolean advanced){scan(a,web,ar,advanced,false);}
    static void start(Activity a, WebView web, boolean ar){scan(a,web,ar,false,true);}
    private static void scan(Activity a,WebView web,boolean ar,boolean advanced,boolean quick){
        if(web==null)return;
        web.evaluateJavascript(SCAN,raw->{
            if(a.isDestroyed()||a.isFinishing())return;
            JSONObject data;
            try{data=new JSONObject(raw);}catch(Exception e){data=new JSONObject();}
            new Picker(a,ar,data).main(advanced,quick);
        });
    }

    static final class Picker {
        final Activity a;final boolean ar;final String title,id;final JSONArray playlist;
        final List<Format> options;
        Picker(Activity a,boolean ar,JSONObject data){
            this.a=a;this.ar=ar;title=safe(data.optString("title","Video"));id=data.optString("id");
            playlist=data.optJSONArray("playlist");options=formats(data.optJSONArray("formats"),data.optString("direct"));
        }
        String t(String en,String arabic){return ar?arabic:en;}
        void toast(String en,String arabic){Toast.makeText(a,t(en,arabic),Toast.LENGTH_LONG).show();}
        void menu(String heading,List<String> labels,List<Runnable> actions){
            new AlertDialog.Builder(a).setTitle(heading).setItems(labels.toArray(new String[0]),(d,i)->actions.get(i).run())
                .setNegativeButton(t("Close","إغلاق"),null).show();
        }
        void main(boolean advanced,boolean quick){
            Format video=best(options,false),audio=best(options,true);
            if(quick&&video!=null){save(video,0,0);return;}
            List<String> rows=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
            if(video!=null){rows.add(t("Save video  ·  ","حفظ الفيديو  ·  ")+video.display());actions.add(()->save(video,0,0));}
            if(audio!=null||video!=null){
                rows.add(t("Save audio  ·  M4A","حفظ الصوت  ·  M4A"));
                actions.add(()->{if(audio!=null)save(audio,0,0);else save(new Format(video.url,"m4a","M4A"),0,0);});
            }
            if(video==null&&id.matches("[A-Za-z0-9_-]{11}")){
                rows.add(t("Check public video for a download","البحث عن ملف متاح للفيديو العام"));actions.add(()->queue(id,title));
            }
            if(!options.isEmpty()){
                rows.add(t("Quality & clips","الجودة والمقاطع"));actions.add(this::quality);
            }
            if(playlist!=null&&playlist.length()>0){
                rows.add(t("Playlist  ·  ","قائمة التشغيل  ·  ")+playlist.length());actions.add(this::playlistPicker);
            }
            rows.add(t("Downloads","التنزيلات"));actions.add(this::history);
            if(advanced||options.isEmpty()){rows.add(t("Direct file links","روابط ملفات مباشرة"));actions.add(this::direct);}
            else {rows.add(t("More","المزيد"));actions.add(()->main(true,false));}
            menu(t("Save offline","الحفظ بدون إنترنت"),rows,actions);
        }
        void quality(){
            List<String> rows=new ArrayList<>();List<Runnable> act=new ArrayList<>();
            for(Format f:options){rows.add(f.display());act.add(()->clip(f));}
            menu(t("Choose a format","اختر الصيغة"),rows,act);
        }
        void clip(Format f){
            LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
            int pad=(int)(20*a.getResources().getDisplayMetrics().density);panel.setPadding(pad,0,pad,0);
            EditText start=new EditText(a),end=new EditText(a);start.setHint(t("Start  00:00","البداية  00:00"));end.setHint(t("End  01:30","النهاية  01:30"));
            for(EditText e:new EditText[]{start,end}){e.setSingleLine();e.setInputType(InputType.TYPE_CLASS_DATETIME|InputType.TYPE_DATETIME_VARIATION_TIME);panel.addView(e);}
            AlertDialog d=new AlertDialog.Builder(a).setTitle(f.display()).setMessage(t("Leave both blank for the full file. Clips start at a nearby keyframe.","اترك الحقلين فارغين للملف الكامل. يبدأ القص من إطار رئيسي قريب."))
                .setView(panel).setPositiveButton(t("Save","حفظ"),null).setNegativeButton(t("Cancel","إلغاء"),null).show();
            d.getButton(-1).setOnClickListener(v->{try{
                int from=seconds(start.getText().toString()),to=seconds(end.getText().toString());
                if(!end.getText().toString().isEmpty()&&to<=from)throw new IllegalArgumentException();
                d.dismiss();save(f,from,to);
            }catch(Exception ex){toast("Check the start and end times","راجع توقيت البداية والنهاية");}});
        }
        JSONObject job(String name){
            JSONObject j=new JSONObject();
            try{j.put("title",name).put("ar",ar).put("status","queued").put("key",UUID.randomUUID().toString());}catch(Exception ignored){}
            return j;
        }
        void save(Format f,int from,int to){
            try{
                JSONObject j=job(title).put("url",f.url).put("audio",f.audio).put("ext",f.ext).put("label",f.label)
                    .put("start",from).put("end",to);
                submit(Collections.singletonList(j));
            }catch(Exception e){toast("Could not add file","تعذرت إضافة الملف");}
        }
        void queue(String value,String name){
            try{submit(Collections.singletonList(job(name).put("id",value)));}catch(Exception ignored){}
        }
        void playlistPicker(){
            int count=playlist.length();String[] labels=new String[count];boolean[] selected=new boolean[count];
            Arrays.fill(selected,true);
            for(int i=0;i<count;i++)labels[i]=(i+1)+"   "+playlist.optString(i);
            new AlertDialog.Builder(a).setTitle(t("Loaded playlist videos","الفيديوهات المحمّلة في صفحة القائمة"))
                .setMultiChoiceItems(labels,selected,(d,i,on)->selected[i]=on)
                .setPositiveButton(t("Queue selected","إضافة المحدد"),(d,w)->{
                    List<JSONObject> jobs=new ArrayList<>();
                    for(int i=0;i<count;i++)if(selected[i]&&playlist.optString(i).matches("[A-Za-z0-9_-]{11}"))
                        try{jobs.add(job(String.format(Locale.ROOT,"%03d ",i+1)+playlist.optString(i)).put("id",playlist.optString(i)).put("index",i+1));}catch(Exception ignored){}
                    submit(jobs);
                }).setNegativeButton(t("Cancel","إلغاء"),null).show();
        }
        void direct(){
            EditText text=new EditText(a);text.setHint("https://…/video.mp4");text.setMaxLines(6);
            new AlertDialog.Builder(a).setTitle(t("Direct HTTPS files","ملفات HTTPS مباشرة"))
                .setMessage(t("One per line · MP4, WebM, M4A, MP3, OGG","رابط في كل سطر · MP4, WebM, M4A, MP3, OGG"))
                .setView(text).setPositiveButton(t("Save","حفظ"),(d,w)->{
                    List<JSONObject> list=new ArrayList<>();
                    for(String raw:text.getText().toString().split("\\s+")){
                        try{
                            if(!https(raw,false))continue;
                            String name=Uri.parse(raw).getLastPathSegment();
                            if(name==null||!name.matches("(?i).+\\.(mp4|webm|m4a|mp3|ogg|opus)"))continue;
                            int p=name.lastIndexOf('.');
                            list.add(job(safe(name.substring(0,p))).put("url",raw).put("ext",name.substring(p+1).toLowerCase(Locale.ROOT)));
                            if(list.size()>=100)break;
                        }catch(Exception ignored){}
                    }
                    submit(list);
                }).setNegativeButton(t("Cancel","إلغاء"),null).show();
        }
        void submit(List<JSONObject> list){
            if(list.isEmpty()){toast("No supported files","لا توجد ملفات مدعومة");return;}
            DownloadService.enqueue(a,list);
            toast("Added to downloads","تمت الإضافة للتنزيلات");
        }
        void history(){
            List<String> rows=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
            for(JSONObject j:DownloadService.jobs(a)){
                String state=j.optString("status");
                String label=state.equals("done")?t("Open","فتح"):state.equals("failed")?t("Retry","إعادة المحاولة"):
                    state.equals("paused")?t("Resume","استئناف"):t("Pause","إيقاف مؤقت");
                rows.add(j.optString("title")+" · "+j.optString("label",j.optString("ext"))+"\n"+label+"  "+(state.equals("failed")?j.optString("reason"):""));
                actions.add(()->{
                    if(state.equals("done")){
                        try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(j.optString("uri"))).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
                        catch(Exception e){toast("Open the file in Downloads","افتح الملف من التنزيلات");}
                    }else DownloadService.change(a,j.optString("key"),state.equals("failed")||state.equals("paused")?"queued":"paused");
                });
            }
            if(rows.isEmpty()){toast("No downloads yet","لا توجد تنزيلات بعد");return;}
            rows.add(t("Remove from queue…","إزالة من القائمة…"));
            actions.add(()->{
                List<String> entries=new ArrayList<>();List<Runnable> remove=new ArrayList<>();
                for(JSONObject j:DownloadService.jobs(a)){
                    entries.add(j.optString("title"));
                    remove.add(()->new AlertDialog.Builder(a).setTitle(t("Remove this entry?","إزالة هذا العنصر؟"))
                        .setMessage(t("Partial files are discarded. Saved files stay on your device.","سيتم حذف الأجزاء المؤقتة فقط. الملفات المكتملة ستبقى على الجهاز."))
                        .setPositiveButton(t("Remove","إزالة"),(d,i)->DownloadService.remove(a,j.optString("key")))
                        .setNegativeButton(t("Cancel","إلغاء"),null).show());
                }
                menu(t("Remove an entry","إزالة عنصر"),entries,remove);
            });
            menu(t("Downloads","التنزيلات"),rows,actions);
        }
    }
}
