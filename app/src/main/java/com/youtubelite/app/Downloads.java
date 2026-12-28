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
        "var f=(v&&v.mediaKeys)?{}:(p.streamingData||{}),ids=[],list=u.searchParams.get('list');"+
        "if(list)document.querySelectorAll('a[href*=\"watch\"]').forEach(function(a){try{var h=new URL(a.href),k=h.searchParams.get('v');"+
        "if(k&&h.searchParams.get('list')===list&&!ids.includes(k)&&ids.length<500)ids.push(k)}catch(e){}});"+
        "if(list&&u.pathname==='/playlist'&&window.ytInitialData){var seen=0;"+
        "(function walk(x){if(!x||typeof x!=='object'||++seen>45000||ids.length>=500)return;"+
        "var item=x.playlistVideoRenderer;if(item&&item.videoId&&item.isPlayable!==false&&!ids.includes(item.videoId))ids.push(item.videoId);"+
        "else Object.keys(x).forEach(function(k){walk(x[k])})})(window.ytInitialData)}"+
        "return {id:id,title:(p.videoDetails||{}).title||document.title,playlist:ids,"+
        "direct:v&&!v.mediaKeys&&!v.srcObject&&id&&(v.currentSrc||'').startsWith('https://')?v.currentSrc:'',"+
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
        if(best(out,false)==null&&https(direct,true)&&!direct.contains("range=")&&
           (direct.toLowerCase(Locale.ROOT).contains("mime=video%2fmp4")||direct.contains("mime=video/mp4"))){
            out.add(new Format(direct,"mp4","MP4"));
        }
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
        if(web==null){new Picker(a,ar,new JSONObject()).main(advanced,false);return;}
        // A slow or suspended renderer should never prevent access to the queue.
        final boolean[] received={false};
        java.util.function.Consumer<String> result=raw->{
            if(received[0]||a.isDestroyed()||a.isFinishing())return;
            received[0]=true;
            JSONObject data;
            try{data=new JSONObject(raw);}catch(Exception e){data=new JSONObject();}
            String normalized=ExternalLinks.normalize(web.getUrl());
            if(normalized!=null&&normalized.startsWith("https://m.youtube.com/watch?v=")){
                String id=Uri.parse(normalized).getQueryParameter("v");
                if(!data.optString("id").equals(id)){
                    data=new JSONObject();
                    try{data.put("id",id).put("title",web.getTitle());}catch(JSONException ignored){}
                }
            }
            Picker picker=new Picker(a,ar,data);
            picker.player=web;
            picker.main(advanced,quick);
        };
        web.postDelayed(()->result.accept("{}"),1600);
        web.evaluateJavascript(SCAN,result::accept);
    }

    static final class Picker {
        final Activity a;final boolean ar;final String title,id;final JSONArray playlist;
        final List<Format> options;
        final boolean hasId;
        WebView player;
        Picker(Activity a,boolean ar,JSONObject data){
            this.a=a;this.ar=ar;title=safe(data.optString("title","Video").replaceFirst(" - YouTube$",""));id=data.optString("id");
            hasId=id.matches("[A-Za-z0-9_-]{11}");
            playlist=data.optJSONArray("playlist");options=formats(data.optJSONArray("formats"),data.optString("direct"));
        }
        String t(String en,String arabic){return ar?arabic:en;}
        void toast(String en,String arabic){Toast.makeText(a,t(en,arabic),Toast.LENGTH_LONG).show();}
        int dp(int n){return Math.round(a.getResources().getDisplayMetrics().density*n);}
        android.graphics.drawable.GradientDrawable surface(int color,int radius){
            android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
            shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;
        }
        TextView text(String value,int size,int color,boolean bold){
            TextView v=new TextView(a);v.setText(value);v.setTextSize(size);v.setTextColor(color);
            v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            if(bold)v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            return v;
        }
        Dialog panel(String heading,View body){
            Dialog d=new Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar);
            LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutDirection(ar?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
            box.setBackground(surface(0xff18181b,23));box.setPadding(dp(14),dp(9),dp(14),dp(14));
            View handle=new View(a);handle.setBackground(surface(0xff606065,3));
            LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(38),dp(4));hp.gravity=Gravity.CENTER_HORIZONTAL;
            box.addView(handle,hp);
            LinearLayout top=new LinearLayout(a);top.setGravity(Gravity.CENTER_VERTICAL);
            TextView h=text(heading,20,0xffffffff,true);h.setPadding(dp(8),dp(12),dp(8),dp(12));
            h.setMaxLines(2);h.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(h,new LinearLayout.LayoutParams(0,-2,1f));
            TextView close=text("×",25,0xffccccd0,false);close.setGravity(Gravity.CENTER);
            close.setContentDescription(t("Close","إغلاق"));close.setOnClickListener(v->d.dismiss());
            top.addView(close,dp(48),dp(48));box.addView(top);
            box.addView(body,new LinearLayout.LayoutParams(-1,-2,1f));d.setContentView(box);
            Window w=d.getWindow();w.setBackgroundDrawableResource(android.R.color.transparent);w.setGravity(Gravity.BOTTOM);
            d.setCanceledOnTouchOutside(true);d.show();
            w.setLayout(Math.min(dp(510),a.getResources().getDisplayMetrics().widthPixels),-2);
            return d;
        }
        void menu(String heading,List<String> labels,List<Runnable> actions){
            ScrollView scroll=new ScrollView(a);
            LinearLayout items=new LinearLayout(a);items.setOrientation(LinearLayout.VERTICAL);scroll.addView(items);
            for(int i=0;i<labels.size();i++){
                final int at=i;
                boolean primary=i==0&&(heading.equals(title)||hasId&&options.isEmpty());
                TextView row=text(labels.get(i),16,0xffffffff,primary);
                row.setMinHeight(dp(53));row.setPadding(dp(16),dp(11),dp(16),dp(11));
                row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),
                    surface(primary?0xffcf2039:0xff29292e,15),null));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(6);items.addView(row,lp);
                row.setTag(at);
            }
            Dialog d=panel(heading,scroll);
            for(int i=0;i<items.getChildCount();i++)items.getChildAt(i).setOnClickListener(v->{d.dismiss();actions.get((int)v.getTag()).run();});
        }
        Format auto(boolean audio){
            Format preferred=best(options,audio);
            if(preferred!=null)return preferred;
            Format video=best(options,false);
            if(audio&&video!=null)return new Format(video.audio.isEmpty()?video.url:video.audio,"m4a","M4A");
            return new Format("",audio?"m4a":"mp4",audio?"M4A":t("Auto","تلقائي"));
        }
        void main(boolean advanced,boolean quick){
            Format video=auto(false);
            boolean current=hasId||!video.url.isEmpty();
            if(quick&&!video.url.isEmpty()){save(video,0,0);return;}
            List<String> rows=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
            if(!video.url.isEmpty()){
                rows.add(t("↓   Save video  ·  ","↓   تنزيل الفيديو  ·  ")+video.display());actions.add(()->save(video,0,0));
            }
            if(!auto(true).url.isEmpty()){
                rows.add(t("Audio only  ·  M4A","الصوت فقط  ·  M4A"));actions.add(()->save(auto(true),0,0));
            }
            if(!options.isEmpty()){
                rows.add(t("Available formats & clips","الجودات المتاحة وقص المقاطع"));actions.add(this::quality);
            }
            if(hasId&&player!=null){
                if(video.url.isEmpty()){
                    rows.add(t("Save during playback  ·  Video","حفظ الفيديو أثناء التشغيل"));actions.add(()->record(false));
                    if(auto(true).url.isEmpty()){
                        rows.add(t("Save during playback  ·  Audio","حفظ الصوت أثناء التشغيل"));actions.add(()->record(true));
                    }
                    rows.add(t("Check for a direct download","البحث عن ملف مباشر"));actions.add(()->save(video,0,0));
                }else{
                    rows.add(t("Save during playback","حفظ أثناء التشغيل"));actions.add(()->record(false));
                }
                rows.add(t("Share video link…","مشاركة رابط الفيديو…"));actions.add(()->{
                    Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://youtu.be/"+id);
                    a.startActivity(Intent.createChooser(share,t("Share link","مشاركة الرابط")));
                });
            }
            if(playlist!=null&&playlist.length()>0){
                rows.add(t("Playlist  ·  ","قائمة التشغيل  ·  ")+playlist.length());actions.add(this::playlistPicker);
            }
            rows.add(t("My downloads","تنزيلاتي"));actions.add(this::history);
            rows.add(t("Paste links","لصق روابط"));actions.add(this::direct);
            menu(current&&video.url.isEmpty()?t("No direct video file","لا يتوفر ملف فيديو مباشر"):current?title:t("Downloads","التنزيلات"),rows,actions);
        }
        void record(boolean audio){
            new AlertDialog.Builder(a).setTitle(t("Save during playback","الحفظ أثناء التشغيل"))
                .setMessage(t("This saves from the current position in real time. Keep the video playing and tap Stop & save when finished. Requires a compatible player and an unprotected video.",
                    "يبدأ الحفظ من اللحظة الحالية ويستغرق مدة المشاهدة نفسها. اترك الفيديو شغال واضغط إيقاف وحفظ عند الانتهاء. يتطلب مشغّلًا متوافقًا وفيديو غير محمي."))
                .setPositiveButton(t("Start","ابدأ"),(d,w)->PlaybackSave.start(a,player,ar,id,title,audio))
                .setNegativeButton(t("Cancel","إلغاء"),null).show();
        }
        void quality(){
            List<String> rows=new ArrayList<>();List<Runnable> act=new ArrayList<>();
            Format video=auto(false);
            for(Format f:options)if(!f.sound()){rows.add(f.display());act.add(()->clip(f));}
            if(best(options,true)==null&&!video.url.isEmpty()){rows.add(t("Audio only  ·  M4A","الصوت فقط  ·  M4A"));act.add(()->clip(auto(true)));}
            for(Format f:options)if(f.sound()){rows.add(f.display());act.add(()->clip(f));}
            menu(t("Quality & clips","الجودة والمقاطع"),rows,act);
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
                JSONObject j=job(title).put("ext",f.ext).put("label",f.label)
                    .put("start",from).put("end",to).put("mode",f.sound()?"audio":"video").put("height",f.height);
                if(hasId)j.put("id",id);
                if(!f.url.isEmpty())j.put("url",f.url).put("audio",f.audio);
                submit(Collections.singletonList(j));
            }catch(Exception e){toast("Could not add file","تعذرت إضافة الملف");}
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
                        try{jobs.add(job(String.format(Locale.ROOT,"%03d ",i+1)+playlist.optString(i)).put("id",playlist.optString(i)).put("index",i+1).put("mode","video").put("height",0));}catch(Exception ignored){}
                    submit(jobs);
                }).setNegativeButton(t("Cancel","إلغاء"),null).show();
        }
        void direct(){
            EditText text=new EditText(a);text.setHint("https://youtu.be/…");text.setMaxLines(6);text.setMinLines(2);
            text.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(t("Paste links","لصق روابط"))
                .setMessage(t("One YouTube video or direct file per line","رابط فيديو يوتيوب أو ملف مباشر في كل سطر"))
                .setView(text).setPositiveButton(t("Save","تنزيل"),null).setNegativeButton(t("Cancel","إلغاء"),null).show();
            dialog.getButton(-1).setOnClickListener(button->{
                List<JSONObject> list=new ArrayList<>();
                String[] links=text.getText().toString().trim().split("\\s+");
                if(links.length>100){text.setError(t("Up to 100 links","الحد الأقصى 100 رابط"));return;}
                for(String raw:links){
                    try{
                        String normalized=ExternalLinks.normalize(raw);
                        if(normalized!=null&&normalized.startsWith("https://m.youtube.com/watch?v=")){
                            String value=Uri.parse(normalized).getQueryParameter("v");
                            list.add(job(value).put("id",value).put("mode","video").put("height",0));
                            continue;
                        }
                        if(!https(raw,false))continue;
                        String name=Uri.parse(raw).getLastPathSegment();
                        if(name==null||!name.matches("(?i).+\\.(mp4|webm|m4a|mp3|ogg|opus)"))continue;
                        int p=name.lastIndexOf('.');
                        list.add(job(safe(name.substring(0,p))).put("url",raw).put("ext",name.substring(p+1).toLowerCase(Locale.ROOT)));
                    }catch(Exception ignored){}
                }
                if(links.length!=list.size()){text.setError(t("Check each link and try again","راجع الروابط وأعد المحاولة"));return;}
                dialog.dismiss();submit(list);
            });
        }
        void submit(List<JSONObject> list){
            if(list.isEmpty()){toast("Select a file first","اختر ملفًا أولاً");return;}
            DownloadService.enqueue(a,list);
            history();
        }
        private void open(JSONObject j){
            try{
                Uri uri=Uri.parse(j.getString("uri"));
                a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,a.getContentResolver().getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            }catch(Exception e){toast("Check the Downloads folder","راجع مجلد التنزيلات");}
        }
        private void remove(JSONObject j){
            new AlertDialog.Builder(a).setTitle(t("Remove this entry?","إزالة هذا العنصر؟"))
                .setMessage(t("Partial files are discarded. Saved files stay on your device.","سيتم حذف الأجزاء المؤقتة فقط. الملفات المكتملة ستبقى على الجهاز."))
                .setPositiveButton(t("Remove","إزالة"),(d,i)->DownloadService.remove(a,j.optString("key")))
                .setNegativeButton(t("Cancel","إلغاء"),null).show();
        }
        final class Jobs extends BaseAdapter implements SharedPreferences.OnSharedPreferenceChangeListener {
            final ListView view;
            List<JSONObject> data=Collections.emptyList();
            Jobs(ListView v){view=v;}
            public int getCount(){return data.size();}
            public JSONObject getItem(int i){return data.get(i);}
            public long getItemId(int i){return i;}
            final Runnable refresh=()->{
                data=DownloadService.jobs(a);Collections.reverse(data);notifyDataSetChanged();
            };
            @Override public void onSharedPreferenceChanged(SharedPreferences prefs,String key){
                view.removeCallbacks(refresh);view.post(refresh);
            }
            final Runnable tick=new Runnable(){
                public void run(){
                    for(int i=0;i<view.getChildCount();i++){
                        View row=view.getChildAt(i);
                        JSONObject j=(JSONObject)row.getTag();
                        if("queued".equals(j.optString("status")))status(row,j);
                    }
                    view.postDelayed(this,800);
                }
            };
            void status(View row,JSONObject j){
                String state=j.optString("status"),key=j.optString("key");
                TextView subtitle=(TextView)row.findViewById(android.R.id.text2);
                boolean active=key.equals(DownloadService.activeKey);
                String summary=t("Waiting","في الانتظار");
                int color=0xffc4c4c8;
                if(state.equals("failed")){color=0xffff8592;summary=j.optString("reason",t("Failed","فشل التنزيل"));}
                else if(state.equals("done")){color=0xff80dbae;summary=t("Saved","تم الحفظ");}
                else if(state.equals("paused"))summary=t("Paused","متوقف مؤقتًا");
                else if(active){
                    String progress=DownloadService.progressText;
                    summary=progress==null||progress.isEmpty()?t("Preparing…","جارٍ التجهيز…"):progress;
                    color=0xffffffff;
                }
                String label=j.optString("label",j.optString("ext"));
                subtitle.setTextColor(color);
                subtitle.setText((label.isEmpty()?"":label+"  ·  ")+summary);
            }
            public View getView(int i,View recycled,ViewGroup parent){
                JSONObject j=getItem(i);
                String state=j.optString("status"),key=j.optString("key");
                boolean done=state.equals("done"),failed=state.equals("failed"),paused=state.equals("paused");
                LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(9),0,dp(9));
                row.setBackground(surface(0xff29292e,15));row.setTag(j);
                LinearLayout info=new LinearLayout(a);info.setOrientation(LinearLayout.VERTICAL);
                TextView name=text(j.optString("title"),15,0xffffffff,true);
                name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);info.addView(name);
                TextView subtitle=text("",13,0xffcccccc,false);subtitle.setId(android.R.id.text2);subtitle.setPadding(0,dp(5),0,0);info.addView(subtitle);
                row.addView(info,new LinearLayout.LayoutParams(0,-2,1f));
                String label=done?t("Open","فتح"):failed?t("Retry","إعادة"):paused?t("Resume","استئناف"):t("Pause","إيقاف");
                TextView action=text(label,14,0xffff8090,true);action.setPadding(dp(7),0,dp(5),0);
                action.setMinHeight(dp(48));action.setMinWidth(dp(48));action.setGravity(Gravity.CENTER);
                action.setOnClickListener(v->{
                    if(done)open(j);
                    else DownloadService.change(a,key,paused||failed?"queued":"paused");
                });
                row.addView(action);
                TextView clear=text("×",21,0xffb6b6bc,false);clear.setGravity(Gravity.CENTER);
                clear.setContentDescription(t("Remove entry","إزالة العنصر"));clear.setOnClickListener(v->remove(j));
                row.addView(clear,dp(45),dp(48));
                status(row,j);return row;
            }
        }
        void history(){
            LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
            ListView list=new ListView(a);list.setDivider(new android.graphics.drawable.ColorDrawable(0x00000000));list.setDividerHeight(dp(7));
            Jobs jobs=new Jobs(list);list.setAdapter(jobs);
            TextView empty=text(t("Open a video and tap Save video, or paste a link.","افتح فيديو واضغط تنزيل الفيديو، أو الصق رابطًا."),15,0xffceced3,false);
            empty.setGravity(Gravity.CENTER);empty.setPadding(dp(15),dp(18),dp(15),dp(18));box.addView(empty);
            list.setEmptyView(empty);
            jobs.refresh.run();
            box.addView(list,new LinearLayout.LayoutParams(-1,Math.min((int)(a.getResources().getDisplayMetrics().heightPixels*.55),dp(112)*Math.min(6,Math.max(1,jobs.getCount()))),1f));
            TextView paste=text(t("+  Paste links","+  لصق روابط"),15,0xffffffff,true);paste.setGravity(Gravity.CENTER);
            paste.setMinHeight(dp(50));box.addView(paste);
            Dialog d=panel(t("My downloads","تنزيلاتي"),box);
            paste.setOnClickListener(v->{d.dismiss();direct();});
            SharedPreferences prefs=a.getSharedPreferences("premium_downloads",Context.MODE_PRIVATE);
            prefs.registerOnSharedPreferenceChangeListener(jobs);list.post(jobs.tick);
            d.setOnDismissListener(ignored->{
                prefs.unregisterOnSharedPreferenceChangeListener(jobs);
                list.removeCallbacks(jobs.tick);list.removeCallbacks(jobs.refresh);
            });
        }
    }
}
