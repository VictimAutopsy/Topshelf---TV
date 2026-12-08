package com.topshelf.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;

/**
 * Neon Grid (the cyberpunk look) on Featured Home: the pieces that only it has.
 *  - Floor: a magenta grid lying back into the distance under the picture, drifting toward you. It is one
 *    ready-made picture on a tilted plane: only the picture's position moves (no redraw per frame).
 *  - Corners: four cyan frame marks at the screen's corners, drawn once.
 *  - Prompt: the terminal line above the story ("chad@topshelf:~/featured $ now --rotate").
 *  - Typer: a title typing itself in with a cyan block cursor. The whole title is laid out from the start
 *    (the letters not typed yet are see-through), so nothing below it moves while it types.
 */
final class NeonHome {
    private NeonHome() { }

    static final int PINK_USER = 0xFFFF8CC6;

    /** the grid floor: magenta lines lying back to a horizon at its top, the cross lines drifting toward
        you. Only a few dozen thin lines, worked out in perspective here: no picture kept, no layer. */
    static final class Floor extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float cell;
        private float phase;
        private ValueAnimator drift;
        private static final float FAR = 9f, STEP = .3f;          // how deep the floor goes (in cells: the near edge is 1)
        Floor(Context ctx, float rem) {
            super(ctx);
            cell = 7f * rem;
            p.setStrokeWidth(Math.max(1.5f, .12f * rem));
        }
        @Override protected void onSizeChanged(int w, int hh, int ow, int oh) {
            p.setShader(new android.graphics.LinearGradient(0, 0, 0, hh, new int[] { 0x00FF2E97, 0x00FF2E97, 0xFFFF2E97 }, new float[] { 0f, .12f, 1f }, android.graphics.Shader.TileMode.CLAMP));
        }
        /* (seen through at .42: drawn straight, not through a layer of its own each frame) */
        @Override public boolean hasOverlappingRendering() { return false; }
        /** a depth (1 near … FAR) to the height on screen (bottom … top) */
        private float yAt(float z, float hh) { float sf = 1f / FAR; return hh * (1f / z - sf) / (1f - sf); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight(), mid = w / 2f, sf = 1f / FAR;
            // lines running away from you, meeting toward the middle of the horizon
            int n = (int) Math.ceil(mid / cell) + 4;
            for (int i = -n; i <= n; i++) { float x = i * cell; c.drawLine(mid + x * 1.6f, hh, mid + x * sf, 0, p); }
            // lines across, coming toward you (one step's depth each turn of the drift)
            for (float z = 1f + STEP * (1f - phase); z < FAR; z += STEP) { float y = yAt(z, hh); c.drawLine(0, y, w, y, p); }
            c.drawLine(0, hh - p.getStrokeWidth() / 2, w, hh - p.getStrokeWidth() / 2, p);
        }
        void run(boolean on) {
            if (!on) { if (drift != null) drift.cancel(); drift = null; return; }
            if (drift != null) return;
            drift = ValueAnimator.ofFloat(0f, 1f);
            drift.setDuration(4000);
            drift.setRepeatCount(ValueAnimator.INFINITE);
            drift.setInterpolator(new LinearInterpolator());
            drift.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() { @Override public void onAnimationUpdate(ValueAnimator a) { phase = (Float) a.getAnimatedValue(); invalidate(); } });
            drift.start();
        }
    }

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
}
