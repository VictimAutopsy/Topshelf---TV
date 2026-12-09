package com.topshelf.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Claude's look (Chad agreed, 1.0.580): every few minutes TopShelf reads requests/pending.json in the private updates
 * repository — {"requests":[{"id":"r20261209a","do":"look","screen":"live","keys":"d4"}, …]} — and does each new one
 * once, from a fixed list only:
 *   look      show one screen (home, movies, series, sports, standings, live, settings, title), optionally moved
 *             with the remote's arrows (keys "d4r2"), take its picture, back to Home — only at a quiet moment: in
 *             front, nothing playing, on Home/Movies/TV Shows/the screensaver, no button for 25 s (the self-check's rule);
 *   selfcheck run the self-check (same moment);
 *   events    send the recent events (scrubbed, as in a glitch report) — any time, nothing on screen changes.
 * Results go to reports/requests/<id>…; a real button press stops a look. Nothing installs, deletes or changes a
 * setting. Settings › System › Let Claude look turns it off.
 */
final class RemoteLook {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean started;
    private static final long EVERY = 3 * 60000L;

    private RemoteLook() { }

    static synchronized void start(final MainActivity a) {
        if (started) return;
        started = true;
        main.postDelayed(new Runnable() { @Override public void run() {
            main.postDelayed(this, EVERY);
            if (!on(a)) return;
            new Thread(new Runnable() { @Override public void run() { poll(a); } }, "remote-look").start();
        } }, 60000);
    }

    private static boolean on(MainActivity a) {
        try { NativeHome h = a.nativeHome(); return h == null || !"off".equals(h.S.optString("claudeLook")); } catch (Throwable t) { return true; }
    }

    private static void poll(final MainActivity a) {
        try {
            final SharedPreferences p = a.getSharedPreferences(Bridge.PREFS, Context.MODE_PRIVATE);
            final Updater u = new Updater(a, p);
            String txt = u.fetch("requests/pending.json");
            if (txt == null || txt.trim().isEmpty()) return;
            JSONArray rs = new JSONObject(txt).optJSONArray("requests");
            if (rs == null) return;
            final String done = p.getString("lookDone", "");
            for (int i = 0; i < rs.length(); i++) {
                final JSONObject r = rs.optJSONObject(i);
                if (r == null) continue;
                final String id = r.optString("id").replaceAll("[^A-Za-z0-9_-]", "");
                if (id.isEmpty() || (" " + done + " ").contains(" " + id + " ")) continue;
                String what = r.optString("do");
                if (what.equals("events")) {
                    mark(p, id);
                    Diag.ev("look: Claude asked for the recent events (request " + id + ")");
                    JSONObject o = new JSONObject().put("id", id).put("version", a.verNameNow()).put("events", Diag.events());
                    u.upload("reports/requests/" + id + "-events.json", Diag.scrub(o.toString(1)), "Look " + a.verNameNow());
                    continue;
                }
                if (!what.equals("look") && !what.equals("selfcheck")) { mark(p, id); continue; }      // (not on the list: ignored)
                // the screen changes: only at a quiet moment, one a round; the rest wait for the next round
                final String screen = r.optString("screen", "home").replaceAll("[^a-z]", "");
                final String keys = r.optString("keys", "");
                final boolean self = what.equals("selfcheck");
                main.post(new Runnable() { @Override public void run() {
                    if (SelfCheck.running() || !a.readyForSelfCheck()) return;
                    mark(p, id);
                    if (self) SelfCheck.start(a, "asked for by Claude (request " + id + ")");
                    else SelfCheck.look(a, id, okScreen(screen), keys);
                } });
                return;
            }
        } catch (Throwable t) { Diag.ev("look: couldn't read the requests (" + t.getClass().getSimpleName() + ")"); }
    }

    private static String okScreen(String s) {
        switch (s) {
            case "home": case "movies": case "series": case "sports": case "standings": case "live": case "settings": case "title": return s;
            default: return "home";
        }
    }

    /** done: never again (the last 40 kept) */
    private static synchronized void mark(SharedPreferences p, String id) {
        String d = (p.getString("lookDone", "") + " " + id).trim();
        String[] parts = d.split(" ");
        if (parts.length > 40) { StringBuilder b = new StringBuilder(); for (int i = parts.length - 40; i < parts.length; i++) b.append(parts[i]).append(' '); d = b.toString().trim(); }
        p.edit().putString("lookDone", d).apply();
    }
}
