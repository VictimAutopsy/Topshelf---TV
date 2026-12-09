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
    static String slashes(String meta) { return meta == null ? "" : meta.replace("   ·   ", "  //  ").replace(" · ", " // "); }

    /** a title typing itself in, then its cursor blinking a few times and going */
    static final class Typer implements Runnable {
        private final TextView v;
        private String text = "";
        private int shown, blinks;
        Typer(TextView v) { this.v = v; }
        void start(String t) {
            stop();
            text = t == null ? "" : t;
            shown = 0; blinks = 0;
            paint();
            v.postDelayed(this, 160);
        }
        void stop() { v.removeCallbacks(this); }
        /** straight to the whole title, no cursor */
        void finish() { stop(); shown = text.length(); blinks = 99; paint(); }
        @Override public void run() {
            if (shown < text.length()) {
                shown = Math.min(text.length(), shown + Math.max(1, text.length() / 28));
                paint();
                v.postDelayed(this, 38);
            } else if (blinks < 7) {
                blinks++;
                paint();
                v.postDelayed(this, 480);
            } else { blinks = 99; paint(); }
        }
        private void paint() {
            // the whole title plus one space for the cursor at the end, always: the layout never changes
            SpannableString sp = new SpannableString(text + " ");
            if (shown < text.length()) sp.setSpan(new ForegroundColorSpan(Color.TRANSPARENT), shown, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            boolean cursor = blinks < 99 && (shown < text.length() || blinks % 2 == 0);
            if (cursor) {
                int at = Math.min(shown, text.length());
                sp.setSpan(new BackgroundColorSpan(GlassPanel.NEON_CYAN), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sp.setSpan(new ForegroundColorSpan(Color.TRANSPARENT), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            v.setText(sp);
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
        if (on) b.setSpan(new BackgroundColorSpan(GlassPanel.NEON_CYAN), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }
}
