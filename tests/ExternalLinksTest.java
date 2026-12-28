package com.youtubelite.app;

/** JVM smoke tests. Compile with ExternalLinks.java and the SDK android.jar on the classpath. */
public final class ExternalLinksTest {
    private static final String ID = "aa_Bb-Cc123";
    private static final String WATCH = "https://m.youtube.com/watch?v=" + ID;
    private static int checks;
    private static void check(String expected, String actual) {
        if (!java.util.Objects.equals(expected, actual))
            throw new AssertionError("Expected " + expected + ", got " + actual);
        checks++;
    }
    public static void main(String[] args) {
        for (String url : new String[]{"youtube.com/watch?v=", "https://www.youtube.com/watch/?v=",
                "http://m.youtube.com/shorts/", "https://youtube.com/live/", "https://youtube.com/v/",
                "https://www.youtube-nocookie.com/embed/", "https://music.youtube.com/watch?v=",
                "http://youtu.be/", "www.youtu.be/", "vnd.youtube:", "vnd.youtube://", "youtube://watch?v=",
                "youtube://www.youtube.com/watch?v="}) {
            check(WATCH, ExternalLinks.normalize(url + ID));
        }
        check(WATCH + "&t=3", ExternalLinks.normalize("vnd.youtube:" + ID + "?t=3"));
        check(WATCH + "&t=1m2s", ExternalLinks.normalize("https://youtu.be/" + ID + "#t=1m2s"));
        check(WATCH + "&list=PL1&index=4", ExternalLinks.normalize(WATCH + "&si=ignore&index=4&list=PL1"));
        check(WATCH, ExternalLinks.fromText("Watch (youtu.be/" + ID + ")."));
        check(WATCH, ExternalLinks.fromText("جرب https://youtu.be/" + ID + "،"));
        check(WATCH, ExternalLinks.fromText("Try https://other.example and https://youtu.be/" + ID));
        String link = "https://youtu.be/" + ID;
        for (String message : new String[]{"اتفرج:" + link, "شوف ده 👇" + link, "شوف\u00a0" + link,
                "شوف «" + link + "»", "شوف “" + link + "”", "\u200e" + link + "\u200f",
                "\u2067" + link + "\u2069", link + "…", "شوف👇🏽" + link + "🔥",
                "https://youtube.com/@example " + link, "https://youtube.com/playlist?list=PL123\n" + link,
                link + " https://youtu.be/ZZZZZZZZZZZ", "youtube://shorts/" + ID}) {
            check(WATCH, ExternalLinks.fromText(message));
        }
        check(WATCH + "&t=48", ExternalLinks.normalize("youtube://shorts/" + ID + "?t=48&si=tracking"));
        check("https://m.youtube.com/@example", ExternalLinks.fromText("https://youtube.com/@example"));
        check("https://m.youtube.com/playlist?list=PL123", ExternalLinks.normalize("https://youtube.com/embed/videoseries?list=PL123"));
        check("https://m.youtube.com/playlist?list=PL_1-2&index=4",
            ExternalLinks.normalize("https://www.youtube-nocookie.com/embed/videoseries?list=PL_1-2&index=4&si=foo"));
        check(null, ExternalLinks.normalize("https://youtube.com/embed/videoseries"));
        check(null, ExternalLinks.normalize("https://youtube.com/embed/videoseries?list=PL1%26url%3Dx"));
        check(null, ExternalLinks.normalize("youtube://shorts/" + ID + "/extra"));
        check(null, ExternalLinks.fromText("شوف: https://youtube.com.evil.example/watch?v=" + ID));
        check(null, ExternalLinks.fromText("شوف: https://other.example/shorts/" + ID));
        check("https://m.youtube.com/clip/Test_1", ExternalLinks.normalize("https://youtube.com/clip/Test_1?si=temp"));
        for (String url : new String[]{"https://youtube.com.evil.example/watch?v=", "https://x@youtube.com/watch?v=",
                "https://youtube.com@evil.test/watch?v=", "https://youtube.com:1234/watch?v=", "https://youtu.be/x/",
                "file://youtu.be/", "https://youtube-nocookie.com/watch?v=", "vnd.youtube://invalid/",
                "https://youtube.com/redirect?q=", "https://youtube.com/feed/../redirect?q="}) {
            check(null, ExternalLinks.normalize(url + ID));
        }
        check(null, ExternalLinks.fromText("https://evil.example/youtu.be/" + ID));
        check(null, ExternalLinks.fromText("notyoutube.com/watch?v=" + ID));
        System.out.println(checks + " link checks passed");
    }
}
