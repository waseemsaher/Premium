package com.youtubelite.app;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import java.util.concurrent.*;
import java.lang.reflect.*;
public class Smoke extends Instrumentation{
 MainActivity a; WebView w; String result=""; String url="https://m.youtube.com/watch?v=aa_Bb-Cc123";
 public void onCreate(Bundle b){super.onCreate(b);start();}
 void log(String x){result+=x+"\n";android.util.Log.i("LiteTest",x);}
 Object get(String k){try{Field f=MainActivity.class.getDeclaredField(k);f.setAccessible(true);return f.get(a);}catch(Exception e){throw new RuntimeException(e);}}
 Object call(String k,Class<?>[] args,Object... values){try{Method m=MainActivity.class.getDeclaredMethod(k,args);m.setAccessible(true);return m.invoke(a,values);}catch(Exception e){throw new RuntimeException(e);}}
 String js(String s)throws Exception{ArrayBlockingQueue<String> q=new ArrayBlockingQueue<>(1);runOnMainSync(()->w.evaluateJavascript(s,v->q.offer(String.valueOf(v))));return q.poll(30,TimeUnit.SECONDS);}
 void check(String name,boolean ok){log((ok?"PASS ":"FAIL ")+name);}
 void waitJs(String s)throws Exception{for(int i=0;i<90;i++){if("true".equals(js(s)))return;SystemClock.sleep(500);}throw new Exception("timeout "+s+" "+js("[location.href,document.title,document.querySelector('video')?.error?.code,typeof window.__ylApply]"));}
 void clip(String size,int target)throws Exception{
 java.io.InputStream in=getContext().getAssets().open(size+".webm");byte[] data=new byte[in.available()];new java.io.DataInputStream(in).readFully(data);in.close();
 String html="<html><head><meta name=viewport content='width=device-width'><title>"+size+"</title></head><body style='margin:0'><video style='width:100%;height:80%' muted autoplay loop playsinline src='data:video/webm;base64,"+android.util.Base64.encodeToString(data,2)+"'></video></body></html>";
 runOnMainSync(()->{
 w.setWebViewClient(new WebViewClient(){
   @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
    return new WebResourceResponse("text/html","UTF-8",new java.io.ByteArrayInputStream(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   }
   @Override public void onPageFinished(WebView v,String path){call("injectSettings",new Class[]{});}
 });
 w.loadUrl(url+"&fixture="+size);
});
 waitJs("document.title==='"+size+"' && document.querySelector('video').currentTime>0");
 log("Script state "+js("[typeof __ylApply,typeof __ylMediaCommand]"));
 runOnMainSync(()->{log("fixture url "+w.getUrl()); call("injectSettings",new Class[]{});});
 log("Injected "+js("[typeof __ylApply,typeof __ylMediaCommand]"));
 log("Playing "+js("var v=document.querySelector('video');[v.videoWidth,v.videoHeight,v.currentTime]"));
 runOnMainSync(()->{check("no banner",((View)get("loadStatus")).getVisibility()==8);
 w.getWebChromeClient().onShowCustomView(new View(a),()->{});});
 for(int i=0;i<80&&a.getRequestedOrientation()!=target;i++)SystemClock.sleep(500);
 check(size+" fullscreen orientation "+a.getRequestedOrientation(),a.getRequestedOrientation()==target);
 runOnMainSync(()->w.getWebChromeClient().onHideCustomView());
 check("restore",a.getRequestedOrientation()==-1);
 js("__ylMediaCommand('pause');true");waitJs("v.paused");js("__ylMediaCommand('play');true");waitJs("!v.paused");log("PASS pause/resume");
 }
 public void onStart(){
 try{
 Context c=getTargetContext();
 c.getSharedPreferences("settings",0).edit().putBoolean("tipShown",true).commit();
 Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://youtu.be/aa_Bb-Cc123")).setClass(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
 a=(MainActivity)startActivitySync(i);
 runOnMainSync(()->{w=(WebView)get("web");log("Launch "+w.getUrl());w.stopLoading();
 call("startLoading",new Class[]{String.class},url);
 View retry=(View)get("loadStatus");check("normal load hidden",retry.getVisibility()==8);
 call("pageFailed",new Class[]{String.class},url);check("retry",retry.getVisibility()==0);
 retry.performClick();check("retry hidden on tap",retry.getVisibility()==8);
 Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://youtube.com/shorts/aa_Bb-Cc123?t=4");
 a.onNewIntent(share);check("warm share",ExternalLinks.fromIntent(a.getIntent()).equals(url+"&t=4"));w.stopLoading();});
 clip("180x320",7);clip("320x180",6);
 runOnMainSync(()->call("enterMiniPlayer",new Class[]{}));SystemClock.sleep(1500);
 check("mini",Boolean.TRUE.equals(get("miniActive")));runOnMainSync(()->call("exitMiniPlayer",new Class[]{boolean.class},false));
 runOnMainSync(()->log("PiP requested "+call("enterPipIfPossible",new Class[]{})));
 for(int n=0;n<30&&!a.isInPictureInPictureMode();n++)SystemClock.sleep(500);
 check("OS PiP",a.isInPictureInPictureMode());
 }catch(Throwable e){log(android.util.Log.getStackTraceString(e));}
 Bundle b=new Bundle();b.putString("stream",result);finish(-1,b);}
}
