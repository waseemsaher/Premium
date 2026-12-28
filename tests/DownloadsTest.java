package com.youtubelite.app;
import java.util.*;
import org.json.*;

/** Pure queue input tests. Run with a JVM org.json implementation before android.jar on the classpath. */
public final class DownloadsTest {
    private static int checks;
    private static void verify(boolean ok){checks++;if(!ok)throw new AssertionError(checks);}
    private static JSONObject base(String type,String tail)throws Exception{
        return new JSONObject().put("url","https://sample.googlevideo.com/"+tail).put("mimeType",type+"/mp4");
    }
    public static void main(String[] args)throws Exception{
        verify(Downloads.seconds("01:15:45")==4545);
        verify(Downloads.seconds("59:15")==3555);
        verify(Downloads.seconds("٠٢:٠٣")==123);
        verify(Downloads.seconds("")==0);
        for(String s:new String[]{"1:61","-2","1:2:3:4","4:","not a number"}){
            try{Downloads.seconds(s);throw new AssertionError();}catch(IllegalArgumentException e){checks++;}
        }
        verify(Downloads.https("https://x.googlevideo.com/v",true));
        verify(!Downloads.https("https://x.googlevideo.com.evil.test/v",true));
        verify(!Downloads.https("https://youtube.com@evil.test/v",false));
        verify(!Downloads.https("https://127.0.0.1/v",false));
        verify(!Downloads.https("http://sample.googlevideo.com/v",true));
        verify(!Downloads.safe("../../test/abc.mp4").contains("/"));
        JSONArray files=new JSONArray().put(base("audio","aac").put("bitrate",128000))
            .put(base("video","1080").put("height",1080))
            .put(base("video","720").put("height",720).put("audioQuality","medium"))
            .put(base("video","2160").put("height",2160).put("drmFamilies",new JSONArray()))
            .put(base("video","1440").put("height",1440).put("signatureCipher","unavailable"));
        List<Downloads.Format> formats=Downloads.formats(files,"");
        verify(formats.size()==3);
        verify(formats.get(0).audio.endsWith("/aac"));
        verify(Downloads.best(formats,false).url.endsWith("/720"));
        verify(Downloads.best(formats,true).url.endsWith("/aac"));
        verify(Downloads.formats(new JSONArray().put(base("video","silent")),"").isEmpty());
        verify(DownloadService.choose(formats,720,false).url.endsWith("/720"));
        verify(DownloadService.choose(formats,1080,false).audio.endsWith("/aac"));
        verify(DownloadService.choose(formats,0,true).url.endsWith("/aac"));
        verify(DownloadService.choose(formats,240,false)==null);
        verify(DownloadService.choose(Collections.singletonList(formats.get(1)),0,true).ext.equals("m4a"));
        verify(Downloads.formats(null,"https://x.googlevideo.com/path?mime=video%2fmp4").size()==1);
        verify(Downloads.formats(null,"https://x.googlevideo.com/path?mime=video%2Fmp4&range=0-9").isEmpty());
        System.out.println(checks+" download selection tests passed");
        if(args.length>0)System.out.println(Downloads.SCAN);
    }
}
