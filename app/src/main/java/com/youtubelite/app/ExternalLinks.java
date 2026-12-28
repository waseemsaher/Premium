package com.youtubelite.app;

import android.content.ClipData;
import android.content.Intent;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only explicit YouTube destinations are accepted from other apps. */
final class ExternalLinks {
    // Share sheets often wrap a link in bidi marks, quotes or adjacent emoji.
    // Keep punctuation used by URLs (e.g. / and @) out of the start boundary.
    private static final String SEPARATORS = "\\s\\p{Z}\\p{Cf}\\p{Pi}\\p{Pf}\\p{So}\\p{Sk}\\uFE0F<>\"'،؛؟…";
    private static final Pattern URL = Pattern.compile(
        "(?:^|[" + SEPARATORS + "(:\\[])((?:https?://|(?:vnd\\.)?youtube:|(?:(?:www|m|music)\\.)?" +
        "(?:youtube(?:-nocookie)?\\.com|youtu\\.be)/)[^" + SEPARATORS + "]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CUSTOM = Pattern.compile(
        "(?:vnd\\.)?youtube:(?://)?(?:((?:www\\.|m\\.)?youtube\\.com/)?watch/?|(?:shorts/)?([a-z0-9_-]{11})/?)([?#].*)?",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final String BASE = "https://m.youtube.com";

    static boolean isExternal(Intent i) {
        return i != null && (Intent.ACTION_VIEW.equals(i.getAction()) || Intent.ACTION_SEND.equals(i.getAction()));
    }

    static String fromIntent(Intent i) {
        if (!isExternal(i)) return null;
        if (Intent.ACTION_VIEW.equals(i.getAction())) return normalize(i.getDataString());
        try {
            String result = fromText(i.getCharSequenceExtra(Intent.EXTRA_TEXT));
            if (isMedia(result)) return result;
            // Read literal text and URI strings only. Never open a provider or a nested intent.
            ClipData clip = i.getClipData();
            if (clip != null) for (int n = 0; n < Math.min(clip.getItemCount(), 16); n++) {
                ClipData.Item item = clip.getItemAt(n);
                String candidate = fromText(item.getText());
                if (isMedia(candidate)) return candidate;
                if (result == null) result = candidate;
                if (item.getUri() != null) {
                    candidate = normalize(item.getUri().toString());
                    if (isMedia(candidate)) return candidate;
                    if (result == null) result = candidate;
                }
            }
            String data = normalize(i.getDataString());
            return isMedia(data) || result == null ? data : result;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean isMedia(String url) {
        return url != null && (url.startsWith(BASE + "/watch?v=") || url.startsWith(BASE + "/clip/"));
    }

    static String fromText(CharSequence text) {
        if (text == null) return null;
        String fallback = null;
        Matcher matcher = URL.matcher(text.subSequence(0, Math.min(text.length(), 65536)));
        while (matcher.find()) {
            String value = matcher.group(1);
            if (value.length() > 8192) continue;
            int end = value.length();
            while (end > 0 && ".,;:!?)}]".indexOf(value.charAt(end - 1)) >= 0) end--;
            String result = normalize(value.substring(0, end));
            if (isMedia(result)) return result;
            if (fallback == null) fallback = result;
        }
        return fallback;
    }

    static String normalize(String raw) {
        if (raw == null || raw.length() > 8192) return null;
        try {
            raw = raw.trim();
            Matcher custom = CUSTOM.matcher(raw);
            if (custom.matches()) {
                String tail = custom.group(3) == null ? "" : custom.group(3);
                raw = (custom.group(2) == null ? BASE + "/watch" : "https://youtu.be/" + custom.group(2)) + tail;
            } else if (!raw.contains("://") && !raw.contains(":")) {
                raw = "https://" + raw;
            }
            URI source = new URI(raw);
            String scheme = source.getScheme(), host = source.getHost();
            if (host == null || source.getRawUserInfo() != null || source.getPort() != -1) return null;
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
            host = host.toLowerCase(Locale.ROOT);
            boolean shortHost = host.equals("youtu.be") || host.equals("www.youtu.be");
            boolean embedHost = host.equals("youtube-nocookie.com") || host.equals("www.youtube-nocookie.com");
            if (!shortHost && !embedHost && !host.equals("youtube.com") && !host.equals("www.youtube.com")
                    && !host.equals("m.youtube.com") && !host.equals("music.youtube.com")) return null;
            String path = source.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
            if (embedHost && !path.startsWith("/embed/")) return null;
            Map<String, String> params = new LinkedHashMap<>();
            if (source.getRawQuery() != null) {
                for (String part : source.getRawQuery().split("&")) {
                    int split = part.indexOf('=');
                    if (split < 1) continue;
                    String key = URLDecoder.decode(part.substring(0, split), "UTF-8");
                    params.putIfAbsent(key, URLDecoder.decode(part.substring(split + 1), "UTF-8"));
                }
            }
            String id;
            if (shortHost) {
                id = path.substring(1);
            } else if (path.equals("/embed/videoseries")) {
                // "videoseries" itself has 11 letters but denotes a playlist.
                String list = params.get("list");
                if (list == null || !list.matches("[A-Za-z0-9_-]{1,256}")) return null;
                String index = params.get("index");
                return BASE + "/playlist?list=" + list +
                    (index != null && index.matches("[0-9]{1,9}") ? "&index=" + index : "");
            } else if (path.startsWith("/shorts/") || path.startsWith("/live/") || path.startsWith("/embed/") || path.startsWith("/v/")) {
                id = path.substring(path.indexOf('/', 1) + 1);
            } else if (path.equals("/watch")) {
                id = params.get("v");
            } else if (path.matches("/clip/[A-Za-z0-9_-]{1,256}")) {
                return BASE + path;
            } else if (path.equals("/") || path.equals("/playlist") || path.equals("/results") || path.startsWith("/feed/")
                    || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/") || path.startsWith("/@")) {
                if (source.getPath().contains("..") || source.getPath().contains("\\")) return null;
                return BASE + path + (source.getRawQuery() == null ? "" : "?" + source.getRawQuery());
            } else return null;
            if (id == null || !VIDEO.matcher(id).matches()) return null;
            String fragment = source.getFragment();
            if (fragment != null && fragment.matches("t=[0-9hms]+")) params.putIfAbsent("t", fragment.substring(2));
            StringBuilder url = new StringBuilder(BASE + "/watch?v=" + id);
            for (String key : new String[]{"t", "start", "end", "list", "index", "time_continue", "lc"}) {
                String value = params.get(key);
                if (value != null && !value.isEmpty() && value.length() <= 256)
                    url.append('&').append(key).append('=').append(URLEncoder.encode(value, "UTF-8"));
            }
            return url.toString();
        } catch (Exception ignored) {
            return null;
        }
    }
}
