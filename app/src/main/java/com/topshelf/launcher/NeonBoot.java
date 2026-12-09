package com.topshelf.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * Neon Grid's boot screen (Chad picked it, 1.0.566): when TopShelf starts from nothing, a terminal types itself out
 * while Home is made underneath — each line resolves "[ OK ]" in turn, the last one waits with a blinking cursor until
 * Home is ready, then "[ ONLINE ]", a short chord, and the screen glitches away. Only in Neon Grid with Motion: Full
 * (remembered in prefs, as the look itself is read later). A few lines of text redrawn about eight times a second, for
 * the few seconds a start takes.
 */
final class NeonBoot extends View {
    private final String[][] lines;
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG), mono = new Paint(Paint.ANTI_ALIAS_FLAG), ok = new Paint(Paint.ANTI_ALIAS_FLAG),
            scan = new Paint(), band = new Paint();
    private final long t0 = SystemClock.uptimeMillis();
    private int shown = 0, resolved = 0;      // lines on screen, lines marked [ OK ]
    private boolean finishing, online, leaving;
    private long leaveAt;
    private Runnable gone;
    private final float R;

    static final String PREF = "neonBoot";
    static boolean wanted(Context c) { return c.getSharedPreferences(Bridge.PREFS, Context.MODE_PRIVATE).getBoolean(PREF, false); }

    NeonBoot(Context c, String version) {
        super(c);
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        R = Math.min(dm.widthPixels / 120f, dm.heightPixels / 67.5f);
        setBackgroundColor(GlassPanel.NEON_VOID);
        Typeface disp, m;
        try { disp = Typeface.createFromAsset(c.getAssets(), "fonts/Orbitron-Bold.ttf"); } catch (Throwable t) { disp = Typeface.DEFAULT_BOLD; }
        try { m = Typeface.createFromAsset(c.getAssets(), "fonts/JetBrainsMono-Regular.ttf"); } catch (Throwable t) { m = Typeface.MONOSPACE; }
        head.setTypeface(disp); head.setTextSize(3.4f * R); head.setColor(0xFFFFFFFF); head.setLetterSpacing(.12f);
        head.setShadowLayer(1.4f * R, 0, 0, 0xB3FF2E97);
        mono.setTypeface(m); mono.setTextSize(1.55f * R); mono.setColor(0xE6FFFFFF);
        ok.setTypeface(m); ok.setTextSize(1.55f * R); ok.setColor(GlassPanel.NEON_CYAN);
        scan.setColor(0x0AFFFFFF);
        String model = android.os.Build.MODEL == null ? "TV" : android.os.Build.MODEL.toUpperCase(java.util.Locale.US);
        lines = new String[][] {
            { "> loading neon_grid.sys", "[ OK ]" },
            { "> mounting /home", "[ OK ]" },
            { "> mounting /movies  /shows", "[ OK ]" },
            { "> tuning /live", "[ OK ]" },
            { "> linking espn // trakt", "[ OK ]" },
            { "> chad@topshelf", "[ ONLINE ]" },
        };
        headText = "TOPSHELF//OS";
        subText = "v" + version + "   //   " + model + "   //   " + new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(new java.util.Date());
        post(tick);
    }
    private final String headText, subText;

    /** Home is on screen: the lines left resolve quickly, then ONLINE and away; done runs once it's gone */
    void finish(Runnable done) { gone = done; finishing = true; }

    private long lastStep;
    private final Runnable tick = new Runnable() { @Override public void run() {
        long now = SystemClock.uptimeMillis();
        int last = lines.length - 1;
        long step = finishing ? 70 : 240;
        if (!leaving && now - lastStep >= step) {
            lastStep = now;
            if (shown < lines.length && (shown <= resolved)) { shown++; }
            else if (resolved < last && resolved < shown) { resolved++; NeonSound.play(NeonSound.LINE); }
            else if (resolved == last && finishing && !online) {
                online = true; resolved = lines.length; NeonSound.play(NeonSound.ONLINE);
                leaveAt = now + 420;
            }
        }
        if (online && !leaving && now >= leaveAt) { leaving = true; leaveAt = now; }
        if (leaving) {
            float k = (now - leaveAt) / 300f;
            if (k >= 1) { setVisibility(GONE); if (gone != null) gone.run(); return; }
            setAlpha(1f - k * k);
            setTranslationX(((now / 40) % 3 - 1) * R * .8f * (1 - k));      // (the glitch: a few jumps sideways as it goes)
        }
        invalidate();
        postDelayed(this, leaving ? 30 : 120);
    } };

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        // faint scanlines over the whole ground
        for (float y = 0; y < h; y += .5f * R) c.drawRect(0, y, w, y + Math.max(1, .1f * R), scan);
        float x = 9 * R, y = h * .3f;
        c.drawText(headText, x, y, head);
        c.drawText(subText, x, y + 2.6f * R, ok);
        // a magenta rule under the heading
        band.setColor(GlassPanel.NEON_MAGENTA); c.drawRect(x, y + 3.6f * R, x + 14 * R, y + 3.6f * R + Math.max(2, .22f * R), band);
        float ly = y + 7.6f * R, dotsTo = x + 46 * R;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < shown && i < lines.length; i++) {
            String a = lines[i][0];
            c.drawText(a, x, ly, mono);
            float aw = mono.measureText(a);
            // the dot leader up to the status
            StringBuilder dots = new StringBuilder(" ");
            float dw = mono.measureText(".");
            int n = Math.max(2, (int) ((dotsTo - x - aw) / dw) - 1);
            for (int k = 0; k < n; k++) dots.append('.');
            mono.setAlpha(110); c.drawText(dots.toString(), x + aw, ly, mono); mono.setAlpha(230);
            if (i < resolved) {
                boolean last = i == lines.length - 1;
                ok.setColor(last ? GlassPanel.NEON_MAGENTA : GlassPanel.NEON_CYAN);
                c.drawText(lines[i][1], dotsTo + R, ly, ok);
            } else if ((now / 400) % 2 == 0) {
                // the cursor, blinking, on the line still working
                band.setColor(GlassPanel.NEON_CYAN);
                c.drawRect(dotsTo + R, ly - 1.25f * R, dotsTo + 2 * R, ly + .2f * R, band);
            }
            ly += 2.6f * R;
        }
    }
}
