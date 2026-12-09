package com.topshelf.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;

/**
 * Neon Grid (the cyberpunk look) on Featured Home: the pieces that only it has.
 *  - Corners: four cyan frame marks at the screen's corners, drawn once.
 *  - Prompt: the terminal line above the story ("chad@topshelf:~/featured $ now --rotate").
 *  - Typer: a title typing itself in with a cyan block cursor. The whole title is laid out from the start
 *    (the letters not typed yet are see-through), so nothing below it moves while it types.
 */
final class NeonHome {
    private NeonHome() { }

    static final int PINK_USER = 0xFFFF8CC6;

    /** four L-marks at the corners of the screen (the HUD's frame), drawn once */
    static final class Corners extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float in, arm;
        Corners(Context ctx, float rem) {
            super(ctx);
            p.setColor(0xB319E6FF); p.setStrokeWidth(Math.max(2f, .2f * rem)); p.setStrokeCap(Paint.Cap.SQUARE);
            in = 2.2f * rem; arm = 2.6f * rem;
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight();
            c.drawLine(in, in, in + arm, in, p); c.drawLine(in, in, in, in + arm, p);
            c.drawLine(w - in, in, w - in - arm, in, p); c.drawLine(w - in, in, w - in, in + arm, p);
            c.drawLine(in, hh - in, in + arm, hh - in, p); c.drawLine(in, hh - in, in, hh - in - arm, p);
            c.drawLine(w - in, hh - in, w - in - arm, hh - in, p); c.drawLine(w - in, hh - in, w - in, hh - in - arm, p);
        }
    }

    /** the terminal line: the user in pink, the path in cyan, the command in white */
    static CharSequence prompt(String path, String cmd) {
        String user = "chad@topshelf", s = user + ":" + path + " $ " + cmd;
        SpannableString sp = new SpannableString(s);
        sp.setSpan(new ForegroundColorSpan(PINK_USER), 0, user.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int ps = user.length() + 1;
        sp.setSpan(new ForegroundColorSpan(GlassPanel.NEON_CYAN), ps, ps + path.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(0x99EAF6FF), ps + path.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    /** "A   ·   B" → "A  //  B" */
    /** a key named in running words ("OK on “Photos” to reload", "hold OK on a channel") in brackets, as the hints
        have it: "[OK] on “Photos” to reload", "[HOLD OK] on a channel" */
    static String keyWords(String s) {
        if (s == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![\\[\\w])((?:[Hh]old )?OK|Back)(?= (?:on|to|puts|and|again)\\b)").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, "[" + m.group(1).toUpperCase(java.util.Locale.US) + "]");
        m.appendTail(b);
        return b.toString();
    }
    static String slashes(String meta) { return meta == null ? "" : meta.replace("   ·   ", "  //  ").replace(" · ", " // "); }

    /** a title typing itself in, then its cursor blinking a few times and going */
    /* A title decoding itself (Chad picked it, 1.0.566; it used to type on): every letter shows as a random cyan
       glyph and locks into the real one, left to right with a little jitter, in about half a second; then the cursor
       blinks a few times at the end. Each scrambled glyph keeps its real letter's width, so nothing moves or wraps. */
    static final class Typer implements Runnable {
        private final TextView v;
        private String text = "";
        private int blinks;
        private long t0;
        private float glowR = -1, glowDx, glowDy; private int glowC;
        private final java.util.Random rnd = new java.util.Random();
        Typer(TextView v) { this.v = v; }
        void start(String t) {
            stop();
            text = t == null ? "" : t;
            if (glowR < 0) { glowR = v.getShadowRadius(); glowDx = v.getShadowDx(); glowDy = v.getShadowDy(); glowC = v.getShadowColor(); }
            if (GlassPanel.calm) { finish(); return; }      // (Motion: Calm — the whole title at once)
            blinks = 0; t0 = android.os.SystemClock.uptimeMillis();
            glow(false);
            paint(0);
            v.postDelayed(this, DECODE_STEP);
        }
        /* The title's glow is a blur the graphics chip redoes each time the text changes: it is off while the
           letters decode (a dozen quick changes) and back on once the title is whole. */
        private void glow(boolean on) { if (on) v.setShadowLayer(glowR, glowDx, glowDy, glowC); else v.setShadowLayer(0, 0, 0, 0); }
        void stop() { v.removeCallbacks(this); }
        /** the glow's colour (the backdrop's neon), kept for when the title is whole */
        void tint(int c) { if (glowR < 0) { glowR = v.getShadowRadius(); glowDx = v.getShadowDx(); glowDy = v.getShadowDy(); } glowC = c; if (v.getShadowRadius() > 0) v.setShadowLayer(glowR, glowDx, glowDy, glowC); }
        /** straight to the whole title, no cursor */
        void finish() { stop(); blinks = 99; glow(true); paint(1); }
        @Override public void run() {
            float f = (android.os.SystemClock.uptimeMillis() - t0) / (float) DECODE_MS;
            if (f < 1) { paint(f); v.postDelayed(this, DECODE_STEP); return; }
            if (blinks == 0) glow(true);
            if (blinks < 5) { blinks++; paint(1); v.postDelayed(this, 480); }
            else { blinks = 99; paint(1); }
        }
        private void paint(float f) {
            // the whole title plus one space for the cursor at the end, always: the layout never changes
            SpannableString sp = new SpannableString(text + " ");
            if (f < 1) scramble(sp, text, f, rnd);
            boolean cursor = blinks < 99 && (f < 1 || blinks % 2 == 0);
            if (cursor) sp.setSpan(new Cursor(), text.length(), text.length() + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            v.setText(sp);
        }
    }
    static final long DECODE_MS = 460, DECODE_STEP = 40;
    private static final String GLYPHS = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789#$%&@*+=<>/\\";
    /** when letter i of n locks in (0–1 of the decode): left to right, each a little early or late */
    static float lockAt(int i, int n, int seed) {
        int hsh = (i * 73856093) ^ (seed * 19349663);
        float jitter = ((hsh >>> 8) & 0xFF) / 255f;
        return Math.min(.97f, (n <= 1 ? 0 : i / (float) (n - 1)) * .72f + jitter * .25f);
    }
    /** the letters not locked in yet (at f, 0–1) as scrambled glyphs, each as wide as its letter */
    static void scramble(android.text.Spannable sp, String text, float f, java.util.Random rnd) {
        int n = text.length(), seed = text.hashCode();
        for (int i = 0; i < n; i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || f >= lockAt(i, n, seed)) continue;
            sp.setSpan(new Scramble(GLYPHS.charAt(rnd.nextInt(GLYPHS.length()))), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
    /** a decoding letter: a random glyph in cyan, squeezed into the real letter's width */
    static final class Scramble extends android.text.style.ReplacementSpan {
        private final char g;
        Scramble(char g) { this.g = g; }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
            if (fm != null) p.getFontMetricsInt(fm);
            return Math.round(p.measureText(t, s, e));
        }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            float w = p.measureText(t, s, e), gw = p.measureText(String.valueOf(g));
            int col = p.getColor();
            p.setColor(0xE619E6FF);
            c.save();
            if (gw > w && gw > 0) { c.translate(x, 0); c.scale(w / gw, 1); c.drawText(String.valueOf(g), 0, y, p); }
            else c.drawText(String.valueOf(g), x + (w - gw) / 2, y, p);
            c.restore();
            p.setColor(col);
        }
    }

    /** a stretch of text in another typeface (TypefaceSpan(Typeface) is Android 9 and up) */
    static final class FaceSpan extends android.text.style.MetricAffectingSpan {
        private final android.graphics.Typeface tf;
        FaceSpan(android.graphics.Typeface tf) { this.tf = tf; }
        @Override public void updateMeasureState(android.text.TextPaint p) { p.setTypeface(tf); }
        @Override public void updateDrawState(android.text.TextPaint p) { p.setTypeface(tf); }
    }

    /** "Top 10 right now" → "top-10-right-now" (a row's folder in its heading) */
    static String slug(String t) {
        String s = (t == null ? "" : t).toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "row" : s;
    }

    /** a row's heading: its name in capitals, then its folder small, in mono and cyan */
    static CharSequence heading(String title, String folder, android.graphics.Typeface mono) {
        String a = title.toUpperCase(java.util.Locale.US), b = "   " + folder + "/" + slug(title);
        SpannableString sp = new SpannableString(a + b);
        sp.setSpan(new FaceSpan(mono), a.length(), a.length() + b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.RelativeSizeSpan(.62f), a.length(), a.length() + b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(0xB319E6FF), a.length(), a.length() + b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    /** the terminal line with a block cursor after it (on or off, for the blink) */
    static CharSequence promptCursor(String path, String cmd, boolean on) {
        SpannableString base = new SpannableString(prompt(path, cmd));
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(base);
        int at = b.length();
        b.append(" ");
        if (on) b.setSpan(new Cursor(), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /* The glitch cut on changing tab: for a fifth of a second a few thin bands of the screen flash cyan and magenta,
       offset sideways, in three jumps. Only those few bands are drawn (the rest of the overlay is empty); it is taken
       away when it's done. Not with Motion: Calm. */
    static void glitch(final android.widget.FrameLayout host, float rem) {
        if (!GlassPanel.neonFull() || host.getWidth() <= 0) return;
        final Glitch v = new Glitch(host.getContext(), rem);
        host.addView(v, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        v.postDelayed(new Runnable() { @Override public void run() {
            if (++v.step > 3) { host.removeView(v); return; }
            v.invalidate();
            v.postDelayed(this, 60);
        } }, 60);
    }
    static final class Glitch extends View {
        private final Paint p = new Paint();
        private final java.util.Random rnd = new java.util.Random();
        private final float rem;
        int step;
        Glitch(Context ctx, float rem) { super(ctx); this.rem = rem; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight();
            rnd.setSeed(step * 7919L + 17);
            for (int i = 0; i < 5; i++) {
                float y = rnd.nextFloat() * hh, bh = (.25f + rnd.nextFloat() * 1.1f) * rem, dx = (rnd.nextFloat() - .5f) * 6f * rem;
                p.setColor(i % 2 == 0 ? 0x7319E6FF : 0x73FF2E97);
                c.drawRect(Math.max(0, dx), y, Math.min(w, w + dx), y + bh, p);
            }
        }
        @Override public boolean hasOverlappingRendering() { return false; }
    }

    /** the rolling scan bar: a faint cyan band drifting down the screen every seven seconds (one picture, moved) */
    static final class ScanBar extends View {
        private android.animation.ObjectAnimator roll;
        ScanBar(Context ctx) {
            super(ctx);
            setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { 0x0019E6FF, 0x1219E6FF, 0x0019E6FF }));
            setVisibility(INVISIBLE);
        }
        void run(boolean on, int screenH) {
            if (roll != null) { roll.cancel(); roll = null; }
            if (!on || !GlassPanel.neonFull()) { setVisibility(INVISIBLE); return; }
            setVisibility(VISIBLE);
            roll = android.animation.ObjectAnimator.ofFloat(this, View.TRANSLATION_Y, -getLayoutParams().height, screenH);
            roll.setDuration(7000); roll.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            roll.setInterpolator(new android.view.animation.LinearInterpolator());
            roll.start();
        }
    }

    /** a details line for Neon Grid: "2026 // SCI-FI // 2H 14M // ★ 8.1", capitals, the rating in cyan,
        [bracketed] tags (4K, HDR…) in magenta */
    static CharSequence metaLine(String meta) {
        String t = slashes(meta == null ? "" : meta).replace("  ·  ", "  //  ").replace(", ", " · ").toUpperCase(java.util.Locale.US);
        SpannableString sp = new SpannableString(t);
        int st = t.indexOf('★');
        if (st >= 0) { int e = t.indexOf("//", st); if (e < 0) e = t.length(); sp.setSpan(new ForegroundColorSpan(GlassPanel.NEON_CYAN), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
        for (int k = t.indexOf('['); k >= 0; k = t.indexOf('[', k + 1)) { int e = t.indexOf(']', k); if (e < 0) break; sp.setSpan(new ForegroundColorSpan(PINK_USER), k, e + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
        return sp;
    }

    /** the short terminal line of the sketches: "~/movies $ ls up-next", the folder pink, the command cyan */
    static CharSequence shortPrompt(String path, String cmd, boolean cursor) {
        String s = path + " $ " + cmd;
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(s);
        b.setSpan(new ForegroundColorSpan(PINK_USER), 0, path.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(0xCCEAF6FF), path.length(), path.length() + 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(GlassPanel.NEON_CYAN), path.length() + 3, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int at = b.length(); b.append(" ");
        if (cursor) b.setSpan(new Cursor(), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /** a card's quiet edge when you're not on it: a cyan hairline round its cut shape */
    static final class Hairline extends android.graphics.drawable.Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        Hairline(int color) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, .08f * GlassPanel.rem)); p.setColor(color); }
        @Override protected void onBoundsChange(android.graphics.Rect b) {
            float o = p.getStrokeWidth() / 2;
            GlassPanel.Chamfer.shape(path, b.left + o, b.top + o, b.right - o, b.bottom - o, Math.min(b.height() * .3f, .8f * GlassPanel.rem));
        }
        @Override public void draw(Canvas c) { c.drawPath(path, p); }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** a hint as keys in brackets: "OK · Preview  ·  hold OK · More" → "[OK] preview   [HOLD OK] more" */
    static String keys(String hint) {
        /* "OK · Open in Nuvio   ·   hold OK · More   ·   ◀ ▶ choose   ·   Back · The Dark Knight" →
           "[OK] Open in Nuvio    [HOLD OK] More    [◀ ▶] choose    [BACK] The Dark Knight": the key in capitals in
           brackets, the words as they were (names keep their case); a lone key ("OK") is just "[OK]" */
        StringBuilder b = new StringBuilder();
        for (String part : hint.split("\\s{2,}·\\s{2,}")) {
            part = part.trim();
            if (part.isEmpty()) continue;
            if (b.length() > 0) b.append("    ");
            java.util.regex.Matcher ar = java.util.regex.Pattern.compile("^([◀▶▲▼←→↑↓]+(?:\\s*[◀▶▲▼←→↑↓]+)*)\\s*(?:·\\s*)?(.*)$").matcher(part);
            if (ar.find() && !ar.group(1).isEmpty()) { b.append('[').append(ar.group(1).trim()).append(']'); if (!ar.group(2).isEmpty()) b.append(' ').append(ar.group(2)); continue; }
            int d = part.indexOf(" · ");
            if (d > 0 && part.substring(0, d).matches("(?i)hold OK|OK|Back|Menu|Play|Pause|Play/Pause|Hold|Home")) { b.append('[').append(part.substring(0, d).toUpperCase(java.util.Locale.US)).append("] ").append(part.substring(d + 3)); continue; }
            java.util.regex.Matcher k = java.util.regex.Pattern.compile("^(hold OK|OK|Back|BACK|Menu)\\b\\s*(.*)$").matcher(part);
            if (k.find()) { b.append('[').append(k.group(1).toUpperCase(java.util.Locale.US)).append(']'); if (!k.group(2).isEmpty()) b.append(' ').append(k.group(2)); continue; }
            b.append(part);
        }
        return b.toString();
    }

    /* The block cursor: as wide as the letter it stands on (so nothing moves), but only a letter's height and a
       little narrower than a wide letter, cyan with a soft glow (a full-height block looked like a slab on titles). */
    static final class Cursor extends android.text.style.ReplacementSpan {
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
            if (fm != null) p.getFontMetricsInt(fm);
            return Math.round(p.measureText(t, s, e));
        }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            float w = p.measureText(t, s, e), ts = p.getTextSize(), bw = Math.min(Math.max(w, ts * .3f), ts * .55f);
            int col = p.getColor(); Paint.Style st = p.getStyle();
            p.setStyle(Paint.Style.FILL); p.setColor(GlassPanel.NEON_CYAN);
            c.drawRect(x + ts * .04f, y - ts * .74f, x + ts * .04f + bw, y + ts * .04f, p);
            p.setColor(col); p.setStyle(st);
        }
    }

    /** Neon Grid's row (Settings, choices): its own cut box with a hairline, a little space above and below so rows
        read as separate boxes, as on the sketch; filled and outlined in magenta for the one you're on */
    static final class RowBox extends android.graphics.drawable.Drawable {
        private final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG), o = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        RowBox(int fill, int outline) { f.setColor(fill); o.setStyle(Paint.Style.STROKE); o.setStrokeWidth(Math.max(1f, .09f * GlassPanel.rem)); o.setColor(outline); }
        @Override protected void onBoundsChange(android.graphics.Rect b) {
            float g = .22f * GlassPanel.rem, s = o.getStrokeWidth() / 2;
            GlassPanel.Chamfer.shape(path, b.left + s, b.top + g, b.right - s, b.bottom - g, Math.min((b.height() - 2 * g) * .3f, .7f * GlassPanel.rem));
        }
        @Override public void draw(Canvas c) { if ((f.getColor() >>> 24) != 0) c.drawPath(path, f); if ((o.getColor() >>> 24) != 0) c.drawPath(path, o); }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** letters not typed yet: see-through, and without the title's glow (it showed the whole title as a ghost) */
    static final class Hide extends android.text.style.CharacterStyle {
        @Override public void updateDrawState(android.text.TextPaint tp) { tp.setColor(Color.TRANSPARENT); tp.clearShadowLayer(); }
    }

    /** a name from outside (a playlist's group) without the emoji some providers put in it: they come in the TV's
        own cartoon style and don't sit in a terminal line */
    static String plain(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i); i += Character.charCount(cp);
            int t = Character.getType(cp);
            if (t == Character.OTHER_SYMBOL || t == Character.SURROGATE || cp == 0xFE0F || cp == 0x200D || (cp >= 0x1F000 && cp <= 0x1FAFF)) continue;
            b.appendCodePoint(cp);
        }
        return b.toString().trim().replaceAll("\\s{2,}", " ");
    }
}
