package com.youtubelite.app;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.SystemClock;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExternalLinksInstrumentedTest {
    private static final String ID="dQw4w9WgXcQ";
    private static final String WATCH="https://m.youtube.com/watch?v="+ID;
    @Test public void supportedAndUntrustedUrls(){
        assertEquals(WATCH,ExternalLinks.normalize("https://www.youtube.com/watch?v="+ID+"&si=tracking"));
        assertEquals(WATCH+"&t=43",ExternalLinks.normalize("http://youtu.be/"+ID+"?t=43&si=tracking"));
        assertEquals(WATCH,ExternalLinks.normalize("https://youtube.com/shorts/"+ID));
        assertEquals(WATCH,ExternalLinks.normalize("https://www.youtube.com/live/"+ID));
        assertEquals(WATCH+"&list=PL123&index=2",ExternalLinks.normalize("https://music.youtube.com/watch?v="+ID+"&list=PL123&index=2"));
        assertEquals(WATCH+"&t=1m2s",ExternalLinks.normalize("https://youtu.be/"+ID+"#t=1m2s"));
        assertNull(ExternalLinks.normalize("https://youtube.com.evil.example/watch?v="+ID));
        assertNull(ExternalLinks.normalize("https://youtube.com@evil.example/watch?v="+ID));
        assertNull(ExternalLinks.normalize("https://evil.example@youtube.com/watch?v="+ID));
        assertNull(ExternalLinks.normalize("https://youtube.com:8443/watch?v="+ID));
        assertNull(ExternalLinks.normalize("https://youtube.com/redirect?q=https://evil.example"));
        assertNull(ExternalLinks.normalize("javascript:alert(1)"));
        assertNull(ExternalLinks.normalize("https://youtu.be/invalid"));
        Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"Look https://example.org and https://youtu.be/"+ID+"?t=5.");
        assertEquals(WATCH+"&t=5",ExternalLinks.fromIntent(share));
        assertNull(ExternalLinks.fromIntent(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"Not a YouTube link")));
    }

    @Test public void clipDataAndAppLinks(){
        Intent text = new Intent(Intent.ACTION_SEND).setType("text/plain");
        text.setClipData(android.content.ClipData.newPlainText("Video", "Check youtu.be/" + ID));
        assertEquals(WATCH, ExternalLinks.fromIntent(text));
        Intent uri = new Intent(Intent.ACTION_SEND).setType("text/plain");
        uri.setClipData(android.content.ClipData.newRawUri("Video", Uri.parse("vnd.youtube:" + ID)));
        assertEquals(WATCH, ExternalLinks.fromIntent(uri));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        for (String raw : new String[]{"vnd.youtube:" + ID, "youtube://watch?v=" + ID,
                "https://www.youtu.be/" + ID, "https://www.youtube-nocookie.com/embed/" + ID}) {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addCategory(Intent.CATEGORY_BROWSABLE)
                    .setPackage(context.getPackageName());
            assertNotNull(raw, context.getPackageManager().resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY));
            assertEquals(WATCH, ExternalLinks.fromIntent(view));
        }
    }

    @Test public void manifestResolvesViewAndShare(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PackageManager pm=c.getPackageManager();
        for(String host:new String[]{"youtube.com","www.youtube.com","m.youtube.com","music.youtube.com","youtu.be"}){
            Intent view=new Intent(Intent.ACTION_VIEW,Uri.parse("https://"+host+"/watch?v="+ID)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(c.getPackageName());
            assertNotNull("Manifest host "+host,pm.resolveActivity(view,PackageManager.MATCH_DEFAULT_ONLY));
        }
        Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(c.getPackageName());
        assertNotNull(pm.resolveActivity(share,PackageManager.MATCH_DEFAULT_ONLY));
        Intent invalid=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.org/watch?v="+ID)).setPackage(c.getPackageName());
        assertNull(pm.resolveActivity(invalid,PackageManager.MATCH_DEFAULT_ONLY));
    }

    @Test public void coldLaunchAndWarmShareReuseActivity()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        c.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("linkSetup14",true).putBoolean("tipShown",true).putBoolean("pip",false).commit();
        Intent first=new Intent(Intent.ACTION_VIEW,Uri.parse("https://youtu.be/"+ID+"?t=5")).setClass(c,MainActivity.class);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(first)){
            awaitUrl(scenario,WATCH+"&t=5");
            scenario.onActivity(a->{
                Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://youtu.be/"+ID+"?t=9");
                // ActivityScenario tracks lifecycle by the original intent filter.
                Intent launch=a.getIntent();
                try { a.onNewIntent(share); assertSame(share,a.getIntent()); }
                finally { a.setIntent(launch); }
            });
            awaitUrl(scenario,WATCH+"&t=9");
        }
    }
    private void awaitUrl(ActivityScenario<MainActivity> scenario,String expected)throws Exception{
        java.util.concurrent.atomic.AtomicReference<String> last=new java.util.concurrent.atomic.AtomicReference<>();
        for(int n=0;n<40;n++){
            scenario.onActivity(a->{try{java.lang.reflect.Field f=MainActivity.class.getDeclaredField("web");f.setAccessible(true);WebView w=(WebView)f.get(a);last.set(w.getOriginalUrl()!=null?w.getOriginalUrl():w.getUrl());}catch(Exception e){throw new AssertionError(e);}});
            if(expected.equals(last.get()))return;
            // YouTube can redirect to another valid host or append parameters.
            if(last.get()!=null&&expected.equals(ExternalLinks.normalize(last.get())))return;
            SystemClock.sleep(250);
        }
        fail("Expected "+expected+", got "+last.get());
    }
}