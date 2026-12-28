package com.youtubelite.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.verify.domain.DomainVerificationManager;
import android.content.pm.verify.domain.DomainVerificationUserState;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class LinkSetup {
    static final String ACTION = "com.youtubelite.premium.LINK_SETTINGS";
    private static final String[] HOSTS = {"youtu.be", "www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com"};
    private static final String YOUTUBE = "com.google.android.youtube";
    private final Activity owner;
    private AlertDialog dialog;
    private boolean returning;

    LinkSetup(Activity owner) { this.owner = owner; }

    // Check the user's selection. A manifest entry alone does not grant ownership.
    static List<String> missing(Map<String,Integer> states, boolean enabled) {
        List<String> result = new ArrayList<>();
        for (String host : HOSTS) {
            Integer state = states.get(host);
            if (!enabled || state == null ||
                (state != DomainVerificationUserState.DOMAIN_STATE_SELECTED &&
                 state != DomainVerificationUserState.DOMAIN_STATE_VERIFIED)) result.add(host);
        }
        return result;
    }

    private List<String> pending() {
        if (Build.VERSION.SDK_INT < 31) return null;
        try {
            DomainVerificationManager manager = owner.getSystemService(DomainVerificationManager.class);
            DomainVerificationUserState state = manager.getDomainVerificationUserState(owner.getPackageName());
            if (state != null) return missing(state.getHostToStateMap(),state.isLinkHandlingAllowed());
        } catch (Exception ignored) { /* Some devices only expose the settings screen. */ }
        return null;
    }

    void dismiss() {
        returning = false;
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    void onResume() {
        if (returning) {
            returning = false;
            if (Build.VERSION.SDK_INT >= 31) show(false);
        }
    }

    private boolean arabic(){
        return owner.getSharedPreferences("settings",0).getBoolean("arabic","ar".equals(java.util.Locale.getDefault().getLanguage()));
    }

    void show(boolean firstLaunch) {
        if (owner.isFinishing() || owner.isDestroyed() || owner.isInPictureInPictureMode()) return;
        List<String> todo = pending();
        boolean ready = todo != null && todo.isEmpty();
        if (ready && firstLaunch) return;
        dismiss();
        String message;
        if (ready) {
            message = "Android has enabled all five main YouTube domains for Premium. Apps with a built-in browser may still open links inside that browser.";
        } else if (Build.VERSION.SDK_INT >= 31) {
            message = "Turn on Open supported links. Tap Add link and select the YouTube addresses.\n\n"
                + (todo == null ? "Select" : "Still needed") + "\n"
                + String.join("\n",todo == null ? java.util.Arrays.asList(HOSTS) : todo)
                + "\n\nIf another app owns the links, disable Open supported links there first. Tap YouTube below for the original app.";
        } else {
            message = "In Open by default, allow supported links. If Android asks which app to use, choose Premium and Always. Clear any existing defaults in YouTube first.";
        }
        boolean ar=arabic();
        if (ar) {
            if(ready) message="تم تفعيل روابط يوتيوب الخمسة في Premium. قد تفتح بعض التطبيقات الروابط في متصفحها الداخلي.";
            else if(Build.VERSION.SDK_INT>=31) message="فعّل فتح الروابط المتوافقة، ثم اضغط إضافة رابط واختر العناوين التالية.\\n\\n"
                +String.join("\\n",todo==null?java.util.Arrays.asList(HOSTS):todo)
                +"\\n\\nلو الروابط مرتبطة بتطبيق تاني، عطّل فتح الروابط فيه أولاً. اضغط YouTube لفتح إعدادات التطبيق الأصلي.";
            else message="من الفتح بشكل افتراضي، فعّل فتح الروابط المتوافقة. امسح الإعدادات الافتراضية ليوتيوب ثم اختر Premium ودائمًا.";
        }
        AlertDialog.Builder b = new AlertDialog.Builder(owner)
            .setTitle(ar?(ready?"تم تفعيل الروابط":"فتح روابط يوتيوب في Premium"):ready ? "YouTube links enabled" : "Open YouTube links in Premium")
            .setMessage(message)
            .setNegativeButton(ar?(ready?"تم":"لاحقًا"):ready ? "Done" : "Later",null)
            .setPositiveButton(ar?"إعداد":"Set up",(d,w)->open(owner.getPackageName()));
        if (!ready) b.setNeutralButton("YouTube",(d,w)->open(YOUTUBE));
        dialog = b.show();
    }

    private void open(String pkg) {
        Uri data = Uri.parse("package:"+pkg);
        String[] actions = Build.VERSION.SDK_INT >= 31
            ? new String[]{Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,Settings.ACTION_APPLICATION_DETAILS_SETTINGS}
            : new String[]{Settings.ACTION_APPLICATION_DETAILS_SETTINGS};
        for (String action : actions) {
            try {
                owner.startActivity(new Intent(action,data));
                returning = true;
                return;
            } catch (RuntimeException ignored) {}
        }
        Toast.makeText(owner,arabic()?"افتح الإعدادات ← التطبيقات ← الفتح بشكل افتراضي":"Open Settings → Apps → Open by default",Toast.LENGTH_LONG).show();
    }
}
