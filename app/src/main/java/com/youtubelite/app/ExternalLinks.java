package com.youtubelite.app;

import android.content.Intent;
import android.net.Uri;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Accept only known YouTube web destinations; never load arbitrary shared URLs. */
final class ExternalLinks {
    private static final Pattern URL=Pattern.compile("https?://[^\\s<>\"']+",Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO=Pattern.compile("[A-Za-z0-9_-]{11}");
    static boolean isExternal(Intent i){
        return i!=null&&(Intent.ACTION_VIEW.equals(i.getAction())||Intent.ACTION_SEND.equals(i.getAction()));
    }
    static String fromIntent(Intent i){
        if(i==null)return null;
        if(Intent.ACTION_VIEW.equals(i.getAction()))return normalize(i.getDataString());
        if(Intent.ACTION_SEND.equals(i.getAction())){
            CharSequence text;
            try{text=i.getCharSequenceExtra(Intent.EXTRA_TEXT);}catch(RuntimeException e){return null;}
            if(text==null)return null;
            Matcher m=URL.matcher(text);
            while(m.find()){
                String normalized=normalize(m.group().replaceFirst("[.,;:!?)}\\]]+$",""));
                if(normalized!=null)return normalized;
            }
        }
        return null;
    }
    static String normalize(String raw){
        if(raw==null||raw.length()>8192)return null;
        try{
            URI u=new URI(raw.trim());
            String scheme=u.getScheme(),host=u.getHost();
            if(scheme==null||host==null||u.getRawUserInfo()!=null||u.getPort()!=-1)return null;
            if(!"https".equalsIgnoreCase(scheme)&&!"http".equalsIgnoreCase(scheme))return null;
            host=host.toLowerCase(Locale.ROOT);
            boolean shortHost=host.equals("youtu.be");
            if(!shortHost&&!host.equals("youtube.com")&&!host.equals("www.youtube.com")&&!host.equals("m.youtube.com")&&!host.equals("music.youtube.com"))return null;
            Uri source=Uri.parse(u.toASCIIString());
            String path=source.getPath();
            if(path==null||path.isEmpty())path="/";
            String id=null;
            if(shortHost){
                if(source.getPathSegments().size()!=1)return null;
                id=source.getPathSegments().get(0);
            } else if(path.startsWith("/shorts/")||path.startsWith("/live/")||path.startsWith("/embed/")||path.startsWith("/v/")){
                if(source.getPathSegments().size()!=2)return null;
                id=source.getPathSegments().get(1);
            } else if(path.equals("/watch")){
                id=source.getQueryParameter("v");
                if(id==null)return null;
            }
            if(id!=null){
                if(!VIDEO.matcher(id).matches())return null;
                Uri.Builder b=new Uri.Builder().scheme("https").authority("m.youtube.com").path("/watch").appendQueryParameter("v",id);
                // Preserve timestamps, playlists and playback context, drop tracking/redirect parameters.
                for(String k:new String[]{"t","start","end","list","index","time_continue"}){
                    String value=source.getQueryParameter(k);
                    if(value!=null&&!value.isEmpty()&&value.length()<=256)b.appendQueryParameter(k,value);
                }
                String fragment=source.getFragment();
                if(fragment!=null&&fragment.matches("t=[0-9hms]+")&&source.getQueryParameter("t")==null)b.appendQueryParameter("t",fragment.substring(2));
                return b.build().toString();
            }
            if(shortHost)return null;
            // Safe ordinary browse destinations. In particular /redirect and
            // /attribution_link are deliberately not forwarded.
            if(path.equals("/")||path.equals("/playlist")||path.equals("/results")||path.startsWith("/feed/")||
                path.startsWith("/channel/")||path.startsWith("/c/")||path.startsWith("/user/")||path.startsWith("/@")){
                return source.buildUpon().scheme("https").authority("m.youtube.com").fragment(null).build().toString();
            }
            return null;
        }catch(Exception e){return null;}
    }
}