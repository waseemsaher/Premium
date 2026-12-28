package com.youtubelite.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Rect;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import android.content.pm.ActivityInfo;
import android.view.WindowManager;
import android.graphics.drawable.GradientDrawable;
import android.content.res.Configuration;
import android.net.Uri;
import android.app.PictureInPictureParams;
import android.os.Build;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.widget.Toast;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class MainActivity extends Activity {
    private final LinkSetup links = new LinkSetup(this);
    private String HOME = "https://m.youtube.com/?hl=en";

    // YouTube can infer a language from the network even on English devices.
    String entryUrl(String url) {
        if (url == null) return HOME;
        Uri u = Uri.parse(url);
        if (u.getQueryParameter("hl") != null) return url;
        return u.buildUpon().appendQueryParameter("hl", ar?"ar":"en").build().toString();
    }
    private static final double[] SPEEDS = {0.5, 1, 1.25, 1.5, 1.75, 2, 2.25, 2.5, 3, 3.5, 4};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> adHosts = new HashSet<>(Arrays.asList(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com",
            "adservice.google.com", "pagead2.googlesyndication.com"));
    private SharedPreferences prefs;
    private FrameLayout root, browserContainer;
    private LinearLayout controls;
    private int previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private WebView web;
    private boolean downloadRecoveryDone;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private boolean restoring;
    private boolean playing;
    private boolean hasVideo;
    private boolean activityVisible = true;
    private boolean backgroundArmed;
    private boolean leaving;
    private long lastPlayingAt;
    private String pipStatus = "Not attempted";
    private String mediaStatus = "No video";
    private String playbackScript = "";
    private String adScript = "", focusScript = "";
    private boolean detailsPending;
    private int pageGeneration;
    private long lastSavedAt, lastPublishedAt;
    private long lastPublishedPosition;
    private float lastPublishedRate = -1;
    private int lastPublishedState = -1;
    private final android.util.LruCache<String, android.graphics.Bitmap> artworkCache = new android.util.LruCache<String, android.graphics.Bitmap>(768 * 1024) {
        @Override protected int sizeOf(String key, android.graphics.Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private boolean useEarlyScript;
    private android.media.session.MediaSession mediaSession;
    private int videoWidth = 16, videoHeight = 9;
    private Rect videoRect;
    private String videoTitle = "Premium";
    private String videoArtist = "Premium", artworkKey = "";
    private android.graphics.Bitmap artwork, publishedArtwork;
    private String publishedTitle = "", publishedArtist = "";
    private long publishedDuration = Long.MIN_VALUE;
    private final java.util.concurrent.ExecutorService artworkWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private WebView browseWeb;
    private FrameLayout miniControls;
    private android.widget.ImageButton miniPlay;
    private float miniX = -1, miniY = -1;
    private int miniWidth, miniHeight;
    private int normalWebWidth;
    private boolean pipTransition;
    private long mediaRevision;
    private String browseOnlyScript = "";
    private boolean miniActive, miniGesture, miniConsumed;
    private float miniDownX, miniDownY;
    private String browseResumeUrl = HOME;
    private long durationMs = -1, positionMs;
    private float actualRate = 1f;
    private boolean inPip;
    private boolean serviceRunning;
    private float touchDownX, touchDownY;
    private Button loadStatus;
    private String pendingPage;
    private boolean failed;
    private void startLoading(String url) {
        pendingPage = url;
        failed = false;
        loadStatus.setVisibility(View.GONE);
    }
    private void pageReady(String url) {
        if (!failed && url != null && url.equals(pendingPage)) pendingPage = null;
    }
    private void pageFailed(String url) {
        if (!isYouTube(url) || !url.equals(pendingPage)) return;
        failed = true;
        loadStatus.setVisibility(View.VISIBLE);
        if(retries++<2)handler.postDelayed(()->{
            if(web!=null&&failed&&url.equals(pendingPage)&&activityVisible&&!inPip&&!miniActive){
                android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
                if(cm!=null&&cm.getActiveNetwork()!=null){startLoading(url);web.loadUrl(url);}
            }
        },retries==1?2500:7000);
    }
    private double speed = 1.0;

    private final Runnable syncPosition = new Runnable() {
        @Override public void run() {
            if (web != null && (activityVisible||inPip||playing||backgroundArmed) && isYouTube(web.getUrl())) pollMediaDetails();
            handler.postDelayed(this, hasVideo || backgroundArmed || inPip ? 2000 : 5000);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        advanced=prefs.getBoolean("advanced","advanced".equals(readAsset("edition")));
        ar=prefs.getBoolean("arabic","ar".equals(java.util.Locale.getDefault().getLanguage()));
        setArabic(ar);
        browseResumeUrl=HOME;
        speed = Double.longBitsToDouble(prefs.getLong("speed", Double.doubleToLongBits(1.0)));
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        initMediaSession();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setBackgroundColor(Color.rgb(23, 23, 23));
        // No custom toolbar. YouTube occupies the whole display.
        browserContainer = new FrameLayout(this);
        page.addView(browserContainer, new LinearLayout.LayoutParams(-1, 0, 1));
        web = new PlaybackWebView(this);
        playbackScript = readAsset("playback.js");
        adScript = readAsset("ads.js");
        focusScript = readAsset("focus.js");
        browseOnlyScript = readAsset("browse.js");
        web.setBackgroundColor(Color.BLACK);
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        browserContainer.addView(web, new FrameLayout.LayoutParams(-1, -1));
        browserContainer.addOnLayoutChangeListener((v,l,top,r,b,ol,ot,orr,ob)->{
            if(web==null)return;
            if(inPip&&fullscreen==null){if(miniActive)applyMiniLayout();else applyExternalPipLayout();}
            else if(miniActive&&!pipTransition&&!inPip&&(r-l!=orr-ol||b-top!=ob-ot))applyMiniLayout();
            else if(!miniActive&&!pipTransition&&r-l>dp(280))normalWebWidth=r-l;
        });
        loadStatus = button("Couldn’t load page · Tap to retry", () -> {
            if (web != null && isYouTube(pendingPage)) {
                retries=0;startLoading(pendingPage);
                web.loadUrl(pendingPage);
            }
        });
        loadStatus.setBackgroundColor(0xee242424);
        loadStatus.setPadding(dp(16),0,dp(16),0);
        browserContainer.addView(loadStatus,new FrameLayout.LayoutParams(-2,dp(46),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
        tools=new PlayerTools(this,web);
        initPill();
        startLoading(HOME);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        Set<String> origins = new HashSet<>(Arrays.asList("https://youtube.com", "https://*.youtube.com"));
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "YLMedia", origins, (view, message, sourceOrigin, isMainFrame, reply) -> {
                if (!isMainFrame || !isYouTube(sourceOrigin.toString())) return;
                String state = message.getData();
                if ("dimensions".equals(state)) { pollMediaDetails(); return; }
                if("ended".equals(state)){tools.ended();return;}
                mediaRevision++;
                mediaStatus = state;
                if ("playing".equals(state)) { updatePlaybackState(true, true); pollMediaDetails(); }
                else if ("paused".equals(state)) { updatePlaybackState(false, true); pollMediaDetails(); }
                else if ("empty".equals(state)) updatePlaybackState(false, false);
                else if ("recovery-failed".equals(state)) { backgroundArmed = false; stopPlaybackService(); }
                else if ("user-paused".equals(state)) { backgroundArmed = false; updatePlaybackState(false, true); }
            });
        }
        useEarlyScript = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
        if (useEarlyScript) WebViewCompat.addDocumentStartJavaScript(web,
            "window.__ylBackground=" + prefs.getBoolean("background", true) + ";" + playbackScript + "\n" + adScript, origins);
        web.setOnTouchListener((v,event)->handleMiniGesture(event));
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if(!isGoogleLogin(url)&&!isYouTube(url))return;
                if(isGoogleLogin(url)){
                    if(loginReturn==null)loginReturn=HOME;
                    pill.setText("↩");
                }else{
                    pill.setText("P");
                    loginReturn=null;
                }
                startLoading(url);
                pageGeneration++; detailsPending = false;
                backgroundArmed = false;
                leaving = false;
                videoRect = null; videoWidth = 16; videoHeight = 9; durationMs = -1; positionMs = 0; videoTitle = "Premium"; videoArtist = "Premium"; artworkKey = ""; artwork = null;
                updatePlaybackState(false, false);
                if (isShortsUrl(url) && prefs.getBoolean("shorts", true)) {
                    String watch = ExternalLinks.normalize(url);
                    view.stopLoading();
                    view.loadUrl(entryUrl(isWatchUrl(watch) ? watch : HOME));
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!request.isForMainFrame()) return !isYouTube(url) && !isGoogleLogin(url);
                if(isGoogleLogin(url)&&isYouTube(view.getUrl()))loginReturn=view.getUrl();
                String watch = ExternalLinks.normalize(url);
                if (isWatchUrl(watch) && (!isYouTube(url) || (isShortsUrl(url) && prefs.getBoolean("shorts", true))
                        || "youtu.be".equals(request.getUrl().getHost()))) {
                    view.loadUrl(entryUrl(watch));
                    return true;
                }
                if (isShortsUrl(url) && prefs.getBoolean("shorts", true)) {
                    view.loadUrl(HOME);
                    return true;
                }
                return !isYouTube(url) && !isGoogleLogin(url);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String host = request.getUrl().getHost();
                if (host != null) {
                    String path = request.getUrl().getPath();
                    if (isYouTube(request.getUrl().toString()) && path != null && (path.startsWith("/pagead/") || path.startsWith("/api/stats/ads") || path.startsWith("/get_midroll_info") || path.startsWith("/ptracking"))) return emptyResponse();
                    String h = host.toLowerCase(java.util.Locale.ROOT);
                    for (String blocked : adHosts) {
                        if (h.equals(blocked) || h.endsWith("." + blocked)) {
                            return emptyResponse();
                        }
                    }
                }
                return null;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame()) pageFailed(r.getUrl().toString());
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, android.webkit.WebResourceResponse response) {
                if (r.isForMainFrame()) pageFailed(r.getUrl().toString());
            }
            @Override public void onPageCommitVisible(WebView view, String url) {
                if (!failed && isYouTube(url)) injectSettings();
            }
            @Override public void onPageFinished(WebView view, String url) {
                pageReady(url);
                if(isGoogleLogin(url)){
                    checkLoginResult(url);
                    view.postDelayed(()->{if(web==view&&!isDestroyed()&&url.equals(view.getUrl()))checkLoginResult(url);},1250);
                    return;
                }
                if(!failed)retries=0;
                if (failed || !isYouTube(url)) return;
                if (url.contains("/watch") && !url.contains("/shorts/")) {
                    String previous = prefs.getString("lastUrl", "");
                    if (!previous.equals(url) && !sameVideo(previous,url))
                        prefs.edit().putString("lastUrl", url).putFloat("position", 0).apply();
                }
                injectSettings();
                if (restoring) {
                    restoring = false;
                    float seconds = prefs.getFloat("position", 0);
                    view.evaluateJavascript("(function(){var n=0;var t=setInterval(function(){var v=document.querySelector('video');if(v){v.currentTime=" + seconds + ";clearInterval(t)}if(++n>20)clearInterval(t)},500)})()", null);
                }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (fullscreen != null) { callback.onCustomViewHidden(); return; }
                if (miniActive) exitMiniPlayer(false);
                fullscreen = view;
                fullscreenCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                web.evaluateJavascript("window.__ylFullscreen=true",null);
                pill.bringToFront();
                previousOrientation = getRequestedOrientation();
                // Wait for real metadata instead of using the default PiP aspect ratio.
                pollMediaDetails();
                getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                updatePipParams();
            }
            @Override public void onHideCustomView() { closeFullscreen(); }
        });
        String incoming = ExternalLinks.fromIntent(getIntent());
        boolean freshLink = incoming != null && (savedInstanceState == null ||
            !incoming.equals(savedInstanceState.getString("launchUrl")));
        if (!freshLink && savedInstanceState != null && web.restoreState(savedInstanceState) != null) {
            // Keep the existing page on recreation; do not replay the launch intent.
        } else {
            web.loadUrl(entryUrl(incoming));
            if(incoming == null && ExternalLinks.isExternal(getIntent())) showInvalidLink();
        }
        if ("com.youtubelite.premium.DOWNLOADS".equals(getIntent().getAction())) {
            new Downloads.Picker(this,ar,new org.json.JSONObject()).history();
        } else if (LinkSetup.ACTION.equals(getIntent().getAction())) {
            links.show(false);
        } else if (android.content.Intent.ACTION_MAIN.equals(getIntent().getAction()) &&
                   !prefs.getBoolean("linkSetup14",false)) {
            prefs.edit().putBoolean("linkSetup14",true).apply();
            links.show(true);
        } else if (!prefs.getBoolean("tipShown", false) && !ExternalLinks.isExternal(getIntent())) {
            Toast.makeText(this, t("Tap P for controls · Drag it to move","اضغط P للأدوات أو اسحبها لتحريكها"), Toast.LENGTH_LONG).show();
            prefs.edit().putBoolean("tipShown", true).apply();
        }
        handler.postDelayed(syncPosition, 1000);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private PlayerTools tools;
    private boolean ar, advanced;
    private Button pill;
    private int retries;
    private String loginReturn;
    private String t(String en,String arabic){ return ar?arabic:en; }
    private static final String[] FILTERS={"shorts","home","recommendations","comments","autoplay","categories","liveChat","endScreens","shopping","notifications","thumbnails","views","likes","description","posts","subscriptions"};
    private static final String[] EN={"Shorts","Home recommendations","Related videos","Comments","Autoplay","Topic chips","Live chat","End screens","Shopping","Notification bell","Thumbnails","Views","Likes","Description","Community posts","Subscriptions tab"};
    private static final String[] AR={"المقاطع القصيرة","ترشيحات الرئيسية","الفيديوهات المقترحة","التعليقات","التشغيل التلقائي","شريط التصنيفات","الدردشة المباشرة","شاشة النهاية","التسوّق","جرس الإشعارات","الصور المصغرة","عدد المشاهدات","الإعجابات","الوصف","منشورات المنتدى","تبويب الاشتراكات"};
    private String options(){
        org.json.JSONObject o=new org.json.JSONObject();
        try {
            for(int i=0;i<FILTERS.length;i++)o.put(FILTERS[i],prefs.getBoolean(FILTERS[i],i<5));
            for(String key:new String[]{"keywords","channels"}){
                org.json.JSONArray a=new org.json.JSONArray();
                if(prefs.getBoolean("filterWords",true))for(String word:prefs.getString(key,"").split("[,،\n]"))if(!word.trim().isEmpty())a.put(word.trim());
                o.put(key,a);
            }
            o.put("holdSpeed",prefs.getFloat("holdSpeed",2f)); o.put("seekSeconds",prefs.getInt("seekSeconds",10));
        }catch(org.json.JSONException ignored){}
        return o.toString();
    }
    private void initPill(){
        pill=button("P",()->{
            if(isGoogleLogin(web.getUrl())){returnToVideo();return;}
            if(!isYouTube(web.getUrl())){showLiteSettings();return;}
            web.evaluateJavascript("/^ar/i.test(document.documentElement.lang)||document.documentElement.dir==='rtl'",r->{
                if(isDestroyed()||isFinishing())return;
                if(prefs.getInt("language",0)==0)setArabic("true".equals(r));
                showLiteSettings();
            });
        });
        pill.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        pill.setTextSize(19);pill.setElevation(dp(4));pill.setPadding(0,0,0,0);
        pill.setBackground(rounded(0xe5222226,20));pill.setTextColor(0xffff5367);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(40),dp(44),Gravity.TOP|Gravity.RIGHT);
        lp.rightMargin=dp(5);root.addView(pill,lp);
        final float[] start=new float[2];final boolean[] drag={false};
        pill.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()){
              case MotionEvent.ACTION_DOWN:start[0]=e.getRawY();start[1]=v.getY();drag[0]=false;return true;
              case MotionEvent.ACTION_MOVE:
                float dy=e.getRawY()-start[0];
                if(Math.abs(dy)>dp(7))drag[0]=true;
                if(drag[0])v.setY(Math.max(0,Math.min(root.getHeight()-v.getHeight(),start[1]+dy)));return true;
              case MotionEvent.ACTION_UP:
                if(!drag[0])v.performClick();else prefs.edit().putFloat("pillY",v.getY()/Math.max(1,root.getHeight()-v.getHeight())).apply();
                return true;
              default:return true;
            }
        });
        root.addOnLayoutChangeListener((v,l,top,r,b,ol,ot,orr,ob)->{
            if(b-top!=ob-ot||r-l!=orr-ol)pill.setY(Math.max(0,b-top-dp(44))*prefs.getFloat("pillY",.62f));
        });
        setArabic(ar);
    }
    private void setArabic(boolean value){
        ar=value;
        prefs.edit().putBoolean("arabic",value).apply();
        HOME="https://m.youtube.com/?hl="+(ar?"ar":"en");
        if(pill!=null)pill.setContentDescription(t("Premium menu · drag to move","قائمة Premium · اسحب للتحريك"));
        if(loadStatus!=null)loadStatus.setText(t("Couldn’t load page · Tap to retry","تعذّر التحميل · اضغط للمحاولة"));
    }
    private void returnToVideo(){
        String target=isYouTube(loginReturn)?loginReturn:HOME;
        loginReturn=null; CookieManager.getInstance().flush();
        web.loadUrl(target);
    }
    private void checkLoginResult(String url){
        if(!isGoogleLogin(url)||loginReturn==null)return;
        // Only recognize the generic failure page. Never read credentials or account details.
        web.evaluateJavascript("(function(){var h=document.querySelector('h1,[role=heading]');return !!h&&/something went wrong|حدث خطأ ما/i.test(h.textContent)})()",r->{
            if("true".equals(r)&&web!=null&&url.equals(web.getUrl())&&loginReturn!=null){
                Toast.makeText(this,t("Google returned an error. Check your profile on YouTube.","أعاد Google خطأ. راجع ملفك على يوتيوب."),Toast.LENGTH_LONG).show();
                returnToVideo();
            }
        });
    }
    private void sheet(String title,String[] labels,java.util.function.IntConsumer action){
        android.app.Dialog d=new android.app.Dialog(this,android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout list=new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutDirection(ar?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        list.setPadding(dp(12),dp(12),dp(12),dp(18));
        android.widget.TextView h=new android.widget.TextView(this);
        h.setText(title);h.setTextSize(21);h.setTextColor(Color.WHITE);h.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        h.setPadding(dp(14),dp(8),dp(14),dp(12));list.addView(h);
        for(int i=0;i<labels.length;i++){
            final int index=i;
            Button b=button(labels[i],()->{d.dismiss();action.accept(index);});
            b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setPadding(dp(15),0,dp(15),0);b.setTextSize(16);
            b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),rounded(0xff27272b,13),null));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(52));p.bottomMargin=dp(4);list.addView(b,p);
        }
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(list);scroll.setBackground(rounded(0xff17171a,22));
        d.setContentView(scroll);d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);d.getWindow().setGravity(Gravity.BOTTOM);
        d.show();d.getWindow().setLayout(Math.min(dp(510),getResources().getDisplayMetrics().widthPixels),
            Math.min(dp(102+56*labels.length),(int)(getResources().getDisplayMetrics().heightPixels*.86)));
    }
    private void showLiteSettings(){
        int uses=prefs.getInt("uses",0)+1;prefs.edit().putInt("uses",uses).apply();
        boolean expand=advanced||uses>=6;
        java.util.List<String> rows=new java.util.ArrayList<>(Arrays.asList(
            t("↓   Save video","↓   تنزيل الفيديو"),t("Downloads","التنزيلات"),
            t("Speed   ·   ","السرعة   ·   ")+formatSpeed(speed)+"×",t("Focus","التركيز")));
        if(expand||uses>=3)rows.add(t("Player tools","أدوات المشغّل"));
        if(expand)rows.add(t("Minimize video","تصغير الفيديو"));
        rows.add(t("More options","المزيد"));
        sheet("Premium",rows.toArray(new String[0]),i->{
            if(i==rows.size()-1){more();return;}
            switch(i){
             case 0:Downloads.start(this,web,ar);break;
             case 1:Downloads.show(this,web,ar,advanced);break;
             case 2:tools.speed(ar,speed,this::setSpeed);break;
             case 3:showFocusPicker();break;
             case 4:tools.show(ar);break;
             case 5:if(fullscreen!=null)closeFullscreen();enterMiniPlayer();break;
            }
        });
    }
    private String state(boolean on){return on?t("On","مفعّل"):t("Off","متوقف");}
    private void more(){
        String[] rows={t("Reload","تحديث"),t("Player tools","أدوات المشغّل"),t("Resume last video","متابعة آخر فيديو"),t("Home","الرئيسية"),
         t("Minimize video","تصغير الفيديو"),t("Picture in picture","صورة داخل صورة"),
         t("Auto PiP · ","تصغير تلقائي · ")+state(prefs.getBoolean("pip",true)),t("Background audio · ","صوت الخلفية · ")+state(prefs.getBoolean("background",true)),
         t("Android PiP settings","إعدادات التصغير في أندرويد"),t("Open links","فتح الروابط"),"Language · اللغة",
         t("Advanced controls · ","أدوات متقدمة · ")+state(advanced),t("Hold speed","سرعة الضغط المطوّل"),t("Double tap seek","تقديم بالنقر المزدوج")};
        sheet(t("More options","المزيد"),rows,i->{
            switch(i){
                case 0: web.reload();break;
                case 1:tools.show(ar);break;
                case 2:String u=prefs.getString("lastUrl","");if(isWatchUrl(u)){restoring=true;web.loadUrl(u);}else Toast.makeText(this,t("No saved video","لا يوجد فيديو محفوظ"),0).show();break;
                case 3:web.loadUrl(HOME);break;
                case 4:if(fullscreen!=null)closeFullscreen();enterMiniPlayer();break;
                case 5:enterPipIfPossible();break;
                case 6:prefs.edit().putBoolean("pip",!prefs.getBoolean("pip",true)).apply();updatePipParams();break;
                case 7:prefs.edit().putBoolean("background",!prefs.getBoolean("background",true)).apply();if(!prefs.getBoolean("background",true)){backgroundArmed=false;stopPlaybackService();}injectSettings();updatePlaybackState(playing,hasVideo);break;
                case 8:openPipSettings();break;
                case 9:openDefaultLinkSettings();break;
                case 10:sheet("Language · اللغة",new String[]{"YouTube","English","العربية"},k->{
                    prefs.edit().putInt("language",k).apply();
                    if(k==0){web.reload();return;}
                    setArabic(k==2);
                    String target=ExternalLinks.normalize(web.getUrl());
                    web.loadUrl(isWatchUrl(target)?entryUrl(target):HOME);
                });break;
                case 11:advanced=!advanced;prefs.edit().putBoolean("advanced",advanced).putInt("uses",0).apply();showLiteSettings();break;
                case 12:sheet(rows[i],new String[]{"1.5×","2×","2.5×","3×","4×"},k->{prefs.edit().putFloat("holdSpeed",new float[]{1.5f,2f,2.5f,3f,4f}[k]).apply();injectSettings();});break;
                case 13:sheet(rows[i],new String[]{"5s","10s","15s","30s"},k->{prefs.edit().putInt("seekSeconds",new int[]{5,10,15,30}[k]).apply();injectSettings();});break;
            }
        });
    }
    private void showFocusPicker(){
        sheet(t("Focus","التركيز"),new String[]{t("Normal","عادي"),t("Study","مذاكرة"),t("Workout","تمرين"),t("Listening","استماع"),t("Search only","البحث فقط"),t("Deep focus","تركيز عميق"),t("Customize","تخصيص")},i->{
            if(i==6){customFocus();return;}
            int[][] presets={{},{0,1,2,3,4,5,6,7,8,9,14},{0,2,3,6,7,8},{0,2,3,5,6,7,8,14},{0,1,2,3,4,5,6,7,8,9,14,15},{0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15}};
            SharedPreferences.Editor e=prefs.edit();
            for(String k:FILTERS)e.putBoolean(k,false);
            for(int index:presets[i])e.putBoolean(FILTERS[index],true);
            e.putBoolean("filterWords",i!=0).apply();injectSettings();
            Toast.makeText(this,t("Focus updated","تم تحديث التركيز"),0).show();
        });
    }
    private void customFocus(){
        boolean[] flags=new boolean[FILTERS.length];
        for(int j=0;j<flags.length;j++)flags[j]=prefs.getBoolean(FILTERS[j],j<5);
        new AlertDialog.Builder(this).setTitle(t("Hide or disable","إخفاء أو تعطيل")).setMultiChoiceItems(ar?AR:EN,flags,(d,i,v)->flags[i]=v)
            .setPositiveButton(t("Apply","تطبيق"),(d,w)->saveFlags(flags))
            .setNeutralButton(t("Block list","قائمة الحظر"),(d,w)->{saveFlags(flags);blockList();})
            .setNegativeButton(t("Cancel","إلغاء"),null).show();
    }
    private void saveFlags(boolean[] flags){
        SharedPreferences.Editor e=prefs.edit();
        for(int j=0;j<flags.length;j++)e.putBoolean(FILTERS[j],flags[j]);
        e.putBoolean("filterWords",true).apply();injectSettings();
    }
    private void blockList(){
        LinearLayout list=new LinearLayout(this);list.setOrientation(1);list.setPadding(dp(18),0,dp(18),0);
        android.widget.EditText words=new android.widget.EditText(this),channels=new android.widget.EditText(this);
        words.setHint(t("Keywords, separated by commas","كلمات مفصولة بفواصل"));channels.setHint(t("Channel names","أسماء القنوات"));
        words.setText(prefs.getString("keywords",""));channels.setText(prefs.getString("channels",""));list.addView(words);list.addView(channels);
        new AlertDialog.Builder(this).setTitle(t("Block list","قائمة الحظر")).setView(list).setPositiveButton(t("Save","حفظ"),(d,w)->{
            prefs.edit().putString("keywords",words.getText().toString()).putString("channels",channels.getText().toString()).apply();injectSettings();
        }).setNegativeButton(t("Cancel","إلغاء"),null).show();
    }
    private boolean isShortsUrl(String url) {
        try { return url != null && android.net.Uri.parse(url).getPath().startsWith("/shorts"); }
        catch (Exception e) { return false; }
    }

    private WebResourceResponse emptyResponse() {
        return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }

    private String readAsset(String name) {
        try (InputStream input = getAssets().open(name);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int n;
            while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    private boolean keepRendererActive() {
        return prefs != null && ((prefs.getBoolean("background", true) && backgroundArmed) || ((miniActive || inPip || pipTransition) && playing));
    }

    private final class PlaybackWebView extends WebView {
        PlaybackWebView(android.content.Context context) { super(context); }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(keepRendererActive() ? View.VISIBLE : visibility);
        }
        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, keepRendererActive() ? View.VISIBLE : visibility);
        }
    }

    private void pollPlaying() { pollMediaDetails(); }

    private boolean recentlyPlaying() {
        return playing || (hasVideo && lastPlayingAt > 0 &&
            android.os.SystemClock.elapsedRealtime() - lastPlayingAt < 2500);
    }

    private void updatePlaybackState(boolean nowPlaying, boolean videoPresent) {
        if (isFinishing() || isDestroyed()) return;
        boolean changed = playing != nowPlaying || hasVideo != videoPresent;
        playing = nowPlaying;
        hasVideo = videoPresent;
        if (nowPlaying) lastPlayingAt = android.os.SystemClock.elapsedRealtime();
        if (nowPlaying && prefs.getBoolean("background", true)) backgroundArmed = true;
        if (!videoPresent || (!nowPlaying && activityVisible && !leaving && !inPip && !miniActive)) { backgroundArmed = false; if (!nowPlaying) lastPlayingAt = 0; }
        if (changed&&!pipTransition) updatePipParams();
        if (changed && miniPlay != null) { miniPlay.setImageResource(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play); miniPlay.setContentDescription(playing ? "Pause" : "Play"); }
        updateMediaSession();
        if (keepRendererActive()) {
            if (!serviceRunning && activityVisible) {
                try {
                    startForegroundService(PlaybackService.intent(this, mediaSession.getSessionToken(), videoTitle, playing, keepRendererActive()));
                    serviceRunning = true;
                } catch (RuntimeException e) { mediaStatus = "Service error: " + e.getClass().getSimpleName(); }
            }
        } else if (serviceRunning && (!videoPresent || !prefs.getBoolean("background", true))) stopPlaybackService();
        if (serviceRunning) PlaybackService.refresh(this, mediaSession.getSessionToken(), videoTitle, videoArtist, artwork, playing, keepRendererActive());
    }

    private void stopPlaybackService() {
        stopService(new android.content.Intent(this, PlaybackService.class));
        serviceRunning = false;
    }

    static Rational safeAspectRatio(int w, int h) {
        if (w <= 0 || h <= 0) return new Rational(16,9);
        double r = (double) w / h;
        if (r > 2.39) return new Rational(239,100);
        if (r < 1.0 / 2.39) return new Rational(100,239);
        return new Rational(w,h);
    }

    private void initMediaSession() {
        mediaSession = new android.media.session.MediaSession(this, "YouTubeLite");
        mediaSession.setFlags(android.media.session.MediaSession.FLAG_HANDLES_MEDIA_BUTTONS |
            android.media.session.MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        android.content.Intent launch = new android.content.Intent(this, MainActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        mediaSession.setSessionActivity(android.app.PendingIntent.getActivity(this, 10, launch,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE));
        mediaSession.setCallback(new android.media.session.MediaSession.Callback() {
            @Override public void onPlay() { mediaCommand("play", 0); }
            @Override public void onPause() { mediaCommand("pause", 0); }
            @Override public void onStop() { mediaCommand("pause", 0); }
            @Override public void onSeekTo(long pos) { mediaCommand("seek", pos / 1000.0); }
            @Override public void onFastForward() { mediaCommand("relative", 10); }
            @Override public void onRewind() { mediaCommand("relative", -10); }
        }, handler);
    }

    private void mediaCommand(String command, double value) {
        if (web == null || !hasVideo || !isYouTube(web.getUrl())) return;
        mediaRevision++;
        if ("pause".equals(command)) {
            backgroundArmed = false; lastPlayingAt = 0;
        }
        web.evaluateJavascript("if(window.__ylMediaCommand)window.__ylMediaCommand(" +
            org.json.JSONObject.quote(command) + "," + value + ")", null);
    }

    static int fullscreenOrientation(int w, int h, int original) {
        if (w <= 0 || h <= 0 || w == h) return original;
        return h > w ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                     : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
    }

    private void pollMediaDetails() {
        if (web == null || detailsPending || !isYouTube(web.getUrl())) return;
        detailsPending = true;
        final int generation = pageGeneration;
        final long revision = mediaRevision;
        web.evaluateJavascript("(function(){var v=window.__ylVideo?window.__ylVideo():document.querySelector('video');if(!v)return null;var r=v.getBoundingClientRect();return {active:!v.paused&&!v.ended,w:v.videoWidth,h:v.videoHeight,x:r.left,y:r.top,rw:r.width,rh:r.height,vw:window.innerWidth,vh:window.innerHeight,d:Number.isFinite(v.duration)?v.duration:-1,p:v.currentTime,rate:v.playbackRate,title:(document.title||'Premium').replace(/ - YouTube$/,''),id:new URL(location.href).searchParams.get('v')||'',artist:(navigator.mediaSession&&navigator.mediaSession.metadata&&navigator.mediaSession.metadata.artist)||((window.ytInitialPlayerResponse||{}).videoDetails||{}).author||''}})()", result -> {
            if (generation != pageGeneration || isDestroyed()) return;
            detailsPending = false;
            if ("null".equals(result) || result == null) { if(revision==mediaRevision) updatePlaybackState(false, false); return; }
            try {
                org.json.JSONObject data = new org.json.JSONObject(result);
                int w=data.optInt("w"),h=data.optInt("h");
                boolean ratioChanged=w>0&&h>0&&(w!=videoWidth||h!=videoHeight);
                if(w>0&&h>0){
                    videoWidth=w;videoHeight=h;
                    if (!inPip && !pipTransition && !isInPictureInPictureMode()) {
                        if (fullscreen != null) {
                            int target = fullscreenOrientation(w,h,previousOrientation);
                            if (target != getRequestedOrientation()) setRequestedOrientation(target);
                        } else if (miniActive && ratioChanged) applyMiniLayout();
                    }
                }
                durationMs=data.optDouble("d",-1)<0?-1:(long)(data.optDouble("d")*1000);
                positionMs=(long)(Math.max(0,data.optDouble("p",0))*1000);
                actualRate=(float)data.optDouble("rate",1);
                videoTitle=data.optString("title","Premium");
                videoArtist=data.optString("artist",""); if(videoArtist.isEmpty())videoArtist="Premium";
                tools.tick(data.optString("id",""),videoArtist,data.optBoolean("active"),actualRate);
                requestArtwork(data.optString("id",""));
                Rect oldRect = videoRect == null ? null : new Rect(videoRect);
                if(!inPip&&fullscreen==null&&web.getWidth()>0&&data.optDouble("vw",0)>0){
                    double scale=(double)web.getWidth()/data.optDouble("vw")*web.getScaleX();
                    double scaleY=(double)web.getHeight()/Math.max(1,data.optDouble("vh",web.getHeight()))*web.getScaleY();
                    int[] loc=new int[2];web.getLocationOnScreen(loc);
                    Rect r=new Rect(loc[0]+(int)(data.optDouble("x")*scale),loc[1]+(int)(data.optDouble("y")*scaleY),
                        loc[0]+(int)((data.optDouble("x")+data.optDouble("rw"))*scale),
                        loc[1]+(int)((data.optDouble("y")+data.optDouble("rh"))*scaleY));
                    Rect visible=new Rect();
                    if(web.getGlobalVisibleRect(visible)&&r.intersect(visible)&&!r.isEmpty()) videoRect=r; else videoRect=null;
                }
                if(revision==mediaRevision) updatePlaybackState(data.optBoolean("active"),true);
                else updateMediaSession();
                if(ratioChanged||(!inPip&&!java.util.Objects.equals(oldRect,videoRect)))updatePipParams();
                savePosition(false);
            } catch(Exception ignored){}
        });
    }

    private void updateMediaSession() {
        if(mediaSession==null)return;
        if(mediaSession.isActive()!=hasVideo)mediaSession.setActive(hasVideo);
        if(!hasVideo){if(lastPublishedState!=-1)mediaSession.setMetadata(null);publishedTitle="";publishedDuration=Long.MIN_VALUE;publishedArtwork=null;lastPublishedState=-1;return;}
        if (!videoTitle.equals(publishedTitle) || !videoArtist.equals(publishedArtist) || durationMs != publishedDuration || artwork != publishedArtwork) {
            android.media.MediaMetadata.Builder meta=new android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE,videoTitle)
                .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST,videoArtist);
            if(durationMs>=0)meta.putLong(android.media.MediaMetadata.METADATA_KEY_DURATION,durationMs);
            if(artwork!=null)meta.putBitmap(android.media.MediaMetadata.METADATA_KEY_ART,artwork)
                .putBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART,artwork);
            mediaSession.setMetadata(meta.build());
            publishedTitle=videoTitle;publishedArtist=videoArtist;publishedDuration=durationMs;publishedArtwork=artwork;
        }
        long actions=android.media.session.PlaybackState.ACTION_PLAY|android.media.session.PlaybackState.ACTION_PAUSE|
            android.media.session.PlaybackState.ACTION_PLAY_PAUSE|android.media.session.PlaybackState.ACTION_STOP|
            android.media.session.PlaybackState.ACTION_SEEK_TO|android.media.session.PlaybackState.ACTION_FAST_FORWARD|
            android.media.session.PlaybackState.ACTION_REWIND;
        int state=playing?android.media.session.PlaybackState.STATE_PLAYING:android.media.session.PlaybackState.STATE_PAUSED;
        float rate=playing?actualRate:0f;
        long now=android.os.SystemClock.elapsedRealtime();
        long predicted=lastPublishedPosition+(long)((now-lastPublishedAt)*lastPublishedRate);
        if(state!=lastPublishedState||rate!=lastPublishedRate||Math.abs(positionMs-predicted)>1500||now-lastPublishedAt>=15000){
            mediaSession.setPlaybackState(new android.media.session.PlaybackState.Builder().setActions(actions)
                .setState(state,positionMs,rate,now).build());
            lastPublishedState=state;lastPublishedRate=rate;lastPublishedPosition=positionMs;lastPublishedAt=now;
        }
    }

    static String thumbnailUrl(String id) {
        return id!=null&&id.matches("[A-Za-z0-9_-]{11}") ? "https://i.ytimg.com/vi/"+id+"/hqdefault.jpg" : null;
    }
    private void requestArtwork(String id) {
        String url=thumbnailUrl(id);
        String key=url==null?"":url;
        if(key.equals(artworkKey))return;
        artworkKey=key; artwork=artworkCache.get(key);
        if(artwork!=null||url==null||artworkWorker.isShutdown())return;
        artworkWorker.execute(()->{
            android.graphics.Bitmap image=null;
            java.net.HttpURLConnection conn=null;
            try {
                conn=(java.net.HttpURLConnection)new java.net.URL(url).openConnection();
                conn.setConnectTimeout(5000);conn.setReadTimeout(5000);conn.setInstanceFollowRedirects(false);
                if(conn.getResponseCode()==200){
                    try(InputStream in=conn.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                        byte[] buf=new byte[8192];int n;
                        while((n=in.read(buf))!=-1){if(out.size()+n>1024*1024)throw new java.io.IOException("Oversize thumbnail");out.write(buf,0,n);}
                        byte[] bytes=out.toByteArray();
                        android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                        if(bounds.outWidth>0&&bounds.outHeight>0&&bounds.outWidth<=2048&&bounds.outHeight<=2048){
                            android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();opts.inSampleSize=2;
                            image=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
                        }
                    }
                }
            }catch(Exception ignored){}finally{if(conn!=null)conn.disconnect();}
            final android.graphics.Bitmap result=image;
            handler.post(()->{if(!isDestroyed()&&result!=null)artworkCache.put(key,result);if(!isDestroyed()&&key.equals(artworkKey)){artwork=result;updateMediaSession();if(serviceRunning)PlaybackService.refresh(this,mediaSession.getSessionToken(),videoTitle,videoArtist,artwork,playing,keepRendererActive());}});
        });
    }

    private void savePosition(boolean force) {
        if(web==null||!hasVideo||!isWatchUrl(web.getUrl()))return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(!force&&now-lastSavedAt<10000)return;
        String url=web.getUrl();
        prefs.edit().putString("lastUrl",url).putFloat("position",positionMs/1000f).apply();
        lastSavedAt=now;
    }

    private boolean handleMiniGesture(MotionEvent event) {
        if(inPip||fullscreen!=null||miniActive)return false;
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){
            miniConsumed=false;miniDownX=event.getRawX();miniDownY=event.getRawY();
            miniGesture=isWatchUrl(web.getUrl())&&hasVideo&&videoRect!=null&&videoRect.contains((int)miniDownX,(int)miniDownY)
                &&miniDownY<videoRect.bottom-dp(25);
        }else if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&miniGesture&&!miniConsumed){
            float dx=event.getRawX()-miniDownX,dy=event.getRawY()-miniDownY;
            if(Math.abs(dx)>dp(45)||dy< -dp(25))miniGesture=false;
            else if(dy>dp(70)){
                miniConsumed=true;miniGesture=false;
                MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);web.onTouchEvent(cancel);cancel.recycle();
                handler.post(()->{if(web!=null&&isWatchUrl(web.getUrl()))enterMiniPlayer();});return true;
            }
        }else if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL){
            boolean result=miniConsumed;miniGesture=false;miniConsumed=false;return result;
        }
        return miniConsumed;
    }
    static boolean sameVideo(String first, String second) {
        String a = ExternalLinks.normalize(first), b = ExternalLinks.normalize(second);
        if (a == null || b == null || !a.startsWith("https://m.youtube.com/watch?v=")) return false;
        return a.split("&",2)[0].equals(b.split("&",2)[0]);
    }

    private boolean isWatchUrl(String url) {
        if(!isYouTube(url))return false;
        Uri u=Uri.parse(url);return "/watch".equals(u.getPath())&&u.getQueryParameter("v")!=null;
    }
    @SuppressLint("SetJavaScriptEnabled")
    private void enterMiniPlayer() {
        if(miniActive||inPip||fullscreen!=null||!hasVideo||web==null||isShortsUrl(web.getUrl()))return;
        if(web.getWidth()>dp(280))normalWebWidth=web.getWidth();
        miniActive=true;
        miniX=-1; miniY=-1;
        web.evaluateJavascript("if(window.__ylSetMiniMode)window.__ylSetMiniMode(true)",null);
        browseWeb=new WebView(this);
        browseWeb.setBackgroundColor(Color.BLACK);
        WebSettings settings=browseWeb.getSettings();
        settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        if(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(browseWeb,adScript+"\n"+browseOnlyScript,new HashSet<>(Arrays.asList("https://youtube.com","https://*.youtube.com")));
        browseWeb.setWebViewClient(new WebViewClient(){
            private boolean select(String url){
                String watch = ExternalLinks.normalize(url);
                if (!isWatchUrl(watch)) return false;
                handler.post(() -> {
                    if (miniActive && browseWeb != null && browseWeb.getWebViewClient() == this) {
                        exitMiniPlayer(false);
                        web.loadUrl(entryUrl(watch));
                    }
                });
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                if(!req.isForMainFrame())return false;
                String url=req.getUrl().toString();
                if(select(url))return true;
                return !isYouTube(url)|| (prefs.getBoolean("shorts",true)&&isShortsUrl(url));
            }
            @Override public void doUpdateVisitedHistory(WebView view,String url,boolean reload){
                if(select(url))return;
                if(isYouTube(url)&&!isShortsUrl(url))browseResumeUrl=url;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
                String host=req.getUrl().getHost();
                if(host!=null){host=host.toLowerCase(java.util.Locale.ROOT);for(String blocked:adHosts)if(host.equals(blocked)||host.endsWith("."+blocked))return emptyResponse();}
                return null;
            }
            @Override public void onPageFinished(WebView view,String url){
                if(!isYouTube(url)||select(url))return;
                view.evaluateJavascript("window.__ylOptions="+options()+";"+focusScript+";"+adScript+";"+browseOnlyScript,null);
            }
        });
        browserContainer.addView(browseWeb,0,new FrameLayout.LayoutParams(-1,-1));
        miniControls=new FrameLayout(this);
        miniControls.setBackground(rounded(0x00000000,12));
        miniControls.setClipToOutline(true);
        View touchSurface=new View(this);
        touchSurface.setContentDescription("Move or expand video");
        touchSurface.setOnClickListener(v->exitMiniPlayer(false));
        miniControls.addView(touchSurface,new FrameLayout.LayoutParams(-1,-1));
        touchSurface.setOnTouchListener(new View.OnTouchListener(){
            float x,y,startX,startY; boolean dragged;
            @Override public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=e.getRawX();y=e.getRawY();startX=miniX;startY=miniY;dragged=false;return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx=e.getRawX()-x,dy=e.getRawY()-y;
                        if(Math.abs(dx)>dp(6)||Math.abs(dy)>dp(6))dragged=true;
                        if(dragged)moveMini(startX+dx,startY+dy);return true;
                    case MotionEvent.ACTION_UP:
                        if(!dragged)v.performClick();else snapMini();return true;
                    case MotionEvent.ACTION_CANCEL:return true;
                    default:return true;
                }
            }
        });
        miniPlay=miniButton(playing?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,playing?"Pause":"Play",()->mediaCommand(playing?"pause":"play",0));
        FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.BOTTOM|Gravity.START);pp.leftMargin=dp(6);pp.bottomMargin=dp(6);
        miniControls.addView(miniPlay,pp);
        android.widget.ImageButton close=miniButton(android.R.drawable.ic_menu_close_clear_cancel,"Close video",()->exitMiniPlayer(true));
        FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.TOP|Gravity.END);cp.topMargin=dp(4);cp.rightMargin=dp(4);miniControls.addView(close,cp);
        android.widget.ImageButton expand=miniButton(android.R.drawable.ic_menu_crop,"Expand video",()->exitMiniPlayer(false));
        FrameLayout.LayoutParams ep=new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.TOP|Gravity.START);ep.topMargin=dp(4);ep.leftMargin=dp(4);miniControls.addView(expand,ep);
        browserContainer.addView(miniControls,new FrameLayout.LayoutParams(-1,-1));
        applyMiniLayout();
        browseWeb.loadUrl(isYouTube(browseResumeUrl)&&!isWatchUrl(browseResumeUrl)?browseResumeUrl:HOME);
    }
    private GradientDrawable rounded(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private android.widget.ImageButton miniButton(int icon,String label,Runnable click){
        android.widget.ImageButton b=new android.widget.ImageButton(this);
        b.setImageResource(icon);b.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        b.setBackground(rounded(0x99000000,18));b.setPadding(dp(7),dp(7),dp(7),dp(7));b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        b.setContentDescription(label);b.setOnClickListener(v->click.run());return b;
    }
    private void moveMini(float x,float y){
        int pad=dp(8);
        float maxX=Math.max(pad,browserContainer.getWidth()-miniWidth-pad);
        float maxY=Math.max(pad,browserContainer.getHeight()-miniHeight-pad);
        miniX=Math.max(pad,Math.min(maxX,x));miniY=Math.max(pad,Math.min(maxY,y));
        web.setTranslationX(miniX);web.setTranslationY(miniY);
        miniControls.setTranslationX(miniX);miniControls.setTranslationY(miniY);
    }
    private void snapMini(){
        float maxX=Math.max(dp(8),browserContainer.getWidth()-miniWidth-dp(8));
        float maxY=Math.max(dp(8),browserContainer.getHeight()-miniHeight-dp(8));
        moveMini(miniX+miniWidth/2f<browserContainer.getWidth()/2f?dp(8):maxX,
            miniY+miniHeight/2f<browserContainer.getHeight()/2f?dp(8):maxY);
        pollMediaDetails();
    }
    private void applyMiniLayout(){
        if(!miniActive||web==null)return;
        if(inPip){
            browseWeb.onPause();browseWeb.setVisibility(View.GONE);miniControls.setVisibility(View.GONE);
            web.setClipToOutline(false);applyExternalPipLayout();web.bringToFront();
        }else{
            int parentW=browserContainer.getWidth(),parentH=browserContainer.getHeight();
            miniWidth=Math.min(dp(212),Math.max(dp(120),(int)(parentW*0.55f)));
            float ratio=safeAspectRatio(videoWidth,videoHeight).floatValue();
            int maxHeight=Math.min(dp(230),Math.max(dp(86),parentH-dp(16)));
            miniWidth=Math.min(miniWidth,Math.round(maxHeight*ratio));
            miniHeight=Math.max(dp(86),Math.min(maxHeight,Math.round(miniWidth/ratio)));
            browseWeb.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));browseWeb.setVisibility(View.VISIBLE);browseWeb.onResume();
            fitCompactWeb(miniWidth,miniHeight);
            web.setBackground(rounded(Color.BLACK,Math.max(12,(int)(12/Math.max(.1f,web.getScaleX())))));web.setClipToOutline(true);
            miniControls.setLayoutParams(new FrameLayout.LayoutParams(miniWidth,miniHeight,Gravity.TOP|Gravity.LEFT));
            miniControls.setVisibility(View.VISIBLE);web.bringToFront();miniControls.bringToFront();
            if(miniX<0||miniY<0)moveMini(parentW-miniWidth-dp(8),parentH-miniHeight-dp(64));else moveMini(miniX,miniY);
        }
        web.evaluateJavascript("if(window.__ylPipLayout)window.__ylPipLayout(true)",null);
    }
    // Keep a normal-width viewport even when the native window is tiny.
    private void fitCompactWeb(int width,int height){
        if(web==null||width<=0||height<=0)return;
        int logicalW=Math.max(dp(360),normalWebWidth);
        int logicalH=Math.max(1,Math.round((float)logicalW*height/width));
        android.view.ViewGroup.LayoutParams lp=web.getLayoutParams();
        if(lp.width!=logicalW||lp.height!=logicalH)web.setLayoutParams(new FrameLayout.LayoutParams(logicalW,logicalH,Gravity.TOP|Gravity.LEFT));
        web.setPivotX(0);web.setPivotY(0);
        web.setScaleX((float)width/logicalW);web.setScaleY((float)height/logicalH);
    }
    private void applyExternalPipLayout(){
        if(web==null||fullscreen!=null)return;
        int w=browserContainer.getWidth(),h=browserContainer.getHeight();
        if(w<=0||h<=0)return;
        fitCompactWeb(w,h);web.setTranslationX(0);web.setTranslationY(0);web.setClipToOutline(false);
    }
    private void restoreNormalWeb(){
        if(web==null)return;
        web.setScaleX(1f);web.setScaleY(1f);web.setTranslationX(0);web.setTranslationY(0);web.setClipToOutline(false);web.setBackgroundColor(Color.BLACK);
        web.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));
    }
    @Override public void onConfigurationChanged(Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        if(miniActive&&!inPip)browserContainer.post(()->{if(miniActive&&!inPip)applyMiniLayout();});
    }
    private void destroyBrowse(){
        if(browseWeb!=null){browserContainer.removeView(browseWeb);browseWeb.stopLoading();browseWeb.destroy();browseWeb=null;}
        if(miniControls!=null){browserContainer.removeView(miniControls);miniControls=null;miniPlay=null;}
    }
    private void exitMiniPlayer(boolean close){
        if(!miniActive)return;
        miniActive=false;String target=browseResumeUrl;destroyBrowse();
        restoreNormalWeb();
        web.evaluateJavascript("if(window.__ylPipLayout)window.__ylPipLayout(false);if(window.__ylSetMiniMode)window.__ylSetMiniMode(false)",null);
        if(close){mediaCommand("pause",0);web.loadUrl(isYouTube(target)&&!isWatchUrl(target)?target:HOME);}
        updatePipParams();
    }

    private boolean pipSupported() {
        return getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    private boolean pipAllowed() {
        try {
            android.app.AppOpsManager ops = getSystemService(android.app.AppOpsManager.class);
            int mode = ops.checkOpNoThrow("android:picture_in_picture", android.os.Process.myUid(), getPackageName());
            return mode == android.app.AppOpsManager.MODE_ALLOWED || mode == android.app.AppOpsManager.MODE_DEFAULT;
        } catch (RuntimeException e) { return true; }
    }

    private PictureInPictureParams pipParams(boolean automatic) {
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder().setAspectRatio(safeAspectRatio(videoWidth, videoHeight));
        Rect rect = new Rect();
        View player = fullscreen != null ? fullscreen : web;
        if (fullscreen == null && videoRect != null && !videoRect.isEmpty() && !inPip) builder.setSourceRectHint(new Rect(videoRect));
        else if (player != null && player.getGlobalVisibleRect(rect) && !rect.isEmpty()) builder.setSourceRectHint(rect);
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(automatic).setSeamlessResizeEnabled(false);
        return builder.build();
    }

    private void updatePipParams() {
        if (!pipSupported() || isFinishing() || isDestroyed() || inPip || isInPictureInPictureMode()) return;
        try { setPictureInPictureParams(pipParams(!inPip && recentlyPlaying() && prefs.getBoolean("pip", true) && pipAllowed())); }
        catch (RuntimeException e) { pipStatus = "Params: " + e.getClass().getSimpleName(); }
    }

    private void setNativeBackground(boolean enabled) {
        if (web != null) web.evaluateJavascript(
            "if(window.__ylSetNativeBackground)window.__ylSetNativeBackground(" + enabled + ")", null);
    }

    private void prepareDeparture() {
        leaving = true;
        if (recentlyPlaying() && prefs.getBoolean("background", true)) {
            backgroundArmed = true;
            setNativeBackground(true);
        }
    }

    private boolean enterPipIfPossible() {
        if (!pipSupported()) {
            pipStatus = "Device lacks PiP feature";
            Toast.makeText(this, pipStatus, Toast.LENGTH_LONG).show();
            return false;
        }
        if (!pipAllowed()) {
            pipStatus = "Blocked in Android settings";
            Toast.makeText(this, t("Allow Picture-in-Picture in Android settings","فعّل صورة داخل صورة في إعدادات أندرويد"), Toast.LENGTH_LONG).show();
            return false;
        }
        if (!prefs.getBoolean("pip", true) || (!hasVideo && fullscreen == null &&
            (web == null || !String.valueOf(web.getUrl()).contains("/watch")))) return false;
        if (isInPictureInPictureMode()) return true;
        prepareDeparture();
        if(!miniActive&&web!=null&&web.getWidth()>dp(280))normalWebWidth=web.getWidth();
        setPipTransition(true);
        try {
            boolean entered = enterPictureInPictureMode(pipParams(false));
            pipStatus = entered ? "Entry accepted" : "Android rejected entry";
            if (!entered) { leaving = false; setNativeBackground(false); setPipTransition(false); }
            return entered;
        } catch (RuntimeException e) {
            pipStatus = "Entry: " + e.getClass().getSimpleName();
            leaving = false; setNativeBackground(false); setPipTransition(false);
            return false;
        }
    }

    @Override public boolean onPictureInPictureRequested() {
        return recentlyPlaying() && enterPipIfPossible();
    }

    private void setPipTransition(boolean enabled){
        if(pipTransition==enabled)return;
        pipTransition=enabled;
        if(web!=null)web.evaluateJavascript("if(window.__ylSetPipMode)window.__ylSetPipMode("+enabled+")",null);
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        prepareDeparture();
        if(recentlyPlaying()&&prefs.getBoolean("pip",true)&&pipAllowed())setPipTransition(true);
        if (Build.VERSION.SDK_INT < 31 && recentlyPlaying() && prefs.getBoolean("pip", true)) enterPipIfPossible();
    }

    @Override protected void onPause() {
        savePosition(true);
        if (recentlyPlaying()) prepareDeparture();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        links.onResume();
        if(!downloadRecoveryDone){downloadRecoveryDone=true;DownloadService.recover(this);}
        activityVisible = true;
        leaving = inPip || isInPictureInPictureMode();
        if(!leaving)setPipTransition(false);
        setNativeBackground(leaving);
        if (web != null) { web.onResume(); pollPlaying(); }
        if (browseWeb != null && !inPip) browseWeb.onResume();
        updatePipParams();
    }

    @Override protected void onStop() {
        activityVisible = false;
        if(!inPip&&!isInPictureInPictureMode())setPipTransition(false);
        if (browseWeb != null) browseWeb.onPause();
        if (web != null && !inPip && !keepRendererActive()) web.onPause();
        super.onStop();
    }

    private void openPipSettings() {
        try {
            startActivity(new android.content.Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS",
                Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
        }
    }

    @Override public void onPictureInPictureModeChanged(boolean active, android.content.res.Configuration configuration) {
        super.onPictureInPictureModeChanged(active, configuration);
        inPip = active;
        if(active&&tools!=null)tools.clearOverlay();
        if(pill!=null)pill.setVisibility(active?View.GONE:View.VISIBLE);
        pipStatus = active ? "Entered PiP" : "Exited PiP";
        setPipTransition(active);
        if (active) { leaving = true; setNativeBackground(true); }
        else { leaving = false; setNativeBackground(false); }
        if (miniActive) applyMiniLayout();
        else if (web != null) {
            if(active&&fullscreen==null)applyExternalPipLayout();else if(!active)restoreNormalWeb();
            web.evaluateJavascript("if(window.__ylPipLayout)window.__ylPipLayout(" + (active && fullscreen == null) + ")", null);
        }
        if (!active) { pollMediaDetails(); updatePipParams(); }
    }

    private String formatSpeed(double value) {
        return value == (long) value ? Long.toString((long) value) : Double.toString(value);
    }

    private void setSpeed(double value) {
        speed = value;
        prefs.edit().putLong("speed", Double.doubleToLongBits(value)).apply();
        web.evaluateJavascript("(function(){window.__ylSpeed=" + value + ";var v=window.__ylVideo?window.__ylVideo():document.querySelector('video');if(v)v.playbackRate=" + value + "})()", null);
        injectSettings();
    }

    private void injectSettings() {
        if (web == null || !isYouTube(web.getUrl())) return;
        String settings = "window.__ylBackground=" + prefs.getBoolean("background", true) +
            ";window.__ylSpeed=" + speed + ";window.__ylArabic="+ar+";window.__ylOptions=" + options() + ";";
        String js=settings+"\n"+playbackScript+"\n"+adScript+"\n"+focusScript+
            "\n;if(window.__ylApply)window.__ylApply();/^ar/i.test(document.documentElement.lang)||document.documentElement.dir==='rtl'";
        final int gen=pageGeneration;
        web.evaluateJavascript(js,result->{
            if(gen==pageGeneration&&web!=null&&prefs.getInt("language",0)==0&&("true".equals(result)||"false".equals(result))
              &&ar!="true".equals(result))setArabic("true".equals(result));
        });
        if(browseWeb!=null&&isYouTube(browseWeb.getUrl()))browseWeb.evaluateJavascript(settings+"if(window.__ylApply)window.__ylApply()",null);
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if("com.youtubelite.premium.DOWNLOADS".equals(intent.getAction())){new Downloads.Picker(this,ar,new org.json.JSONObject()).history();return;}
        if(LinkSetup.ACTION.equals(intent.getAction())){ links.show(false); return; }
        if(!ExternalLinks.isExternal(intent))return;
        links.dismiss();tools.clearOverlay();
        String url=ExternalLinks.fromIntent(intent);
        if(url==null){showInvalidLink();return;}
        if(web==null)return;
        if(fullscreen!=null)closeFullscreen();
        if(miniActive)exitMiniPlayer(false);
        url=entryUrl(url);
        if(url.equals(web.getUrl()) && !failed && hasVideo && isWatchUrl(url)
                && Uri.parse(url).getQueryParameter("t")==null && Uri.parse(url).getQueryParameter("start")==null){
            mediaCommand("play",0);
            return;
        }
        savePosition(true);
        restoring=false;
        web.loadUrl(url);
    }

    private void showInvalidLink(){
        Toast.makeText(this,t("No supported YouTube link found","لم يتم العثور على رابط يوتيوب صالح"),Toast.LENGTH_SHORT).show();
    }

    private void openDefaultLinkSettings(){ links.show(false); }

    private boolean isYouTube(String url) {
        if (url == null) return false;
        try {
            android.net.Uri uri = android.net.Uri.parse(url);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme()) && host != null &&
                (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be"));
        } catch (Exception ignored) { return false; }
    }

    private boolean isGoogleLogin(String url) {
        try {
            android.net.Uri uri = android.net.Uri.parse(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && "accounts.google.com".equalsIgnoreCase(uri.getHost());
        } catch (Exception ignored) { return false; }
    }

    private void closeFullscreen() {
        if (fullscreen == null) return;
        root.removeView(fullscreen);
        fullscreen = null;
        if(web!=null)web.evaluateJavascript("window.__ylFullscreen=false",null);
        setRequestedOrientation(previousOrientation);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        if (fullscreenCallback != null) fullscreenCallback.onCustomViewHidden();
        fullscreenCallback = null;
        if (inPip && web != null) {
            applyExternalPipLayout();
            web.evaluateJavascript("if(window.__ylPipLayout)window.__ylPipLayout(true)",null);
        }
        updatePipParams();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if(tools!=null&&fullscreen!=null&&!inPip&&tools.gesture(e))return true;
        return super.dispatchTouchEvent(e);
    }
    @Override public void onBackPressed() {
        if(tools!=null&&tools.back())return;
        if(web!=null&&isGoogleLogin(web.getUrl())){returnToVideo();return;}
        if (fullscreen != null) closeFullscreen();
        else if (miniActive) { if (browseWeb != null && browseWeb.canGoBack()) browseWeb.goBack(); else exitMiniPlayer(false); }
        else if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("launchUrl", ExternalLinks.fromIntent(getIntent()));
        if (web != null) web.saveState(out);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        savePosition(true);
        backgroundArmed = false;
        if(tools!=null)tools.destroy();
        PlaybackSave.cancel(this);
        artworkWorker.shutdownNow();
        artworkCache.evictAll();
        destroyBrowse();
        if (mediaSession != null) { mediaSession.setActive(false); mediaSession.release(); }
        handler.removeCallbacks(syncPosition);
        stopPlaybackService();
        if (web != null) {
            browserContainer.removeView(web);
            web.destroy();
            web = null;
        }
        links.dismiss();
        super.onDestroy();
    }
}
