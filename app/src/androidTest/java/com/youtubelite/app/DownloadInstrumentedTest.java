package com.youtubelite.app;
import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class DownloadInstrumentedTest {
    @Test public void recordOfflineWebViewPlayback() throws Exception {
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context ctx=inst.getTargetContext();
        ctx.getSharedPreferences("settings",0).edit().putBoolean("linkSetup14",true).putBoolean("tipShown",true).apply();
        byte[] bytes=OfflineFixture.read(inst.getContext());
        String name="Offline recording "+UUID.randomUUID();
        java.lang.reflect.Field field=MainActivity.class.getDeclaredField("web");
        field.setAccessible(true);
        java.util.concurrent.atomic.AtomicReference<android.webkit.WebView> web=new java.util.concurrent.atomic.AtomicReference<>();
        try(ActivityScenario<MainActivity> session=ActivityScenario.launch(MainActivity.class)){
            session.onActivity(a->{
                try{web.set((android.webkit.WebView)field.get(a));}catch(Exception e){throw new AssertionError(e);}
                OfflineFixture.attach(a,bytes);
            });
            java.util.concurrent.atomic.AtomicReference<String> state=new java.util.concurrent.atomic.AtomicReference<>();
            for(int n=0;n<70&&state.get()==null;n++){
                session.onActivity(a->web.get().evaluateJavascript(
                    "(()=>{const v=document.querySelector('video');if(location.search!=='?v=fixture'||!v||v.readyState<2)return 0;if(!v.captureStream||!window.MediaRecorder)return -1;v.muted=false;v.play();return v.paused?0:1})()",
                    v->{if("1".equals(v)||"-1".equals(v))state.set(v);}));
                Thread.sleep(200);
            }
            assertNotNull("Offline video never started",state.get());
            org.junit.Assume.assumeTrue("System WebView lacks captureStream or MediaRecorder","1".equals(state.get()));
            Thread.sleep(500);
            session.onActivity(a->PlaybackSave.start(a,web.get(),false,"fixture",name,false));
            Thread.sleep(4500);
            session.onActivity(a->{
                ArrayList<android.view.View> matches=new ArrayList<>();
                a.getWindow().getDecorView().findViewsWithText(matches,"Stop & save",android.view.View.FIND_VIEWS_WITH_TEXT);
                assertFalse("Recording controls missing",matches.isEmpty());
                assertTrue(matches.get(0).isEnabled());
                matches.get(0).performClick();
            });
            JSONObject result=null;
            try{
                for(int n=0;n<100;n++){
                    for(JSONObject j:DownloadService.jobs(ctx))if(name.equals(j.optString("title")))result=j;
                    if(result!=null&&!"queued".equals(result.optString("status")))break;
                    Thread.sleep(200);
                }
                assertNotNull("No validated recording was submitted",result);
                assertEquals(result.optString("reason"),"done",result.optString("status"));
                assertTrue(result.optBoolean("local"));
                MediaExtractor m=new MediaExtractor();
                try{
                    m.setDataSource(ctx,Uri.parse(result.getString("uri")),null);
                    assertEquals(2,m.getTrackCount());
                }finally{m.release();}
            }finally{
                if(result!=null){
                    if(result.has("uri"))ctx.getContentResolver().delete(Uri.parse(result.getString("uri")),null,null);
                    DownloadService.remove(ctx,result.getString("key"));
                }
            }
        }
    }
    private static final String SITE="https://waseemsaher.github.io/Premium/";

    // Exercise the actual foreground worker without seeding the application's cache.
    // The only media fetched here is our own short silent test pattern.
    @Test public void realHttpsTransferAndInvalidMedia() throws Exception {
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        ctx.getSharedPreferences("settings",0).edit().putBoolean("linkSetup14",true).apply();
        try(ActivityScenario<MainActivity> session=ActivityScenario.launch(MainActivity.class)){
            for(boolean valid:new boolean[]{true,false}){
                String id=UUID.randomUUID().toString();
                String url=SITE+(valid?"fixture.mp4":"index.html");
                JSONObject job=new JSONObject().put("key",id).put("status","queued")
                    .put("title","Premium HTTPS fixture").put("url",url).put("ext","mp4");
                Uri saved=null;
                try {
                    long start=android.os.SystemClock.elapsedRealtime();
                    DownloadService.enqueue(ctx,Collections.singletonList(job));
                    String state="missing",reason="";
                    while(android.os.SystemClock.elapsedRealtime()-start<90000){
                        for(JSONObject j:DownloadService.jobs(ctx)){
                            if(!id.equals(j.optString("key")))continue;
                            state=j.optString("status");
                            reason=j.optString("reason");
                            if(!j.optString("uri").isEmpty())saved=Uri.parse(j.getString("uri"));
                        }
                        if("done".equals(state)||"failed".equals(state))break;
                        Thread.sleep(250);
                    }
                    String diag=url+" after "+(android.os.SystemClock.elapsedRealtime()-start)
                        +"ms, status="+state+", reason="+reason;
                    android.util.Log.i("PremiumHTTPS",diag);
                    assertEquals(diag,valid?"done":"failed",state);
                    if(!valid){
                        assertNull(diag,saved);
                        assertFalse("Missing failure message",reason.isEmpty());
                        continue;
                    }
                    assertNotNull(diag,saved);
                    assertEquals("content",saved.getScheme());
                    assertEquals("media",saved.getAuthority());
                    try(android.database.Cursor c=ctx.getContentResolver().query(saved,
                            new String[]{"_size","mime_type","relative_path","is_pending"},null,null,null)){
                        assertNotNull(diag,c);
                        assertTrue("Missing MediaStore row",c.moveToFirst());
                        assertTrue("Empty media file",c.getLong(0)>0);
                        assertEquals("video/mp4",c.getString(1));
                        assertTrue(c.getString(2),c.getString(2).startsWith("Download/Premium/"));
                        assertEquals("Still pending",0,c.getInt(3));
                    }
                    MediaExtractor extractor=new MediaExtractor();
                    try {
                        extractor.setDataSource(ctx,saved,null);
                        Set<String> tracks=new HashSet<>();
                        for(int i=0;i<extractor.getTrackCount();i++){
                            MediaFormat f=extractor.getTrackFormat(i);
                            String kind=f.getString(MediaFormat.KEY_MIME).split("/")[0];
                            tracks.add(kind);
                            assertEquals(kind,5000000d,(double)f.getLong(MediaFormat.KEY_DURATION),200000d);
                            if("video".equals(kind)){
                                assertEquals(160,f.getInteger(MediaFormat.KEY_WIDTH));
                                assertEquals(90,f.getInteger(MediaFormat.KEY_HEIGHT));
                            }
                            extractor.selectTrack(i);
                            extractor.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                            assertTrue(kind+" has no packet",extractor.readSampleData(
                                java.nio.ByteBuffer.allocateDirect(1024*1024),0)>0);
                            extractor.unselectTrack(i);
                        }
                        assertTrue(tracks.contains("video")&&tracks.contains("audio"));
                    }finally{extractor.release();}
                }finally{
                    if(saved!=null)ctx.getContentResolver().delete(saved,null,null);
                    DownloadService.remove(ctx,id);
                }
            }
        }
    }

    @Test public void saveClipAndAudioFromCachedSources() throws Exception {
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context ctx=inst.getTargetContext();
        ctx.getSharedPreferences("settings",0).edit().putBoolean("linkSetup14",true).apply();
        byte[] bytes=OfflineFixture.read(inst.getContext());
        try(ActivityScenario<MainActivity> session=ActivityScenario.launch(MainActivity.class)){
            for(boolean audio:new boolean[]{true,false}){
                String id=UUID.randomUUID().toString();
                JSONObject job=new JSONObject().put("key",id).put("status","queued").put("title","Fixture")
                    .put("label","Fixture").put("url","https://example.invalid/fixture").put("ext",audio?"m4a":"mp4")
                    .put("audio",audio?"":"https://example.invalid/second").put("start",2).put("end",5);
                for(String suffix:audio?new String[]{".part"}:new String[]{".part",".audio"}){
                    File f=new File(ctx.getFilesDir(),id+suffix);
                    try(FileOutputStream out=new FileOutputStream(f)){out.write(bytes);}
                    assertTrue(new File(f+".ready").createNewFile());
                }
                Uri saved=null;
                try {
                    DownloadService.enqueue(ctx,Collections.singletonList(job));
                    for(int i=0;i<100&&saved==null;i++){
                        Thread.sleep(150);
                        for(JSONObject j:DownloadService.jobs(ctx))if(id.equals(j.optString("key"))){
                            assertNotEquals(j.optString("reason"),"failed",j.optString("status"));
                            if("done".equals(j.optString("status")))saved=Uri.parse(j.getString("uri"));
                        }
                    }
                    assertNotNull(saved);
                    MediaExtractor m=new MediaExtractor();
                    try {
                        m.setDataSource(ctx,saved,null);
                        assertEquals(audio?1:2,m.getTrackCount());
                        Set<String> tracks=new HashSet<>();
                        for(int i=0;i<m.getTrackCount();i++){
                            MediaFormat fmt=m.getTrackFormat(i);
                            tracks.add(fmt.getString(MediaFormat.KEY_MIME).split("/")[0]);
                            assertEquals(3000000d,(double)fmt.getLong(MediaFormat.KEY_DURATION),150000d);
                        }
                        assertTrue(tracks.contains("audio"));
                        assertEquals(!audio,tracks.contains("video"));
                    }finally{m.release();}
                }finally{
                    if(saved!=null)ctx.getContentResolver().delete(saved,null,null);
                    DownloadService.remove(ctx,id);
                }
            }
        }
    }
}
