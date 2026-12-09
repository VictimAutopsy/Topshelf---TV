package com.topshelf.launcher;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Notes what TopShelf's main thread is stuck on when it stops answering for a few seconds (the TV gives up on it
 * after about five, and the trace Android keeps can be empty or cut short). A helper thread asks the main thread to
 * answer every second; if it hasn't after 3 s, the main thread's stack is written down once (prefs "lastFreeze"),
 * and the crash report sends it with the next start if Android did call it a freeze. Only code positions: nothing
 * watched, no links or keys.
 */
final class FreezeWatch extends Thread {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences pr;
    private volatile long answered = SystemClock.uptimeMillis();
    private final Runnable pong = new Runnable() { @Override public void run() { answered = SystemClock.uptimeMillis(); } };

    private FreezeWatch(SharedPreferences prefs) { super("freeze-watch"); pr = prefs; setDaemon(true); setPriority(MIN_PRIORITY); }

    private static FreezeWatch one;
    static synchronized void start(SharedPreferences prefs) { if (one == null) { one = new FreezeWatch(prefs); one.start(); } }

    /* Every 0.1 s the main thread is asked to answer (only when it answered the last ask). Stuck 0.35 s: where it is,
       once per stall, as a "busy:" event — the slow frames' "the app was busy with something else" named (1.0.558;
       at most 30 an hour, the same place not again within a minute). Stuck 3 s: the full stack, as before. */
    private volatile boolean waiting;
    private volatile long postedAt;
    private final Runnable pong2 = new Runnable() { @Override public void run() { answered = SystemClock.uptimeMillis(); waiting = false; } };
    @Override public void run() {
        boolean noted = false, sampled = false;
        long hourAt = 0; int inHour = 0;
        java.util.HashMap<String, Long> lastAt = new java.util.HashMap<>();
        while (true) {
            if (!waiting) { waiting = true; postedAt = SystemClock.uptimeMillis(); main.post(pong2); }
            // (during a self-check or Claude's look, finer: every 30 ms, named from 0.12 s — Settings' late frames
            //  were 0.1–0.3 s and never reached 0.35, so nothing said where they came from)
            boolean fine = SelfCheck.running();
            try { Thread.sleep(fine ? 30 : 100); } catch (InterruptedException e) { return; }
            long now = SystemClock.uptimeMillis(), stuck = waiting ? now - postedAt : 0;
            long thr = fine ? 120 : 350;
            if (!waiting || stuck < thr - 50) { noted = false; sampled = false; continue; }
            if (!sampled && stuck >= thr) {
                sampled = true;
                try {
                    if (now - hourAt > 3600000L) { hourAt = now; inHour = 0; }
                    String where = where(Looper.getMainLooper().getThread().getStackTrace(), 3);
                    Long was = lastAt.get(where);
                    if (inHour < (fine ? 60 : 30) && !where.isEmpty() && (was == null || now - was > (fine ? 5000L : 60000L))) {
                        inHour++; lastAt.put(where, now);
                        Diag.ev("busy: the app was held up" + (fine ? " " + stuck + " ms+" : "") + " in " + where);
                    }
                } catch (Throwable ignored) { }
            }
            if (stuck >= 3000 && !noted) {
                noted = true;
                try {
                    StringBuilder b = new StringBuilder("main thread busy for " + stuck / 1000 + " s:\n");
                    int i = 0;
                    for (StackTraceElement e : Looper.getMainLooper().getThread().getStackTrace()) { if (i++ >= 40) break; b.append("  at ").append(e).append('\n'); }
                    pr.edit().putString("lastFreeze", b.toString()).putLong("lastFreezeAt", System.currentTimeMillis()).apply();
                    String top = where(Looper.getMainLooper().getThread().getStackTrace(), 1);
                    Diag.ev("freeze: the app was stuck " + stuck / 1000 + " s" + (top.isEmpty() ? "" : " in " + top));
                } catch (Throwable ignored) { }
            }
        }
    }
    /** TopShelf's own places on a stack, innermost first ("NativeVod.build:812 ← NativeVod.show:301"); if the top is
        Android's own code, its innermost frame leads ("[android.graphics.BitmapFactory.decodeStream] ← …") */
    private static String where(StackTraceElement[] st, int n) {
        StringBuilder b = new StringBuilder(); int k = 0;
        if (st.length > 0 && !st[0].getClassName().startsWith("com.topshelf") && n > 1) {
            String c = st[0].getClassName();
            if (!c.startsWith("android.os.MessageQueue")) b.append('[').append(c.substring(c.lastIndexOf('.') + 1)).append('.').append(st[0].getMethodName()).append("] ");
        }
        for (StackTraceElement e : st) {
            if (!e.getClassName().startsWith("com.topshelf")) continue;
            if (k > 0) b.append(" \u2190 ");
            b.append(e.getClassName().replace("com.topshelf.launcher.", "")).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
            if (++k >= n) break;
        }
        return k == 0 ? "" : b.toString();
    }
}
