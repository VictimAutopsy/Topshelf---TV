package com.topshelf.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After the TV starts (or TopShelf is updated), switch the Home button watcher back on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        HomeWatchService.startIfWanted(c);
        if (c.getPackageManager().hasSystemFeature("android.software.leanback")) ReadyService.startIfWanted(c);
        try { Recorder.get(c).rearm(); Recorder.get(c).scan(); } catch (Throwable ignored) { }
        // an update TopShelf installed itself: open it again (allowed when TopShelf may draw over other apps)
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())
                && c.getSharedPreferences(Bridge.PREFS, Context.MODE_PRIVATE).getLong("updStartedAt", 0) > System.currentTimeMillis() - 15 * 60000) {
            c.getSharedPreferences(Bridge.PREFS, Context.MODE_PRIVATE).edit().remove("updStartedAt").apply();
            try {
                // (opened the way the Home button opens it: a plain launch here made the next Home press build a second
                // screen, start-up picture and all — 1.0.554)
                Intent i = new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .putExtra("redirect", true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                c.startActivity(i);
            } catch (Exception ignored) { }
        }
    }
}
