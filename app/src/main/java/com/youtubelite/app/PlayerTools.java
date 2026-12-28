package com.youtubelite.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.*;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Small activity-scoped controls, with no background polling or JS bridge. */
final class PlayerTools {
    private final Activity a;
    private final WebView web;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private boolean ar, destroyed;
    private Dialog dialog;
    private View overlay;
    private TextView hud;
    private long stopAt, lastSample, lastStore, watched, saved;
    private boolean wasPlaying, autoQueue;
    private String queuedId="";
    private float lastRate = 1;
    private String channel="", media="", loopId="";
    private double start=-1, end=-1;
    private static final int RED=0xffef334c;
    private static final String GET="var v=window.__ylVideo?window.__ylVideo():document.querySelector('video');";
    private final Runnable stop=()->{
        stopAt=0;
        autoQueue=false;
        command("pause",0);
        notice(t("Sleep timer finished","انتهى مؤقت النوم"));
    };

    PlayerTools(Activity a, WebView web) {
        this.a=a; this.web=web;
        prefs=a.getSharedPreferences("settings",0);
        audio=a.getSystemService(AudioManager.class);
        watched=prefs.getLong("watchMs",0); saved=prefs.getLong("savedMs",0);
    }
    private String t(String en,String arabic){return ar?arabic:en;}
    private int dp(float n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private boolean dark(){return (a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;}
    private int ink(){return dark()?0xfff6f6f6:0xff181818;}
    private int muted(){return dark()?0xffbdbdbd:0xff545454;}
    private int tile(){return dark()?0xff303030:0xffededed;}
    private void notice(String value){if(!destroyed)Toast.makeText(a,value,Toast.LENGTH_SHORT).show();}
    private GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private TextView text(String value,int size,boolean bold){
        TextView v=new TextView(a);v.setText(value);v.setTextSize(size);v.setTextColor(ink());
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return v;
    }
    private TextView chip(String name,Runnable action){
        TextView v=text(name,15,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(46));v.setMinWidth(dp(46));
        v.setPadding(dp(8),0,dp(8),0);v.setBackground(bg(tile(),24));v.setOnClickListener(x->action.run());
        return v;
    }
    private LinearLayout line(){LinearLayout b=new LinearLayout(a);b.setGravity(Gravity.CENTER_VERTICAL);return b;}
    private void hide(){if(dialog!=null){dialog.dismiss();dialog=null;}}
    private LinearLayout sheet(String title){
        hide();
        dialog=new Dialog(a);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(ar?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        panel.setPadding(dp(18),dp(9),dp(18),dp(16));
        GradientDrawable shape=bg(dark()?0xff1c1c1c:Color.WHITE,0);float r=dp(24);
        shape.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});panel.setBackground(shape);
        View handle=new View(a);handle.setBackground(bg(0xff929292,3));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(34),dp(4));hp.gravity=Gravity.CENTER_HORIZONTAL;panel.addView(handle,hp);
        LinearLayout top=line();top.setPadding(0,dp(8),0,dp(6));top.addView(text(title,19,true),new LinearLayout.LayoutParams(0,-2,1));
        TextView close=chip("×",this::hide);close.setContentDescription(t("Close","إغلاق"));close.setTextSize(23);
        top.addView(close);panel.addView(top);
        ScrollView scroll=new ScrollView(a);LinearLayout body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        dialog.setContentView(panel);dialog.setCanceledOnTouchOutside(true);
        Window w=dialog.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setGravity(Gravity.BOTTOM);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();w.setLayout(-1,-2);w.setDimAmount(.42f);
        return body;
    }
    private void hint(LinearLayout box,String value){
        TextView v=text(value,14,false);v.setTextColor(muted());v.setPadding(dp(6),dp(8),dp(6),dp(10));box.addView(v);
    }
    private TextView row(LinearLayout box,String label,Runnable action){
        TextView v=text(label,16,false);v.setPadding(dp(6),dp(12),dp(6),dp(12));v.setMinHeight(dp(52));
        v.setMaxLines(3);v.setEllipsize(TextUtils.TruncateAt.END);
        android.util.TypedValue tv=new android.util.TypedValue();a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,tv,true);
        if(tv.resourceId!=0)v.setBackgroundResource(tv.resourceId);
        v.setOnClickListener(x->{hide();action.run();});box.addView(v);return v;
    }
    static String label(double d){
        return String.format(Locale.US,"%.2f",d).replaceFirst("\\.00$","").replaceFirst("(\\.\\d)0$","$1")+"×";
    }
    static String clock(long s){
        return s>=3600?String.format(Locale.US,"%d:%02d:%02d",s/3600,s/60%60,s%60):String.format(Locale.US,"%02d:%02d",s/60,s%60);
    }
    void speed(boolean arabic,double current,DoubleConsumer set){
        ar=arabic;
        LinearLayout b=sheet(t("Playback speed","سرعة التشغيل"));
        SeekBar seek=new SeekBar(a);seek.setMax(155);seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek.setProgressTintList(ColorStateList.valueOf(RED));seek.setThumbTintList(ColorStateList.valueOf(RED));
        int initial=(int)Math.round((current-.25)*20);
        if(channel.length()>0&&prefs.contains("rate_"+channel))initial=prefs.getInt("rate_"+channel,initial);
        seek.setProgress(initial);
        TextView amount=text(label((seek.getProgress()+5)/20d),30,true);amount.setGravity(Gravity.CENTER);
        LinearLayout controls=line();controls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        controls.addView(chip("−",()->seek.setProgress(seek.getProgress()-1)));
        controls.addView(amount,new LinearLayout.LayoutParams(0,dp(56),1));
        controls.addView(chip("+",()->seek.setProgress(seek.getProgress()+1)));b.addView(controls);
        b.addView(seek,new LinearLayout.LayoutParams(-1,dp(46)));
        HorizontalScrollView strip=new HorizontalScrollView(a);strip.setHorizontalScrollBarEnabled(false);
        LinearLayout presets=line();presets.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);strip.addView(presets);
        for(int n:new int[]{10,15,20,25,30,35,40,50,60,80,100,120,160}){
            TextView pill=chip(label(n/20d),()->seek.setProgress(n-5));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(42));lp.rightMargin=dp(6);presets.addView(pill,lp);
        }
        b.addView(strip);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int value,boolean user){amount.setText(label((value+5)/20d));}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });
        hint(b,t("Fine tune by 0.05×. Some devices mute audio above 4×.","عدّل بخطوة 0.05×. قد ينقطع الصوت فوق 4× على بعض الأجهزة."));
        String artist=channel;
        CheckBox local=new CheckBox(a);local.setText(t("Only this channel","لهذه القناة فقط"));local.setTextColor(ink());
        local.setChecked(prefs.contains("rate_"+artist));
        if(!artist.isEmpty())b.addView(local);
        TextView done=chip(t("Apply","تطبيق"),()->{
            int progress=seek.getProgress();double value=(progress+5)/20d;
            if(local.isChecked()&&!artist.isEmpty()){
                prefs.edit().putInt("rate_"+artist,progress).apply();
                if(artist.equals(channel))applyRate(value);
            }else{
                prefs.edit().remove("rate_"+artist).apply();
                set.accept(value);
            }
            hide();
        });
        done.setBackground(bg(ink(),25));done.setTextColor(dark()?Color.BLACK:Color.WHITE);b.addView(done);
    }
    private void applyRate(double value){js(GET+"if(v){window.__ylSpeed="+value+";v.playbackRate="+value+";}");}
    void show(boolean arabic){
        ar=arabic;LinearLayout b=sheet(t("Player tools","أدوات المشغّل"));
        row(b,t("Sleep timer","مؤقت النوم"),()->timer(ar));
        row(b,t("Listening screen","شاشة الاستماع"),()->cover(true));
        row(b,t("Lock touch controls","قفل اللمس"),()->cover(false));
        row(b,t("Up next","قائمة الانتظار"),()->queue(ar));
        row(b,t("Chapters","الفصول"),this::chapters);
        row(b,t("Notes & bookmarks","الملاحظات والعلامات"),this::marks);
        row(b,t("Repeat a section","تكرار جزء"),this::repeat);
        row(b,t("Playback statistics","إحصائيات المشاهدة"),this::stats);
        boolean on=prefs.getBoolean("verticalSwipe",true);
        row(b,t("Fullscreen side swipes","السحب الجانبي في ملء الشاشة")+"   "+(on?"✓":"–"),()->{
            prefs.edit().putBoolean("verticalSwipe",!on).apply();show(ar);
        });
        hint(b,t("Swipe vertically on the left for brightness or on the right for volume.","اسحب رأسيًا على اليسار للسطوع أو اليمين للصوت."));
    }
    void timer(boolean arabic){
        ar=arabic;LinearLayout b=sheet(t("Sleep timer","مؤقت النوم"));
        if(stopAt>0)row(b,t("Cancel timer","إلغاء المؤقت")+" · "+clock(Math.max(0,stopAt-SystemClock.elapsedRealtime())/1000),()->{main.removeCallbacks(stop);stopAt=0;});
        for(int n:new int[]{5,10,15,30,45,60,90,120})row(b,n+t(" minutes"," دقيقة"),()->{
            main.removeCallbacks(stop);stopAt=SystemClock.elapsedRealtime()+n*60000L;main.postDelayed(stop,n*60000L);
            notice(t("Playback will pause in ","سيتوقف التشغيل بعد ")+n+t(" min"," دقيقة"));
        });
    }
    private void stats(){
        LinearLayout b=sheet(t("Playback statistics","إحصائيات المشاهدة"));
        hint(b,t("Estimated for this device","تقديرات على هذا الجهاز"));
        hint(b,t("Watch time","وقت المشاهدة")+"   "+clock(watched/1000));
        hint(b,t("Time saved above 1×","الوقت الموفّر فوق 1×")+"   "+clock(saved/1000));
        row(b,t("Reset counters","تصفير العدادات"),()->{watched=saved=0;store();});
    }
    private void store(){prefs.edit().putLong("watchMs",watched).putLong("savedMs",saved).apply();}
    void tick(String videoId,String artist,boolean playing,float rate){
        long now=SystemClock.elapsedRealtime(),elapsed=now-lastSample;
        if(wasPlaying&&playing&&elapsed>0&&elapsed<9000){
            watched+=elapsed;saved+=Math.round(elapsed*Math.max(0,lastRate-1));
            if(now-lastStore>=30000){store();lastStore=now;}
        }
        lastSample=now;wasPlaying=playing;lastRate=rate;
        if(stopAt>0&&now>=stopAt){main.removeCallbacks(stop);stop.run();}
        if(videoId==null||videoId.length()!=11){channel=media="";return;}
        String newChannel=artist==null||artist.equals("YouTube Lite")||artist.equals("Premium")?"":artist;
        if(!videoId.equals(media)||!newChannel.equals(channel)){
            boolean reset=!channel.isEmpty()&&prefs.contains("rate_"+channel);
            media=videoId;channel=newChannel;
            if(!loopId.equals(media)&&start>=0)clearLoop();
            if(!channel.isEmpty()&&prefs.contains("rate_"+channel))applyRate((prefs.getInt("rate_"+channel,15)+5)/20d);
            else if(reset)applyRate(Double.longBitsToDouble(prefs.getLong("speed",Double.doubleToLongBits(1))));
        }
    }
    private boolean trusted(){
        if(destroyed||web.getUrl()==null)return false;
        Uri u=Uri.parse(web.getUrl());String h=u.getHost();
        return "https".equals(u.getScheme())&&h!=null&&(h.equals("youtube.com")||h.endsWith(".youtube.com"));
    }
    private String id(){
        if(!trusted())return "";
        Uri u=Uri.parse(web.getUrl());String x=u.getQueryParameter("v");
        if(x==null&&u.getPathSegments().size()>=2&&"shorts".equals(u.getPathSegments().get(0)))x=u.getPathSegments().get(1);
        return x!=null&&x.matches("[a-zA-Z0-9_-]{11}")?x:"";
    }
    private void js(String body){if(trusted())web.evaluateJavascript("(function(){"+body+"})()",null);}
    private void command(String c,double value){
        js("if(window.__ylMediaCommand)window.__ylMediaCommand('"+c+"',"+value+");");
    }
    private void position(DoubleConsumer callback){
        String video=id();if(video.isEmpty()){notice(t("Open a video first","افتح فيديو أولًا"));return;}
        web.evaluateJavascript("(function(){"+GET+"return v?v.currentTime:-1})()",result->{
            if(destroyed||!id().equals(video))return;
            try{double time=Double.parseDouble(result==null?"-1":result);if(time>=0&&Double.isFinite(time)){callback.accept(time);return;}}catch(NumberFormatException ignored){}
            notice(t("No active video","لا يوجد فيديو نشط"));
        });
    }
    private JSONArray read(String key){
        try{return new JSONArray(prefs.getString(key,"[]"));}catch(Exception e){return new JSONArray();}
    }
    private void save(String key,JSONArray list){prefs.edit().putString(key,list.toString()).apply();}
    void queue(boolean arabic){
        ar=arabic;LinearLayout b=sheet(t("Up next","قائمة الانتظار"));
        JSONArray list=read("queue");
        String video=id();
        if(!video.isEmpty())row(b,t("＋   Add current video","＋   إضافة الفيديو الحالي"),()->{
            for(int i=0;i<list.length();i++)if(video.equals(list.optJSONObject(i).optString("id"))){queue(ar);return;}
            if(list.length()>=100){notice(t("Queue full","القائمة ممتلئة"));return;}
            try{
                String title=web.getTitle();if(title==null||title.isEmpty())title=video;
                list.put(new JSONObject().put("id",video).put("title",title.substring(0,Math.min(160,title.length()))));
                save("queue",list);
            }catch(Exception ignored){}
            queue(ar);
        });
        if(list.length()==0)hint(b,t("Add videos here, then tap one to start your queue.","أضف الفيديوهات هنا ثم اختر فيديو لبدء التشغيل."));
        for(int i=0;i<list.length();i++){
            int index=i;JSONObject entry=list.optJSONObject(i);if(entry==null)continue;
            TextView item=row(b,(index+1)+"    "+entry.optString("title"),()->playNext(index));
            item.setOnLongClickListener(v->{list.remove(index);save("queue",list);queue(ar);return true;});
        }
        if(list.length()>0)hint(b,t("Hold a video to remove it. Tap to play and continue with the rest.","اضغط مطولًا للحذف. اضغط للتشغيل ثم متابعة بقية القائمة."));
        if(autoQueue)row(b,t("Stop automatic advance","إيقاف الانتقال التلقائي"),()->autoQueue=false);
    }
    private void playNext(int index){
        JSONArray list=read("queue");JSONObject item=list.optJSONObject(index);
        if(item==null){autoQueue=false;return;}
        String v=item.optString("id");if(!v.matches("[a-zA-Z0-9_-]{11}"))return;
        list.remove(index);save("queue",list);autoQueue=list.length()>0;queuedId=v;
        clearLoop();web.loadUrl("https://m.youtube.com/watch?v="+v+"&hl="+(ar?"ar":"en"));
    }
    void ended(){if(autoQueue&&!destroyed&&trusted()&&id().equals(queuedId))playNext(0);}
    private void marks(){
        String video=id();if(video.isEmpty()){notice(t("Open a video first","افتح فيديو أولًا"));return;}
        String key="marks_"+video;JSONArray list=read(key);
        LinearLayout b=sheet(t("Notes & bookmarks","الملاحظات والعلامات"));
        EditText field=new EditText(a);field.setHint(t("Optional note","ملاحظة اختيارية"));field.setTextColor(ink());field.setHintTextColor(muted());
        field.setMaxLines(4);field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});b.addView(field);
        row(b,t("＋   Save current time","＋   حفظ التوقيت الحالي"),()->{
            if(video.equals(id()))position(time->{
                try{list.put(new JSONObject().put("time",time).put("note",field.getText().toString().trim()));save(key,list);}catch(Exception ignored){}
                marks();
            });
        });
        if(list.length()>0)hint(b,t("Tap to seek · Hold to remove","اضغط للانتقال · اضغط مطولًا للحذف"));
        for(int i=0;i<list.length();i++){
            int n=i;JSONObject mark=list.optJSONObject(i);if(mark==null)continue;
            double time=mark.optDouble("time",0);
            TextView item=row(b,clock((long)time)+"    "+mark.optString("note"),()->{if(video.equals(id()))command("seek",time);});
            item.setOnLongClickListener(x->{list.remove(n);save(key,list);marks();return true;});
        }
    }
    private void chapters(){
        String video=id();if(video.isEmpty()){notice(t("Open a video first","افتح فيديو أولًا"));return;}
        String script="(function(){let x={},u=new URL(location.href).searchParams.get('v');"+
            "const add=(n,s)=>{if(Number.isFinite(n)&&n>=0&&s&&Object.keys(x).length<200)x[Math.floor(n)]=String(s).slice(0,150)};"+
            "const res=window.ytInitialPlayerResponse||{};if((res.videoDetails||{}).videoId===u){"+
            "let desc=res.videoDetails.shortDescription||'';for(let line of desc.split('\\n')){let m=line.match(/^\\s*(?:([0-9]+):)?([0-9]{1,2}):([0-9]{2})\\s+(.+)/);if(m)add((+m[1]||0)*3600+60*m[2]+(+m[3]),m[4]);}}"+
            "let el=document.querySelectorAll('ytm-macro-markers-list-item-renderer a,ytm-structured-description-content-renderer a[href*=\"t=\"]');"+
            "for(let e of el){let url=new URL(e.href,location.href),t=url.searchParams.get('t');if(t&&url.searchParams.get('v')===u&&/^[0-9]+s?$/.test(t))add(parseInt(t,10),e.parentElement.innerText)}return x;})()";
        web.evaluateJavascript(script,data->{
            if(destroyed||!video.equals(id()))return;
            LinearLayout b=sheet(t("Chapters","الفصول"));
            try{
                JSONObject map=new JSONObject(data);java.util.Iterator<String> keys=map.keys();
                if(keys.hasNext()){
                    while(keys.hasNext()){String key=keys.next();int sec=Integer.parseInt(key);row(b,clock(sec)+"    "+map.optString(key),()->command("seek",sec));}
                    return;
                }
            }catch(Exception ignored){}
            hint(b,t("No chapter timestamps found. Try opening the description first.","لم نجد توقيتات للفصول. جرّب فتح وصف الفيديو أولًا."));
        });
    }
    private void clearLoop(){
        start=end=-1;loopId="";
        js("if(window.__ptStop)window.__ptStop();");
    }
    private void repeat(){
        LinearLayout b=sheet(t("Repeat a section","تكرار جزء"));
        if(start>=0&&!id().equals(loopId))clearLoop();
        row(b,t("Set start here","حدّد البداية هنا")+(start<0?"":"   "+clock((long)start)),()->position(ts->{clearLoop();start=ts;loopId=id();notice(t("Choose an end point next","اختر نقطة النهاية بعد ذلك"));}));
        if(start>=0){
            row(b,t("Set end here","حدّد النهاية هنا")+(end<0?"":"   "+clock((long)end)),()->position(ts->{
                if(ts<=start+.3||!id().equals(loopId)){notice(t("Choose a later time","اختر توقيتًا بعد البداية"));return;}
                end=ts;
                js(GET+"if(!v)return;if(window.__ptStop)window.__ptStop();let path=location.pathname,vid=new URL(location.href).searchParams.get('v');"+
                    "let check=()=>{if(location.pathname!==path||new URL(location.href).searchParams.get('v')!==vid){window.__ptStop();return;}if(v.currentTime>="+end+")v.currentTime="+start+"};"+
                    "window.__ptStop=()=>{v.removeEventListener('timeupdate',check);delete window.__ptStop};v.addEventListener('timeupdate',check);v.currentTime="+start+";");
                notice(t("Loop enabled","تم تفعيل التكرار"));
            }));
            row(b,t("Clear loop","إلغاء التكرار"),this::clearLoop);
        }
    }
    private void cover(boolean listening){
        clearOverlay();FrameLayout shade=new FrameLayout(a);
        shade.setBackgroundColor(listening?Color.BLACK:Color.TRANSPARENT);
        shade.setClickable(true);
        LinearLayout box=new LinearLayout(a);box.setGravity(Gravity.CENTER);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(12),dp(16),dp(12));
        if(listening){
            TextView title=text(t("Listening screen","شاشة الاستماع"),20,true);title.setTextColor(Color.WHITE);box.addView(title);
            TextView hint=text(t("Video still uses data","يستمر استهلاك بيانات الفيديو"),14,false);hint.setTextColor(Color.LTGRAY);box.addView(hint);
            LinearLayout player=line();player.setPadding(0,dp(20),0,dp(20));
            player.addView(chip("−10",()->command("relative",-10)));
            player.addView(chip("▶  Ⅱ",()->js(GET+"if(v&&window.__ylMediaCommand)window.__ylMediaCommand(v.paused?'play':'pause',0);")));
            player.addView(chip("+10",()->command("relative",10)));box.addView(player);
        }
        TextView unlock=chip(listening?t("Show video","عرض الفيديو"):t("Unlock","إلغاء القفل"),this::clearOverlay);
        unlock.setBackground(bg(0xe6232323,24));unlock.setTextColor(Color.WHITE);box.addView(unlock);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,listening?Gravity.CENTER:Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM);
        shade.addView(box,lp);overlay=shade;a.addContentView(shade,new ViewGroup.LayoutParams(-1,-1));
        if(!listening){
            Runnable fade=()->box.setVisibility(View.INVISIBLE);
            box.postDelayed(fade,2500);shade.setOnClickListener(x->{box.removeCallbacks(fade);box.setVisibility(View.VISIBLE);box.postDelayed(fade,2500);});
        }
    }
    void clearOverlay(){
        hide();
        if(overlay!=null&&overlay.getParent() instanceof ViewGroup)((ViewGroup)overlay.getParent()).removeView(overlay);
        overlay=null;drag=0;
    }
    boolean back(){if(overlay==null)return false;clearOverlay();return true;}
    private int drag;
    private float dx,dy,initial;
    private final Runnable hideHud=()->{if(hud!=null)hud.setVisibility(View.GONE);};
    boolean gesture(MotionEvent e){
        if(overlay!=null||destroyed||audio==null)return false;
        int action=e.getActionMasked();
        View decor=a.getWindow().getDecorView();
        int w=decor.getWidth(),h=decor.getHeight();
        if(action==MotionEvent.ACTION_DOWN){
            ar=prefs.getBoolean("arabic",ar);
            drag=0;if(!prefs.getBoolean("verticalSwipe",true)||h<=0||w<=0)return false;
            dx=e.getX();dy=e.getY();
            // Reserve the rightmost strip for the draggable Premium button.
            if(dy<dp(48)||dy>h-dp(64)||dx<dp(15)||dx>w-dp(52))return false;
            if(dx<w*.24f)drag=1;else if(dx>w*.76f)drag=2;
            return false;
        }
        if(drag==0)return false;
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP){boolean consumed=drag>2;drag=0;return consumed;}
        if(e.getPointerCount()!=1){if(drag<=2)drag=0;return drag>2;}
        if(action!=MotionEvent.ACTION_MOVE||h==0)return drag>2;
        if(drag<=2){
            if(Math.abs(e.getX()-dx)>dp(18)){drag=0;return false;}
            if(Math.abs(e.getY()-dy)<dp(23))return false;
            MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
            decor.dispatchTouchEvent(cancel);cancel.recycle();
            drag+=2;
            if(drag==3){
                initial=a.getWindow().getAttributes().screenBrightness;
                if(initial<0)initial=Settings.System.getInt(a.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128)/255f;
            }else initial=audio.getStreamVolume(AudioManager.STREAM_MUSIC)/(float)Math.max(1,audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        }
        float level=Math.max(drag==3?.04f:0,Math.min(1f,initial+(dy-e.getY())/(h*.65f)));
        if(drag==3){
            WindowManager.LayoutParams p=a.getWindow().getAttributes();p.screenBrightness=level;a.getWindow().setAttributes(p);
        }else{
            int vol=Math.round(level*audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            try{if(vol!=audio.getStreamVolume(AudioManager.STREAM_MUSIC))audio.setStreamVolume(AudioManager.STREAM_MUSIC,vol,0);}
            catch(SecurityException ignored){}
        }
        if(hud==null){
            hud=text("",16,true);hud.setTextColor(Color.WHITE);hud.setBackground(bg(0xdb222222,20));
            hud.setPadding(dp(14),dp(8),dp(14),dp(8));
            ((ViewGroup)decor).addView(hud,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        }
        hud.setText((drag==3?t("Brightness","السطوع"):t("Volume","الصوت"))+"  "+Math.round(level*100)+"%");
        hud.setVisibility(View.VISIBLE);main.removeCallbacks(hideHud);main.postDelayed(hideHud,700);return true;
    }
    void destroy(){
        destroyed=true;hide();clearOverlay();store();main.removeCallbacksAndMessages(null);
        if(hud!=null&&hud.getParent() instanceof ViewGroup)((ViewGroup)hud.getParent()).removeView(hud);
        hud=null;
    }
}
