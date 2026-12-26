package com.topshelf.launcher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Neon Grid's UI sounds (Chad picked them, 1.0.566): soft synth blips made by TopShelf itself — no sound files in the
 * app. The waves are worked out once, written to the cache as tiny WAV files and played through a SoundPool (quick
 * to start, several at once). Quiet, never over video, and Settings › Home › Neon sounds turns them off.
 */
final class NeonSound {
    static final int MOVE = 0, OK = 1, BACK = 2, TAB = 3, LINE = 4, ONLINE = 5;
    private static final int RATE = 44100;
    private static SoundPool pool;
    private static final int[] ids = new int[6];
    private static boolean ready;
    static volatile boolean on;
    private static long lastMove;

    private NeonSound() { }

    /** made once, off the main thread */
    static void init(final Context c) {
        if (pool != null) return;
        pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        new Thread(new Runnable() { @Override public void run() {
            try {
                File dir = new File(c.getCacheDir(), "neon-sfx-v1"); dir.mkdirs();
                float[][] w = { move(), ok(), back(), tab(), line(), online() };
                for (int i = 0; i < w.length; i++) {
                    File f = new File(dir, i + ".wav");
                    if (!f.exists() || f.length() < 100) write(f, w[i]);
                    ids[i] = pool.load(f.getAbsolutePath(), 1);
                }
                ready = true;
            } catch (Throwable t) { Diag.ev("neon sounds: couldn't make them (" + t.getMessage() + ")"); }
        } }, "neon-sfx").start();
    }

    static void play(int which) {
        if (!on || !ready || pool == null) return;
        if (which == MOVE) {      // (a held arrow repeats fast: one blip every 70 ms at most)
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastMove < 70) return;
            lastMove = now;
        }
        final float v = which == MOVE || which == LINE ? .22f : which == TAB ? .3f : .32f;
        final int id = ids[which];
        /* Never on the screen's thread: the first sound after a quiet spell wakes the TV's sound output, and play()
           waits for it (self-check, 22 Dec: 120 ms+ in SoundPool._play on changing tab, a 0.2 s frame). */
        final long asked = android.os.SystemClock.uptimeMillis();
        player().post(new Runnable() { @Override public void run() {
            if (android.os.SystemClock.uptimeMillis() - asked > 250) return;      // (too late to belong to its key press)
            try { pool.play(id, v, v, 1, 0, 1f); } catch (Throwable ignored) { }
        } });
    }
    private static android.os.Handler player;
    /** the sounds' own thread (play() is only called from the screen's thread) */
    private static android.os.Handler player() {
        if (player == null) {
            android.os.HandlerThread t = new android.os.HandlerThread("neon-play", android.os.Process.THREAD_PRIORITY_AUDIO);
            t.start();
            player = new android.os.Handler(t.getLooper());
        }
        return player;
    }

    // ---- the sounds (mono, -1..1)
    private static float[] buf(float sec) { return new float[Math.round(sec * RATE)]; }
    /** a short bright blip: two sines, a fast fall */
    private static float[] move() {
        float[] b = buf(.035f);
        for (int i = 0; i < b.length; i++) { double t = i / (double) RATE, e = Math.exp(-t / .007);
            b[i] = (float) ((Math.sin(2 * Math.PI * 2093 * t) * .7 + Math.sin(2 * Math.PI * 4186 * t) * .18) * e * atk(t)); }
        return b;
    }
    /** OK: up a fifth, a little body */
    private static float[] ok() {
        float[] b = buf(.11f);
        for (int i = 0; i < b.length; i++) { double t = i / (double) RATE, f = t < .028 ? 988 : 1480, e = Math.exp(-(t < .028 ? t : t - .028) / .03);
            b[i] = (float) ((Math.sin(2 * Math.PI * f * t) + Math.sin(2 * Math.PI * f * 3 * t) * .12) * e * .75 * atk(t < .028 ? t : t - .028)); }
        return b;
    }
    /** Back: down a fifth */
    private static float[] back() {
        float[] b = buf(.09f);
        for (int i = 0; i < b.length; i++) { double t = i / (double) RATE, f = t < .025 ? 1319 : 880, e = Math.exp(-(t < .025 ? t : t - .025) / .025);
            b[i] = (float) (Math.sin(2 * Math.PI * f * t) * e * .7 * atk(t < .025 ? t : t - .025)); }
        return b;
    }
    /** a new tab: a quick rising sweep with a breath of noise */
    private static float[] tab() {
        float[] b = buf(.16f); double ph = 0; java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < b.length; i++) { double t = i / (double) RATE, k = t / .16, f = 420 + 1600 * k * k, e = Math.sin(Math.PI * Math.min(1, k * 1.15)) ;
            ph += 2 * Math.PI * f / RATE;
            b[i] = (float) ((Math.sin(ph) * .55 + (r.nextFloat() * 2 - 1) * .06) * e * .7); }
        return b;
    }
    /** the boot's line ticking in: a tiny dry click */
    private static float[] line() {
        float[] b = buf(.02f);
        for (int i = 0; i < b.length; i++) { double t = i / (double) RATE, e = Math.exp(-t / .003);
            b[i] = (float) (Math.sin(2 * Math.PI * 3136 * t) * e * .6); }
        return b;
    }
    /** "online": a soft chord swelling and gone */
    private static float[] online() {
        float[] b = buf(.5f);
        double[] fs = { 523.25, 783.99, 1046.5, 1567.98 };
        for (int i = 0; i < b.length; i++) { double t = i / (double) RATE, e = Math.min(1, t / .04) * Math.exp(-t / .16), s = 0;
            for (int k = 0; k < fs.length; k++) s += Math.sin(2 * Math.PI * fs[k] * t * (1 + .002 * k)) / (k + 1.5);
            b[i] = (float) (s * e * .55); }
        return b;
    }
    /** a 2 ms rise, so nothing clicks */
    private static double atk(double t) { return Math.min(1, t / .002); }

    private static void write(File f, float[] w) throws Exception {
        int n = w.length, data = n * 2;
        byte[] o = new byte[44 + data];
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(o).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.put("RIFF".getBytes("US-ASCII")).putInt(36 + data).put("WAVE".getBytes("US-ASCII"));
        bb.put("fmt ".getBytes("US-ASCII")).putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
        bb.put("data".getBytes("US-ASCII")).putInt(data);
        for (float s : w) bb.putShort((short) Math.round(Math.max(-1, Math.min(1, s)) * 32000));
        FileOutputStream fo = new FileOutputStream(f);
        try { fo.write(o); } finally { fo.close(); }
    }
}
