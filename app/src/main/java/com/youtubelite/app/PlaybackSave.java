package com.youtubelite.app;

import android.app.Activity;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;

/** Explicit live recording of an unencrypted media element. Never grants the page a native bridge. */
final class PlaybackSave {
    private static PlaybackSave active;
    static void start(Activity a, WebView web, boolean ar, String id, String title, boolean audio){
        if(a.isDestroyed()||a.isFinishing())return;
        if(active!=null){
            active.bar.bringToFront();
            Toast.makeText(a,ar?"أوقف التسجيل الحالي أولاً":"Finish the current recording first",Toast.LENGTH_SHORT).show();
            return;
        }
        if(web==null||id==null||!id.matches("[A-Za-z0-9_-]{1,64}")||!allowed(web.getUrl(),id)){
            Toast.makeText(a,ar?"افتح الفيديو أولاً":"Open the video first",Toast.LENGTH_SHORT).show();
            return;
        }
        active=new PlaybackSave(a,web,ar,id,title,audio);
        active.begin();
    }
    static void cancel(Activity a){if(active!=null&&active.a==a)active.finish(false,null);}
    private static boolean allowed(String url,String id){
        if(url==null)return false;
        Uri u=Uri.parse(url);
        if(!"https".equals(u.getScheme())||!Arrays.asList("www.youtube.com","m.youtube.com","youtube.com").contains(u.getHost()))return false;
        String path=u.getPath();
        return "/watch".equals(path)&&id.equals(u.getQueryParameter("v"))||
            ("/shorts/"+id).equals(path)||("/live/"+id).equals(path);
    }
    private final Activity a;
    private final WebView web;
    private final boolean ar,audio;
    private final String id,title,key=UUID.randomUUID().toString(),jsKey=JSONObject.quote("__premium"+key);
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final File part,ready;
    private final LinearLayout bar;
    private final TextView status;
    private final long started=SystemClock.elapsedRealtime();
    private long lastData=started;
    private boolean stopping,closed;
    private String ext;
    private long length;
    private PlaybackSave(Activity a,WebView web,boolean ar,String id,String title,boolean audio){
        this.a=a;this.web=web;this.ar=ar;this.id=id;this.title=title;this.audio=audio;
        part=new File(a.getFilesDir(),key+".part");ready=new File(part+".ready");
        bar=new LinearLayout(a);status=new TextView(a);
    }
    private String t(String en,String arabic){return ar?arabic:en;}
    private int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private Button button(String text){
        Button b=new Button(a);b.setText(text);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(0xffffffff);
        b.setPadding(dp(8),0,dp(8),0);b.setMinWidth(0);b.setMinimumWidth(0);
        bar.addView(b,new LinearLayout.LayoutParams(-2,dp(48)));return b;
    }
    private void begin(){
        bar.setBackgroundColor(0xfa17171b);bar.setPadding(dp(10),dp(4),dp(6),dp(4));
        bar.setLayoutDirection(ar?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        bar.setGravity(Gravity.CENTER_VERTICAL);bar.setKeepScreenOn(true);bar.setElevation(dp(12));
        status.setTextSize(13);status.setTextColor(0xffff6878);status.setText(t("Starting…","بدء التسجيل…"));
        bar.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        Button stop=button(t("Stop & save","إيقاف وحفظ"));stop.setEnabled(false);
        stop.setOnClickListener(v->{stopping=true;stop.setEnabled(false);status.setText(t("Saving…","جارٍ الحفظ…"));});
        button(t("Cancel","إلغاء")).setOnClickListener(v->finish(false,null));
        a.addContentView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        evaluate("("+SCRIPT+")("+jsKey+","+JSONObject.quote(id)+","+audio+")",true,stop);
    }
    private String cmd(String action){return "window["+jsKey+"]&&window["+jsKey+"]('"+action+"')";}
    private final Runnable watchdog=()->fail("timeout");
    private void poll(){
        if(closed)return;
        if(SystemClock.elapsedRealtime()-started>3600000L)stopping=true;
        evaluate(cmd(stopping?"stop":"poll"),false,null);
    }
    private void evaluate(String code,boolean init,Button stop){
        if(!allowed(web.getUrl(),id)){fail("changed");return;}
        ui.postDelayed(watchdog,10000);
        web.evaluateJavascript(code,raw->{
            if(closed)return;
            ui.removeCallbacks(watchdog);
            if(!allowed(web.getUrl(),id)||raw==null||raw.length()>180000){fail("changed");return;}
            try{
                JSONObject r=new JSONObject(raw);
                if(r.has("error")){fail(r.optString("error"));return;}
                if(init){
                    ext=r.getString("ext");
                    if(!(audio?ext.matches("weba|m4a"):ext.matches("webm|mp4"))){fail("unsupported");return;}
                    stop.setEnabled(true);poll();return;
                }
                String data=r.getString("part");
                boolean done=r.getBoolean("done"),paused=r.optBoolean("paused");
                long now=SystemClock.elapsedRealtime();
                if(!data.isEmpty()||paused)lastData=now;
                if(!done&&now-lastData>10000){fail("timeout");return;}
                if(!stopping)status.setText(paused?t("Paused","متوقف مؤقتاً"):
                    String.format(Locale.US,"● %.1f MB",length/1048576d));
                if(data.isEmpty()&&!done){ui.postDelayed(this::poll,150);return;}
                io.execute(()->write(data,done));
            }catch(Exception e){fail("changed");}
        });
    }
    private void write(String data,boolean done){
        try{
            if(!data.isEmpty()){
                byte[] bytes=Base64.decode(data,Base64.NO_WRAP);
                if(bytes.length>131072)throw new IOException();
                if(length+bytes.length>536870912L||part.getParentFile().getUsableSpace()<length+33554432L){
                    ui.post(()->fail("space"));return;
                }
                try(FileOutputStream out=new FileOutputStream(part,true)){out.write(bytes);}
                length+=bytes.length;
            }
            if(done){
                if(!valid()||!ready.createNewFile()){ui.post(()->fail("unsupported"));return;}
                ui.post(()->{
                    if(closed)return;
                    if(!allowed(web.getUrl(),id)){fail("changed");return;}
                    try{
                        JSONObject job=new JSONObject().put("key",key).put("title",title==null?"Recording":title)
                            .put("status","queued").put("local",true).put("ext",ext).put("ar",ar);
                        DownloadService.enqueue(a,Collections.singletonList(job));
                        finish(true,t("Recording added to Downloads","تمت إضافة التسجيل للتنزيلات"));
                    }catch(Exception e){fail("space");}
                });
            }else ui.post(this::poll);
        }catch(Exception e){ui.post(()->fail("unsupported"));}
    }
    private boolean valid()throws Exception{
        if(length==0||part.length()!=length)return false;
        MediaExtractor ex=new MediaExtractor();
        try {
            ex.setDataSource(part.getAbsolutePath());
            boolean picture=false,sound=false;
            ByteBuffer buf=ByteBuffer.allocateDirect(4194304);
            for(int i=0;i<ex.getTrackCount();i++){
                String mime=ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                ex.selectTrack(i);ex.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                if(ex.readSampleData(buf,0)<=0||(ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)return false;
                picture|=mime.startsWith("video/");sound|=mime.startsWith("audio/");
                ex.unselectTrack(i);buf.clear();
            }
            return sound&&(picture!=audio);
        }finally{ex.release();}
    }
    private void fail(String reason){
        String message;
        switch(reason){
            case "play":message=t("Play the video first","شغّل الفيديو أولاً");break;
            case "muted":message=t("Unmute the player before recording","فعّل صوت الفيديو قبل التسجيل");break;
            case "changed":message=t("Video changed. Recording discarded.","تغيّر الفيديو. تم إلغاء التسجيل.");break;
            case "space":message=t("Storage or recording limit reached","لا توجد مساحة كافية أو وصلت لحد التسجيل");break;
            case "slow":case "timeout":message=t("Recording stalled. Try a lower quality.","توقّف التسجيل. جرّب جودة أقل.");break;
            default:message=t("This player could not record the clip. Try a direct file.","تعذّر تسجيل المقطع. جرّب رابط ملف مباشر.");
        }
        finish(false,message);
    }
    private void finish(boolean saved,String message){
        if(closed)return;
        closed=true;active=null;ui.removeCallbacksAndMessages(null);
        try{web.evaluateJavascript(cmd("cancel"),null);}catch(RuntimeException ignored){}
        if(bar.getParent() instanceof ViewGroup)((ViewGroup)bar.getParent()).removeView(bar);
        if(!saved)io.execute(()->{part.delete();ready.delete();});
        io.shutdown();
        if(message!=null&&!a.isDestroyed())Toast.makeText(a,message,Toast.LENGTH_LONG).show();
    }
    private static final String SCRIPT=
        "(key,id,audio)=>{\n"+
        "  let stream,rec;\n"+
        "  try {\n"+
        "    const video=document.querySelector(\"video.html5-main-video\")||document.querySelector(\"video\");\n"+
        "    const current=()=>new URL(location.href).searchParams.get('v')||location.pathname.split('/')[2];\n"+
        "    const changed=()=>current()!==id||!video.isConnected||video.mediaKeys||video.srcObject||\n"+
        "      document.querySelector('.ad-showing,.ad-interrupting')||video.currentSrc!==src;\n"+
        "    if(!video||video.paused||video.ended||video.readyState<2)return {error:'play'};\n"+
        "    if(video.muted||video.volume===0)return {error:\"muted\"};\n"+
        "    const src=video.currentSrc;\n"+
        "    if(!src||changed()||!video.captureStream||!window.MediaRecorder)return {error:'unsupported'};\n"+
        "    const types=audio?['audio/webm;codecs=opus','audio/mp4;codecs=mp4a.40.2']:\n"+
        "      ['video/webm;codecs=vp8,opus','video/mp4;codecs=avc1.42E01E,mp4a.40.2'];\n"+
        "    const mime=types.find(t=>MediaRecorder.isTypeSupported(t));\n"+
        "    if(!mime)return {error:'unsupported'};\n"+
        "    stream=video.captureStream();\n"+
        "    if(audio)stream.getVideoTracks().forEach(t=>{stream.removeTrack(t);t.stop()});\n"+
        "    const tracks=stream.getTracks();\n"+
        "    if(!stream.getAudioTracks().length||(!audio&&!stream.getVideoTracks().length)||\n"+
        "        tracks.some(t=>t.readyState!=='live'||t.muted))throw Error();\n"+
        "    rec=new MediaRecorder(stream,{mimeType:mime,videoBitsPerSecond:2000000,audioBitsPerSecond:128000});\n"+
        "    let q=[],size=0,data='',reading=false,ending=false,done=false,error='',last=Date.now();\n"+
        "    const stop=()=>{\n"+
        "      if(ending)return;\n"+
        "      ending=true;\n"+
        "      if(rec.state!=='inactive')rec.stop();\n"+
        "    };\n"+
        "    const fail=reason=>{error=reason;stop();};\n"+
        "    const cleanup=()=>{\n"+
        "      clearInterval(timer);\n"+
        "      video.removeEventListener('ended',stop);\n"+
        "      video.removeEventListener('encrypted',reject);\n"+
        "      video.removeEventListener('emptied',reject);\n"+
        "      tracks.forEach(t=>t.stop());\n"+
        "    };\n"+
        "    const reject=()=>fail('changed');\n"+
        "    const discard=()=>{q=[];data='';stop();cleanup();delete window[key];};\n"+
        "    const timer=setInterval(()=>{\n"+
        "      if(Date.now()-last>12000){discard();return;}\n"+
        "      if(changed()){reject();return;}\n"+
        "      if(ending)return;\n"+
        "      if(video.muted||video.volume===0){fail(\"muted\");return;}\n"+
        "      if(video.ended){stop();return;}\n"+
        "      if(tracks.some(t=>t.muted||t.readyState!=='live')){fail('unsupported');return;}\n"+
        "      if(video.paused&&rec.state==='recording')rec.pause();\n"+
        "      if(!video.paused&&rec.state==='paused')rec.resume();\n"+
        "    },350);\n"+
        "    const read=()=>{\n"+
        "      if(!q.length||reading||data||error)return;\n"+
        "      reading=true;\n"+
        "      let part=q[0].slice(0,131072);\n"+
        "      if(q[0].size===part.size)q.shift();else q[0]=q[0].slice(part.size);\n"+
        "      let r=new FileReader();\n"+
        "      r.onload=()=>{data=r.result.split(',')[1];size-=part.size;reading=false;};\n"+
        "      r.onerror=()=>fail('unsupported');r.readAsDataURL(part);\n"+
        "    };\n"+
        "    rec.ondataavailable=e=>{\n"+
        "      if(!e.data.size||error)return;\n"+
        "      if((size+=e.data.size)>6291456){fail('slow');return;}\n"+
        "      q.push(e.data);read();\n"+
        "    };\n"+
        "    rec.onerror=()=>fail('unsupported');\n"+
        "    rec.onstop=()=>{done=true;cleanup();};\n"+
        "    video.addEventListener('ended',stop);\n"+
        "    video.addEventListener('encrypted',reject);\n"+
        "    video.addEventListener('emptied',reject);\n"+
        "    window[key]=cmd=>{\n"+
        "      last=Date.now();\n"+
        "      if(cmd==='cancel'){discard();return;}\n"+
        "      if(changed())reject();\n"+
        "      if(error)return {error};\n"+
        "      if(cmd==='stop')stop();\n"+
        "      const part=data;\n"+
        "      data='';read();\n"+
        "      return {part,done:done&&!reading&&!q.length&&!data,paused:video.paused};\n"+
        "    };\n"+
        "    rec.start(600);\n"+
        "    return {ext:mime.includes('webm')?(audio?'weba':'webm'):(audio?'m4a':'mp4')};\n"+
        "  }catch(e){\n"+
        "    if(window[key])window[key]('cancel');\n"+
        "    if(stream)stream.getTracks().forEach(t=>t.stop());\n"+
        "    return {error:'unsupported'};\n"+
        "  }\n"+
        "}\n";
}
