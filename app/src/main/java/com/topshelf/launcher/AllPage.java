package com.topshelf.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "View all" on the TV (1.0.588): every title in a row, in one of four layouts Chad picked from the sketches
 * (Settings › Movies & TV › View all layout, `S.allLook`):
 *  - wall   (A) eight posters across, the most on screen; the title you're on named in a bar along the foot
 *  - split  (B) five across on the left, a panel on the right with its picture, name, details and description
 *  - hero   (C) its picture and details across the top, eight across straight under it, a bar showing how far down
 *  - wide   (D) four landscape pictures across, each named underneath
 * Drawn on one canvas (pictures fetched once and kept in the picture cache); more arrive as you near the end
 * (NativeVod.gridMore). A phone keeps the rows version (NativeVod.gridRows): it slides under a finger.
 */
final class AllPage extends View {
    private final NativeHome h;
    private final NativeVod vod;
    private final float R;
    private String title = "";
    private List<JSONObject> items = new ArrayList<>();
    private int sel;
    private float scroll = -1;            // the first row shown (rows; gliding to where it should be)
    private final Set<String> asked = new HashSet<>(), failed = new HashSet<>();
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    // (pictures have a paint of their own: drawn with `p`, they took the see-through colour of whatever was drawn just
    //  before — every poster after the first came out dim, and the backdrop's fades were too faint: glitch, 1.0.588)
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();

    AllPage(NativeHome host, NativeVod v) {
        super(host.getContext());
        h = host; vod = v; R = host.R;
        setVisibility(GONE);
    }

    // ------------------------------------------------------------------ what's shown

    private String look() {
        String s = h.S.optString("allLook", "wall");
        return s.equals("split") || s.equals("hero") || s.equals("wide") ? s : "wall";
    }
    void open(String t, List<JSONObject> l, int at) {
        title = t == null ? "" : t; items = l; sel = Math.max(0, Math.min(at, l.size() - 1)); scroll = -1;
        setVisibility(VISIBLE);
        invalidate();
    }
    void close() { setVisibility(GONE); mine.evictAll(); lastBack = null; asked.clear(); }
    /** more titles came (the list is NativeVod's own) */
    void grew() { invalidate(); }
    JSONObject cur() { return sel >= 0 && sel < items.size() ? items.get(sel) : null; }
    int at() { return sel; }

    private boolean neon() { return GlassPanel.neon(); }
    private int ground() { return neon() ? 0xFF0B0716 : 0xFF0E0F13; }
    private int hi() { return neon() ? GlassPanel.NEON_MAGENTA : Ui.WHITE_95; }
    private int ring() { return neon() ? GlassPanel.NEON_CYAN : Ui.WHITE_95; }
    private int soft() { return neon() ? 0xFFD8CFF0 : Ui.WHITE_75; }
    private int hint() { return neon() ? 0xCC19E6FF : Ui.WHITE_60; }
    private Typeface face() { return neon() ? h.fDisp : h.fSemi; }
    private Typeface mono() { return neon() ? h.fMono : h.fMed; }

    // ------------------------------------------------------------------ the shapes of each layout (rem)

    private static final float PAD = 5;
    private int cols() { String l = look(); return l.equals("split") ? 5 : l.equals("wide") ? 4 : 8; }
    private float gridL() { return PAD; }
    private float gridW() { String l = look(); return l.equals("split") ? 69 - PAD : l.equals("hero") ? h.SW - 2 * PAD - 3 : h.SW - 2 * PAD; }
    private float gap() { return look().equals("wide") ? 2f : 1.6f; }
    private float cardW() { return (gridW() - (cols() - 1) * gap()) / cols(); }
    private float cardH() { return look().equals("wide") ? cardW() * 9f / 16f : cardW() * 1.5f; }
    private float pitchY() { return cardH() + (look().equals("wide") ? 6.4f : 1.9f); }
    private float gridT() { String l = look(); return l.equals("hero") ? 34f : l.equals("split") ? 10f : 11f; }
    /** the first row to show for the row you're on */
    private int firstFor(int row) { return look().equals("hero") ? row : Math.max(0, row - 1); }
    private int rows() { return (items.size() + cols() - 1) / cols(); }

    // ------------------------------------------------------------------ keys (false: not here — the caller leaves the page that way)

    boolean move(char d) {
        int n = items.size(), c = cols();
        if (n == 0) return d != 'u' && d != 'l';
        int was = sel;
        if (d == 'r') { if (sel < n - 1) sel++; }
        else if (d == 'l') { if (sel == 0) return false; sel--; }
        else if (d == 'd') { if (sel + c < n) sel += c; else if (sel / c < (n - 1) / c) sel = n - 1; }
        else if (d == 'u') { if (sel - c < 0) return false; sel -= c; }
        if (sel >= n - 2 * c) vod.gridMore();
        if (sel != was) invalidate();
        return true;
    }

    // ------------------------------------------------------------------ pictures

    /* View all keeps its own pictures (made at the card's size, about 0.15 MB a poster) while it's open: in the
       shared picture cache they were pushed out by backdrops and trailers' pictures, so a poster scrolled off and back
       was fetched again and "reloaded" (Chad, 1.0.592). Let go when the page closes. */
    private final android.util.LruCache<String, Bitmap> mine = new android.util.LruCache<String, Bitmap>(40 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private Bitmap pic(final String url, final int w, final int hh) {
        if (url == null || url.isEmpty() || w <= 0 || hh <= 0) return null;
        final String k = "all:" + w + "x" + hh + ":" + url;
        Bitmap b = mine.get(k);
        if (b != null && !b.isRecycled()) return b;
        b = h.imgs.cached(k);
        if (b != null && !b.isRecycled()) { mine.put(k, b); return b; }
        if (failed.contains(k) || !asked.add(k)) return null;
        h.imgs.make(k, new HomeImages.Maker() { @Override public Bitmap make() throws Exception {
            byte[] d = HomeImages.http(url, null);
            if (d == null || d.length == 0) return null;
            Bitmap src = HomeImages.decode(d, w, hh);
            if (src == null) return null;
            // (no bigger than it's drawn: it covers the card)
            float s = Math.max((float) w / src.getWidth(), (float) hh / src.getHeight());
            if (s >= 1f) return src;
            Bitmap o = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * s)), Math.max(1, Math.round(src.getHeight() * s)), true);
            if (o != src) src.recycle();
            return o;
        } }, new HomeImages.Done() { @Override public void done(Bitmap bm) {
            asked.remove(k);
            if (bm == null) failed.add(k); else { mine.put(k, bm); invalidate(); }
        } });
        return null;
    }
    /* the picture for the title you're on: the one before stays until it's ready (no blank flash), and the titles
       around it are fetched ahead so moving on finds theirs ready */
    private Bitmap lastBack;
    private Bitmap backdrop(JSONObject f, int w, int hh) {
        Bitmap b = pic(back(f), w, hh);
        if (b != null) lastBack = b;
        int c = cols();
        for (int d : new int[] { 1, -1, c, -c }) { int i = sel + d; if (i >= 0 && i < items.size()) pic(back(items.get(i)), w, hh); }
        return b != null ? b : lastBack != null && !lastBack.isRecycled() ? lastBack : null;
    }
    private String back(JSONObject m) { String b = m.optString("background"); return b.isEmpty() ? m.optString("poster") : b; }

    // ------------------------------------------------------------------ drawing

    private void shape(RectF r, float cut) {
        path.reset();
        if (neon()) {
            path.moveTo(r.left + cut, r.top); path.lineTo(r.right, r.top); path.lineTo(r.right, r.bottom - cut);
            path.lineTo(r.right - cut, r.bottom); path.lineTo(r.left, r.bottom); path.lineTo(r.left, r.top + cut); path.close();
        } else path.addRoundRect(r, cut * .8f, cut * .8f, Path.Direction.CW);
    }
    /** a picture in its card (cut corners in Neon Grid, rounded otherwise), the plain card while it comes */
    private void card(Canvas c, RectF r, Bitmap b, int tone) {
        float cut = Math.min(r.width(), r.height()) * .08f;
        shape(r, cut);
        c.save(); c.clipPath(path);
        if (b == null) { c.drawColor(tone); }
        else {
            // (filled: the picture's middle, cut to the card's shape)
            float s = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
            float w = b.getWidth() * s, hh = b.getHeight() * s;
            c.drawBitmap(b, null, new RectF(r.centerX() - w / 2, r.centerY() - hh / 2, r.centerX() + w / 2, r.centerY() + hh / 2), bp);
        }
        c.restore();
        if (neon()) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, .08f * R)); p.setColor(0x3819E6FF); c.drawPath(path, p); p.setStyle(Paint.Style.FILL); }
    }
    private void focusRing(Canvas c, RectF r) {
        float g = .35f * R;
        RectF o = new RectF(r.left - g, r.top - g, r.right + g, r.bottom + g);
        shape(o, Math.min(o.width(), o.height()) * .08f);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.26f * R); p.setColor(ring());
        c.drawPath(path, p);
        if (neon()) { p.setStrokeWidth(.9f * R); p.setColor(0x33FF2E97); c.drawPath(path, p); }
        p.setStyle(Paint.Style.FILL);
    }
    private float text(Canvas c, String s, Typeface tf, float size, int col, float x, float y, float maxW, Paint.Align a, float spacing) {
        tp.setTypeface(tf); tp.setTextSize(size * R); tp.setColor(col); tp.setTextAlign(a); tp.setLetterSpacing(spacing);
        String t = maxW > 0 ? TextUtils.ellipsize(s, tp, maxW * R, TextUtils.TruncateAt.END).toString() : s;
        c.drawText(t, x * R, y * R, tp);
        float w = tp.measureText(t) / R;
        tp.setLetterSpacing(0); tp.setTextAlign(Paint.Align.LEFT);
        return w;
    }
    /** words wrapped to a width, at most `lines` lines; how tall (rem) */
    private float wrap(Canvas c, String s, float size, int col, float x, float y, float w, int lines) {
        if (s.isEmpty()) return 0;
        tp.setTypeface(h.fReg); tp.setTextSize(size * R); tp.setColor(col); tp.setLetterSpacing(0);
        StaticLayout sl = StaticLayout.Builder.obtain(s, 0, s.length(), tp, Math.max(1, (int) (w * R))).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, 1.25f).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build();
        c.save(); c.translate(x * R, y * R); sl.draw(c); c.restore();
        return sl.getHeight() / R;
    }
    private String meta(JSONObject m) {
        List<String> parts = new ArrayList<>();
        String y = m.optString("year", m.optString("releaseInfo")); if (!y.isEmpty()) parts.add(y.length() > 9 ? y.substring(0, 9) : y);
        JSONArray g = m.optJSONArray("genres");
        if (g != null && g.length() > 0) { StringBuilder b = new StringBuilder(); for (int i = 0; i < Math.min(2, g.length()); i++) { if (b.length() > 0) b.append(" · "); b.append(g.optString(i)); } parts.add(b.toString()); }
        if (!m.optString("runtime").isEmpty()) parts.add(m.optString("runtime"));
        if (!m.optString("rating").isEmpty()) parts.add("★ " + m.optString("rating"));
        String s = TextUtils.join(neon() ? "  //  " : "  ·  ", parts);
        return neon() ? s.toUpperCase(Locale.US) : s;
    }
    private String name(JSONObject m) { return neon() ? m.optString("name").toUpperCase(Locale.US) : m.optString("name"); }
    private static final int[] TONES = { 0xFF2A1A3C, 0xFF1A2438, 0xFF361C28, 0xFF1C302C, 0xFF2E2A1A, 0xFF221E3C };

    private void heading(Canvas c, float x, float y, float size, float maxW) {
        float dx = x;
        if (neon()) { p.setColor(GlassPanel.NEON_MAGENTA); c.drawRect(x * R, (y - size * .42f) * R, (x + 1.6f) * R, (y - size * .42f + .32f) * R, p); dx = x + 2.4f; }
        text(c, neon() ? title.toUpperCase(Locale.US) : title, face(), size, Ui.WHITE_95, dx, y, maxW, Paint.Align.LEFT, neon() ? .08f : 0);
    }
    private String count() { return items.size() + (vod.allMore() ? "+" : "") + (items.size() == 1 ? " title" : " titles"); }
    private String where() { return (neon() ? "ROW " : "Row ") + (sel / cols() + 1) + " / " + Math.max(1, rows()); }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(ground());
        if (items.isEmpty()) { text(c, "Nothing here yet", h.fMed, 1.8f, soft(), PAD, 14, 0, Paint.Align.LEFT, 0); return; }
        String l = look();
        int cl = cols();
        float cw = cardW(), ch = cardH(), gx = gap(), py = pitchY(), top = gridT();
        // the rows glide to where the one you're on should be
        float want = firstFor(sel / cl);
        if (scroll < 0) scroll = want;
        if (Math.abs(scroll - want) > .01f && !GlassPanel.calm) { scroll += (want - scroll) * .28f; postInvalidateOnAnimation(); } else scroll = want;
        JSONObject f = cur();

        // ---- what sits around the grid
        float clipTop = top - 1.2f, clipBottom = h.SH;
        if (l.equals("wall")) clipBottom = h.SH - 9.5f;
        if (l.equals("hero")) {
            // its picture across the top right, fading into the ground at its left and foot
            RectF bk = new RectF(40 * R, 0, h.SW * R, 37 * R);
            Bitmap b = backdrop(f, (int) bk.width() / 2, (int) bk.height() / 2);
            if (b != null) {
                float s = Math.max(bk.width() / b.getWidth(), bk.height() / b.getHeight());
                c.save(); c.clipRect(bk);
                c.drawBitmap(b, null, new RectF(bk.centerX() - b.getWidth() * s / 2, bk.centerY() - b.getHeight() * s / 2, bk.centerX() + b.getWidth() * s / 2, bk.centerY() + b.getHeight() * s / 2), bp);
                c.restore();
            }
            int g0 = ground(), g1 = ground() & 0x00FFFFFF;
            p.setColor(0xFFFFFFFF); p.setShader(new LinearGradient(bk.left, 0, bk.left + 38 * R, 0, g0, g1, Shader.TileMode.CLAMP)); c.drawRect(bk, p);
            p.setColor(0xFFFFFFFF); p.setShader(new LinearGradient(0, bk.bottom - 14 * R, 0, bk.bottom, g1, g0, Shader.TileMode.CLAMP)); c.drawRect(bk, p);
            p.setShader(null);
            text(c, (neon() ? title.toUpperCase(Locale.US) : title) + "  ·  " + count(), mono(), 1.5f, neon() ? 0xFF8EF2FF : Ui.WHITE_60, PAD, 9f, 60, Paint.Align.LEFT, neon() ? .06f : 0);
            text(c, name(f), face(), 4f, hi(), PAD, 15.6f, 58, Paint.Align.LEFT, neon() ? .05f : 0);
            text(c, meta(f), mono(), 1.5f, soft(), PAD, 19f, 58, Paint.Align.LEFT, 0);
            wrap(c, f.optString("desc"), 1.7f, Ui.WHITE_85, PAD, 20.8f, 52, 3);
            text(c, where(), mono(), 1.4f, Ui.WHITE_60, h.SW - PAD, top - 2.2f, 0, Paint.Align.RIGHT, 0);
            // how far down: a rail at the right
            float rl = h.SW - PAD + 1.4f, rt = top, rb = h.SH - 2;
            p.setColor(neon() ? 0x2E19E6FF : 0x26FFFFFF); c.drawRect(rl * R, rt * R, (rl + .4f) * R, rb * R, p);
            float frac = rows() <= 1 ? 0 : (sel / cl) / (float) (rows() - 1), th = Math.max(3f, (rb - rt) / Math.max(1, rows()));
            p.setColor(ring()); float ty = rt + frac * (rb - rt - th); c.drawRect(rl * R, ty * R, (rl + .4f) * R, (ty + th) * R, p);
        } else {
            heading(c, PAD, l.equals("split") ? 6.6f : 7.4f, l.equals("split") ? 2.6f : 3f, l.equals("split") ? 36 : 62);
            float right = l.equals("split") ? 69f : h.SW - PAD;
            text(c, count() + "   " + where(), mono(), 1.5f, neon() ? 0xFFC9BEE6 : Ui.WHITE_60, right, l.equals("split") ? 6.4f : 7.2f, 0, Paint.Align.RIGHT, 0);
        }

        // ---- the grid
        c.save(); c.clipRect(0, clipTop * R, l.equals("split") ? 72f * R : h.SW * R, clipBottom * R);
        int r0 = Math.max(0, (int) Math.floor(scroll)), r1 = Math.min(rows() - 1, r0 + (int) Math.ceil((clipBottom - top) / py) + 1);
        RectF fr = null;
        for (int row = r0; row <= r1; row++) {
            float y = top + (row - scroll) * py;
            for (int k = 0; k < cl; k++) {
                int i = row * cl + k;
                if (i >= items.size()) break;
                JSONObject m = items.get(i);
                RectF r = new RectF((gridL() + k * (cw + gx)) * R, y * R, (gridL() + k * (cw + gx) + cw) * R, (y + ch) * R);
                // (the picture asked for at the card's own size, before the one you're on grows: asked for at the grown
                //  size it was a second picture, so each card "loaded again" the first time you landed on it)
                int pw = (int) r.width(), ph = (int) r.height();
                if (i == sel) { float s = .04f; r.inset(-r.width() * s / 2, -r.height() * s / 2); fr = r; }
                Bitmap b = l.equals("wide") ? pic(back(m), pw, ph) : pic(vod.posterUrl(m), pw, ph);
                card(c, r, b, TONES[i % TONES.length]);
                if (b == null) {
                    // (no picture yet: its name on the card)
                    tp.setTypeface(h.fSemi); tp.setTextSize(1.3f * R); tp.setColor(Ui.WHITE_75);
                    c.drawText(TextUtils.ellipsize(m.optString("name"), tp, r.width() - 1.6f * R, TextUtils.TruncateAt.END).toString(), r.left + .8f * R, r.bottom - .9f * R, tp);
                }
                if (Progress.finished(getContext(), m)) SeenMark.draw(c, r.left, r.top, r.right, r.bottom, R);
                if (l.equals("wide")) {
                    text(c, m.optString("name"), h.fSemi, 1.8f, i == sel ? hi() : Ui.WHITE_95, r.left / R, y + ch + 2.6f, cw, Paint.Align.LEFT, 0);
                    String sub = meta(m);
                    text(c, sub, mono(), 1.3f, neon() ? 0xFFB9AED6 : Ui.WHITE_50, r.left / R, y + ch + 4.6f, cw, Paint.Align.LEFT, 0);
                }
            }
        }
        if (fr != null) focusRing(c, fr);
        c.restore();

        // ---- after the grid
        if (l.equals("wall")) {
            float bt = h.SH - 9.5f;
            p.setColor(neon() ? 0xFF120A24 : 0xFF17181E); c.drawRect(0, bt * R, h.SW * R, h.SH * R, p);
            p.setColor(neon() ? 0x5919E6FF : 0x26FFFFFF); c.drawRect(0, bt * R, h.SW * R, bt * R + Math.max(1, .1f * R), p);
            text(c, name(f), face(), 2.6f, hi(), PAD, bt + 4f, 70, Paint.Align.LEFT, neon() ? .05f : 0);
            text(c, meta(f), mono(), 1.5f, soft(), PAD, bt + 6.8f, 70, Paint.Align.LEFT, 0);
            keys(c, h.SW - PAD, bt + 5.4f, Paint.Align.RIGHT);
        } else if (l.equals("split")) {
            float x0 = 72f;
            p.setColor(neon() ? 0xFF120A24 : 0xFF17181E); c.drawRect(x0 * R, 0, h.SW * R, h.SH * R, p);
            p.setColor(neon() ? 0x5919E6FF : 0x26FFFFFF); c.drawRect(x0 * R, 0, x0 * R + Math.max(1, .1f * R), h.SH * R, p);
            RectF bk = new RectF(x0 * R + 1, 0, h.SW * R, 27 * R);
            Bitmap b = backdrop(f, (int) bk.width(), (int) bk.height());
            if (b != null) {
                float s = Math.max(bk.width() / b.getWidth(), bk.height() / b.getHeight());
                c.save(); c.clipRect(bk);
                c.drawBitmap(b, null, new RectF(bk.centerX() - b.getWidth() * s / 2, bk.centerY() - b.getHeight() * s / 2, bk.centerX() + b.getWidth() * s / 2, bk.centerY() + b.getHeight() * s / 2), bp);
                c.restore();
            }
            int g0 = neon() ? 0xFF120A24 : 0xFF17181E;
            p.setColor(0xFFFFFFFF); p.setShader(new LinearGradient(0, bk.bottom - 9 * R, 0, bk.bottom, g0 & 0x00FFFFFF, g0, Shader.TileMode.CLAMP)); c.drawRect(bk, p); p.setShader(null);
            float tx = x0 + 3.2f, tw = h.SW - tx - 3.2f;
            text(c, name(f), face(), 3f, hi(), tx, 31.5f, tw, Paint.Align.LEFT, neon() ? .05f : 0);
            text(c, meta(f), mono(), 1.5f, soft(), tx, 34.6f, tw, Paint.Align.LEFT, 0);
            wrap(c, f.optString("desc"), 1.7f, Ui.WHITE_85, tx, 36.6f, tw, 6);
            keys(c, tx, h.SH - 3f, Paint.Align.LEFT);
        } else if (l.equals("wide")) {
            // (the one you're on is named under its picture; the keys at the foot)
        }
    }
    private void keys(Canvas c, float x, float y, Paint.Align a) {
        String s = neon() ? "[OK] open    [HOLD OK] more    [BACK] back" : "OK · Open   ·   Hold OK · More   ·   Back";
        text(c, s, mono(), 1.4f, hint(), x, y, 0, a, 0);
    }
}
