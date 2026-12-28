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
