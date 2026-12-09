package com.topshelf.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;

/**
 * A game's poster for Featured Home, drawn by TopShelf like a broadcast's matchup graphic (Chad picked it from
 * a sketch, 1.0.482: "A · Star players"). Two tall slanted panels on the right, one per team, each in the
 * team's colour with its official logo at the top and its star player (ESPN's cut-out photo, see
 * SportsData.stars) standing up from the bottom; a team with no player photo gets its logo huge and faint in
 * the panel instead. Where they meet, VS on a plate in the look's highlight (On Air's red), or once the game
 * is on the score, with the period (or FINAL) on a tab above it. The dark field on the left is where the
 * title sits. Made once per game and score and kept in the app's cache (a day), so it's as sharp as a photo.
 *
 * Away team on the left, home on the right, as a TV listing puts them.
 */
final class Matchup {
    private Matchup() { }

    static final int W = 1920, H = 1080;

    /** the picture's address ("file://…"), or "" (no teams to draw) — made on a worker thread */
    /** what the poster shows of the score: "" before the game, else "21-17|Q3" (a new picture when it changes) */
    static String scoreSig(SportsData.Ev e) {
        if (e == null || e.teams.size() != 2 || !(e.state.equals("in") || e.state.equals("post"))) return "";
        String per = e.state.equals("post") ? "FINAL" : (e.per.isEmpty() ? "LIVE" : e.per);
        return e.teams.get(0).score + "-" + e.teams.get(1).score + "|" + per;
    }
    static String make(SportsData.Ev e, String fanA, String fanB, File cacheDir) {
        if (e == null || e.teams.size() != 2) return "";
        SportsData.Team a = e.teams.get(0), b = e.teams.get(1);
        File dir = new File(cacheDir, "matchup");
        dir.mkdirs();
        String key = (e.lg + "-" + e.id + "-" + Integer.toHexString((fanA + "|" + fanB + "|" + a.logo + b.logo + "|" + scoreSig(e) + "|" + GlassPanel.look + "|v3").hashCode())).replaceAll("[^A-Za-z0-9_-]", "_");
        File out = new File(dir, key + ".jpg");
        if (out.exists() && System.currentTimeMillis() - out.lastModified() < 86400000L && out.length() > 20000) return "file://" + out.getAbsolutePath();
        tidy(dir);
        Bitmap artA = load(fanA, 1100), artB = load(fanB, 1100), logoA = load(a.logo, 520), logoB = load(b.logo, 520);
        Bitmap bm = null;
        try {
            bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            draw(new Canvas(bm), a, b, artA, artB, logoA, logoB, e.id.hashCode(), scoreSig(e));
            FileOutputStream fo = new FileOutputStream(out);
            try { bm.compress(Bitmap.CompressFormat.JPEG, 92, fo); } finally { fo.close(); }
            return "file://" + out.getAbsolutePath();
        } catch (Throwable t) {
            Diag.ev("matchup art: " + t);
            return "";
        } finally {
            for (Bitmap x : new Bitmap[] { bm, artA, artB, logoA, logoB }) if (x != null) x.recycle();
        }
    }

    private static void tidy(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        long old = System.currentTimeMillis() - 2 * 86400000L;
        for (File f : fs) if (f.lastModified() < old) f.delete();
    }
    private static Bitmap load(String u, int max) {
        if (u == null || !u.startsWith("http")) return null;
        try { byte[] d = HomeImages.http(u, null); return d == null ? null : HomeImages.decode(d, max, max); } catch (Throwable t) { return null; }
    }
    private static int col(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try { return Color.parseColor(hex.startsWith("#") ? hex : "#" + hex) | 0xFF000000; } catch (Exception x) { return fallback; }
    }
    private static int alpha(int c, float a) { return (c & 0x00FFFFFF) | (Math.round(Math.max(0, Math.min(1, a)) * 255) << 24); }
    /** a team colour that shows on black: very dark ones (navy, black) are lifted, keeping their hue */
    private static int lift(int c) {
        float[] hsv = new float[3]; Color.colorToHSV(c, hsv);
        if (hsv[2] < .42f) hsv[2] = .42f + hsv[2] * .3f;
        if (hsv[1] < .08f) { hsv[2] = Math.max(hsv[2], .55f); }
        return Color.HSVToColor(hsv);
    }

    private static void draw(Canvas c, SportsData.Team a, SportsData.Team b, Bitmap artA, Bitmap artB, Bitmap logoA, Bitmap logoB, int seed, String sig) {
        int ca = lift(col(a.color, 0xFF3A4A66)), cb = lift(col(b.color, 0xFF66403A));
        int ea = col(a.alt, 0xFFFFFFFF), eb = col(b.alt, 0xFFFFFFFF);
        if (Math.abs(lum(ea) - lum(ca)) < .25f) ea = 0xFFFFFFFF;
        if (Math.abs(lum(eb) - lum(cb)) < .25f) eb = 0xFFFFFFFF;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        // ---- the dark field, the two colours glowing in it, pinstripes
        c.drawColor(0xFF07080B);
        p.setShader(new RadialGradient(W * .18f, H * .28f, W * .62f, new int[] { alpha(ca, .42f), alpha(ca, .12f), 0 }, new float[] { 0, .5f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(new RadialGradient(W * 1.02f, H * .95f, W * .55f, new int[] { alpha(cb, .38f), alpha(cb, .1f), 0 }, new float[] { 0, .5f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
        stripes(c, new RectF(0, 0, W, H), Ui.WHITE_7, 26);
        // ---- the two panels: tall, slanted, meeting at a gap where the VS sits
        float slant = H * .2f, gap = W * .014f;
        float aL = W * .40f, aR = W * .685f, bL = aR + gap, bR = W + slant + 40;
        Path pa = slantRect(aL, aR, slant), pb = slantRect(bL, bR, slant);
        panel(c, pa, new RectF(aL, 0, aR + slant, H), artA, ca, ea, logoA, seed, a.nick.isEmpty() ? a.name : a.nick);
        panel(c, pb, new RectF(bL, 0, Math.min(bR, W + slant), H), artB, cb, eb, logoB, seed * 31 + 7, b.nick.isEmpty() ? b.name : b.nick);

        // ---- VS (or, once it's begun, the score), on a slanted black plate where the panels meet, with a white glow
        // (lower and smaller than at first: at half height it sat over the star player's face — Chad, 1.0.560)
        float vy = H * .76f, vx = aR + gap / 2 + slant * (1 - vy / H);
        Typeface ti = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC);
        Paint vp = new Paint(Paint.ANTI_ALIAS_FLAG); vp.setTypeface(ti); vp.setTextSize(H * .06f); vp.setTextAlign(Paint.Align.CENTER);
        String mid = "VS", per = "";
        if (!sig.isEmpty()) {
            int bar = sig.indexOf('|'); String sc = sig.substring(0, bar); per = sig.substring(bar + 1);
            int dash = sc.indexOf('-');
            mid = sc.substring(0, dash) + "  –  " + sc.substring(dash + 1);
            vp.setFontFeatureSettings("tnum");
        }
        float tw = vp.measureText(mid);
        Path plate = new Path();
        float pw = tw * .62f + H * .03f, ph = H * .05f, sk = ph * .45f;
        plate.moveTo(vx - pw + sk, vy - ph); plate.lineTo(vx + pw + sk, vy - ph); plate.lineTo(vx + pw - sk, vy + ph); plate.lineTo(vx - pw - sk, vy + ph); plate.close();
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG); glow.setColor(Ui.WHITE_40); glow.setMaskFilter(new BlurMaskFilter(H * .03f, BlurMaskFilter.Blur.NORMAL));
        c.drawPath(plate, glow);
        Paint pl = new Paint(Paint.ANTI_ALIAS_FLAG); pl.setColor(GlassPanel.airLike() ? (GlassPanel.airColor | 0xFF000000) : 0xFF07080B); c.drawPath(plate, pl);
        pl.setStyle(Paint.Style.STROKE); pl.setStrokeWidth(3); pl.setColor(Ui.WHITE_95); c.drawPath(plate, pl);
        vp.setColor(0xFFFFFFFF); vp.setShadowLayer(H * .012f, 0, 0, Ui.WHITE_75);
        c.drawText(mid, vx, vy + vp.getTextSize() * .36f, vp);
        if (!per.isEmpty()) {
            // the period (or FINAL) on a small tab above the plate: red while it's on
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG); tp.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD)); tp.setTextSize(H * .034f); tp.setLetterSpacing(.1f); tp.setTextAlign(Paint.Align.CENTER);
            String pt = per.toUpperCase(java.util.Locale.US);
            float pw2 = tp.measureText(pt) / 2 + H * .022f, py = vy - ph - H * .012f, th2 = H * .05f, sk2 = th2 * .45f, px = vx + sk + sk2 * .5f;
            Path tab = new Path();
            tab.moveTo(px - pw2 + sk2, py - th2); tab.lineTo(px + pw2 + sk2, py - th2); tab.lineTo(px + pw2, py); tab.lineTo(px - pw2, py); tab.close();
            Paint tf = new Paint(Paint.ANTI_ALIAS_FLAG); tf.setColor(pt.equals("FINAL") ? 0xFF2A2D33 : 0xFFE8412F);
            c.drawPath(tab, tf);
            tp.setColor(0xFFFFFFFF);
            c.drawText(pt, px + sk2 * .5f, py - th2 / 2 + tp.getTextSize() * .36f, tp);
        }

        // ---- grain and the vignette
        Paint gp = new Paint();
        Random g = new Random(seed ^ 0x5bd1e995);
        for (int i = 0; i < 70000; i++) {
            gp.setColor(g.nextBoolean() ? 0x0FFFFFFF : 0x14000000);
            float x = g.nextFloat() * W, y = g.nextFloat() * H;
            c.drawRect(x, y, x + 2, y + 2, gp);
        }
        Paint vg = new Paint();
        vg.setShader(new LinearGradient(0, H * .62f, 0, H, 0x00000000, 0x9E000000, Shader.TileMode.CLAMP)); c.drawRect(0, H * .62f, W, H, vg);
        vg.setShader(new LinearGradient(0, 0, 0, H * .2f, Ui.BLACK_45, 0x00000000, Shader.TileMode.CLAMP)); c.drawRect(0, 0, W, H * .2f, vg);
    }

    private static float lum(int c) { return (.2126f * ((c >> 16) & 255) + .7152f * ((c >> 8) & 255) + .0722f * (c & 255)) / 255f; }

    /** a panel from x0 to x1 at the bottom, leaning right by `slant` at the top */
    private static Path slantRect(float x0, float x1, float slant) {
        Path p = new Path();
        p.moveTo(x0 + slant, 0); p.lineTo(x1 + slant, 0); p.lineTo(x1, H); p.lineTo(x0, H); p.close();
        return p;
    }

    private static void stripes(Canvas c, RectF r, int color, float every) {
        // fine lines leaning the same way as the panels
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG); s.setColor(color); s.setStrokeWidth(1.6f);
        float lean = r.height() * .2f;
        for (float x = r.left - lean; x < r.right; x += every) c.drawLine(x, r.bottom, x + lean, r.top, s);
    }

    private static void panel(Canvas c, Path shape, RectF box, Bitmap star, int team, int edge, Bitmap logo, int seed, String name) {
        // the middle of the panel at a height (it leans right going up)
        float right = Math.min(box.right - H * .2f, W);
        c.save();
        c.clipPath(shape);
        // the team's colour, deep at the top and full at the foot
        Paint f = new Paint();
        f.setShader(new LinearGradient(0, 0, 0, H, darker(team, .42f), team, Shader.TileMode.CLAMP));
        c.drawRect(box, f);
        stripes(c, box, 0x0BFFFFFF, 14);
        if (star != null) {
            // the player, standing up from the bottom edge, centred in the panel, a soft shadow behind
            float sh = H * .66f, sw = sh * star.getWidth() / Math.max(1, star.getHeight());
            float cx = (box.left + right) / 2f + H * .2f * .2f;
            RectF d = new RectF(cx - sw / 2, H - sh, cx + sw / 2, H);
            Paint bp = new Paint(); bp.setMaskFilter(new BlurMaskFilter(Math.max(6f, star.getWidth() * .04f), BlurMaskFilter.Blur.NORMAL));
            int[] off = new int[2];
            Bitmap shadow = star.extractAlpha(bp, off);
            float k = d.width() / star.getWidth();
            Paint shp = new Paint(Paint.FILTER_BITMAP_FLAG); shp.setColor(Ui.BLACK_60);
            c.drawBitmap(shadow, null, new RectF(d.left + off[0] * k - H * .012f, d.top + off[1] * k, d.left + (off[0] + shadow.getWidth()) * k - H * .012f, d.top + (off[1] + shadow.getHeight()) * k), shp);
            shadow.recycle();
            c.drawBitmap(star, null, d, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            // the cut at the shoulders fades into the team colour
            Paint foot = new Paint();
            foot.setShader(new LinearGradient(0, H * .86f, 0, H, alpha(darker(team, .7f), 0), alpha(darker(team, .7f), .85f), Shader.TileMode.CLAMP));
            c.drawRect(box.left, H * .86f, box.right, H, foot);
        } else if (logo != null) {
            // no player photo: the logo huge and faint, cropped by the panel
            Paint q = new Paint(Paint.FILTER_BITMAP_FLAG); q.setAlpha(46);
            float sz = H * .9f, ww = sz * logo.getWidth() / Math.max(1, logo.getHeight());
            c.drawBitmap(logo, null, new RectF(box.centerX() - ww / 2 + H * .06f, H * .22f, box.centerX() + ww / 2 + H * .06f, H * .22f + sz), q);
        }
        // a shade from the top for the logo to sit on
        Paint top = new Paint(); top.setShader(new LinearGradient(0, 0, 0, H * .38f, Ui.BLACK_45, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(box, top);
        c.restore();

        // the lit edge, in the team's second colour
        Paint ed = new Paint(Paint.ANTI_ALIAS_FLAG); ed.setStyle(Paint.Style.STROKE); ed.setStrokeWidth(5); ed.setColor(edge);
        c.drawPath(shape, ed);

        // the logo at the top of the panel, with a soft shadow
        if (logo != null) {
            float sz = H * .17f, ww = sz * logo.getWidth() / Math.max(1, logo.getHeight());
            if (ww > box.width() * .45f) { sz *= box.width() * .45f / ww; ww = box.width() * .45f; }
            // (below Home's top bar and clear of the screen's right edge and clock since 1.0.582: at .15 high the
            //  logos sat under the bar, and the right-hand one ran off the edge under the clock)
            sz *= .88f; ww *= .88f;
            float cy = H * .245f;
            float cx = (box.left + right) / 2f + H * .2f * (1 - cy / H);
            cx = Math.min(cx, W * .93f - ww / 2);
            RectF d = new RectF(cx - ww / 2, cy - sz / 2, cx + ww / 2, cy + sz / 2);
            Paint bp = new Paint(); bp.setMaskFilter(new BlurMaskFilter(Math.max(4f, logo.getWidth() * .05f), BlurMaskFilter.Blur.NORMAL));
            int[] off = new int[2];
            Bitmap sh = logo.extractAlpha(bp, off);
            float k = d.width() / logo.getWidth();
            RectF ds = new RectF(d.left + off[0] * k, d.top + off[1] * k + H * .01f, d.left + (off[0] + sh.getWidth()) * k, d.top + (off[1] + sh.getHeight()) * k + H * .01f);
            Paint shp = new Paint(Paint.FILTER_BITMAP_FLAG); shp.setColor(Ui.BLACK_85);
            c.drawBitmap(sh, null, ds, shp);
            sh.recycle();
            c.drawBitmap(logo, null, d, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        }
    }
    private static int darker(int c, float k) {
        float[] hsv = new float[3]; Color.colorToHSV(c, hsv); hsv[2] *= k; return Color.HSVToColor(hsv);
    }
}
