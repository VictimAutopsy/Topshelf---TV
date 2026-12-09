package com.topshelf.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * All apps on the TV (Chad picked "A · Lineup" from a sketch, 1.0.484): a full-screen page in place of the drawer
 * that slid up from the foot. Across the top the look's tag (On Air's red bar) "ALL APPS" with the count, and the
 * order to show them in: Your order · A–Z · Most used (kept). Under it RECENT: the five apps opened last, in
 * bigger banners; then EVERY APP, six across in smaller banners with their names under them (Settings last). The
 * one you're on grows and has a bar of the look's highlight under it.
 *
 * Remote: ▲▼◀▶ between them (▲ from the top row goes to the order switch, ▲ again closes the page, as Back does;
 * ◀ off the left edge is the side menu), OK opens the app (on the switch: shows them that way), holding OK is the
 * app's menu (Move, Move to front, Change icon, App info, Hide). Move picks the app up (in Your order: chosen from
 * another order, it switches to Your order first): the others slide out of its way as it moves, OK puts it down
 * there, Back puts it back where it was (before, Back kept the move too).
 *
 * The apps themselves, their order, art and menus stay NativeHome's: it hands its list over (setItems) after
 * every change, and this page only shows them and passes moves back (NativeHome.appsOrder).
 */
final class AppsPage extends FrameLayout {
    private final NativeHome h;
    private final float R;
    private final Typeface heavy;

    // ---- sizes (rem): the recent row's banners at the usual size, the rest smaller, six across
    private static final float MX = 6f, BODY_TOP = 8.4f, RK = 1f, GK = .842f, RGAP = 2.4f, GGAP = 2f;
    private static final int GCOLS = 6, RMAX = 5;
    private static final float RW = 19.4f * RK, RH = RW * 9f / 16f, GW = 19.4f * GK, GH = GW * 9f / 16f;
    private static final float RBLOCK = 2.4f + RH + 4.4f, GPITCH = GH + 4.6f;

    private static final String[] SORTS = { "order", "az", "used" };
    private static final String[] SORT_NAMES = { "Your order", "A–Z", "Most used" };

    private final TextView tag, count, recLabel, allLabel, hint;
    private final TextView[] chips = new TextView[3];
    private final FrameLayout clip, body, fore;
    private final View ground;
    private final View mark;

    private final List<NativeHome.App> all = new ArrayList<>();        // in your order, Settings last
    private final List<NativeHome.App> grid = new ArrayList<>(), recent = new ArrayList<>();
    private final Map<String, TileView> gTiles = new HashMap<>(), rTiles = new HashMap<>();

    private int zone = 2, sel = 0, chipSel = 0;          // zone: 0 the order switch, 1 recent, 2 every app
    private String sort;
    private boolean moving;
    private int moveFrom;
    private float scroll;

    AppsPage(NativeHome home) {
        super(home.getContext());
        h = home;
        R = h.R;
        heavy = Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.SANS_SERIF, 800, false) : Typeface.DEFAULT_BOLD;
        sort = h.prefs.getString("ui.appsSort", "order");
        setClipChildren(false);
        // the dark ground and what's on it, apart, so they can come in one after the other (show / hide)
        ground = new View(getContext());
        ground.setBackgroundColor(GlassPanel.neon() ? 0xF507050F : 0xF5090A0D);      // (Neon Grid: violet-black)
        addView(ground, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        fore = new FrameLayout(getContext());
        fore.setClipChildren(false);
        addView(fore, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // the page: below the fixed head the rest slides up as you go down
        clip = new FrameLayout(getContext());
        clip.setClipChildren(true);
        fore.addView(clip, h.at(0, BODY_TOP, h.px(h.SW), h.px(h.SH - BODY_TOP)));
        body = new FrameLayout(getContext());
        body.setClipChildren(false);
        clip.addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        recLabel = label("RECENT");
        body.addView(recLabel, h.at(MX, .2f, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        allLabel = label("EVERY APP");
        body.addView(allLabel, h.at(MX, .2f, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        hint = h.text(GlassPanel.neon() ? h.fMono : h.fMed, Ui.TEXT_S, GlassPanel.neon() ? 0xCC19E6FF : Ui.WHITE_60);
        hint.setGravity(Gravity.END);
        body.addView(hint, h.at(h.SW - MX - 60, .2f, h.px(60), LayoutParams.WRAP_CONTENT));
        mark = new View(getContext());
        body.addView(mark, new LayoutParams(h.px(RW), Math.max(3, h.px(.38f))));

        // the head: the tag, the count, the order switch
        LinearLayout left = new LinearLayout(getContext());
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        tag = h.text(heavy, 1.6f, Color.WHITE);
        tag.setText("ALL APPS");
        tag.setLetterSpacing(.08f);
        left.addView(tag, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        count = h.text(GlassPanel.neon() ? h.fMono : h.fSemi, Ui.TEXT_L, Ui.WHITE_75);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); cl.leftMargin = h.px(1.4f);
        left.addView(count, cl);
        if (GlassPanel.neon()) {      // (Neon Grid: the terminal line beside the count, and the scan bar over the page)
            tag.setTypeface(h.fDisp);
            TextView pr = h.text(h.fMono, Ui.TEXT_M, Color.WHITE);
            pr.setText(NeonHome.prompt("~/apps", "ls --all"));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); pl.leftMargin = h.px(2.4f);
            left.addView(pr, pl);
            scan = new NeonHome.ScanBar(getContext());
        }
        fore.addView(left, h.at(MX, 3.2f, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        LinearLayout right = new LinearLayout(getContext());
        right.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            TextView c = h.text(GlassPanel.neon() ? h.fMono : heavy, Ui.TEXT_M, Color.WHITE);
            c.setText(SORT_NAMES[i].toUpperCase(Locale.US));
            c.setLetterSpacing(.06f);
            c.setPadding(h.px(1.3f), h.px(.6f), h.px(1.3f), h.px(.6f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = h.px(.6f);
            right.addView(c, lp);
            chips[i] = c;
        }
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.TOP);
        rl.rightMargin = h.px(MX); rl.topMargin = h.px(3.3f);
        fore.addView(right, rl);
    }

    private TextView label(String s) {
        TextView t = h.text(GlassPanel.neon() ? h.fSemi : heavy, Ui.TEXT_S, Ui.WHITE_75);
        t.setText(s); t.setLetterSpacing(.14f);
        if (GlassPanel.neon()) {      // (Neon Grid: "— EVERY APP  ~/apps/every-app", a magenta dash, the folder in mono cyan)
            t.setText(NeonHome.heading(s, "~/apps", h.fMono)); t.setTextColor(Color.WHITE);
            android.graphics.drawable.ColorDrawable dash = new android.graphics.drawable.ColorDrawable(GlassPanel.NEON_MAGENTA);
            dash.setBounds(0, 0, h.px(1.2f), h.px(.26f));
            t.setCompoundDrawables(dash, null, null, null); t.setCompoundDrawablePadding(h.px(.7f));
        }
        return t;
    }

    // ================================================================== the apps

    /** NativeHome's list changed (start, an app added or hidden, a new order, a new icon): shown again */
    void setItems(List<NativeHome.App> items) {
        NativeHome.App was = current();
        all.clear(); all.addAll(items);
        Set<String> keep = new HashSet<>();
        for (NativeHome.App a : all) keep.add(a.id);
        drop(gTiles, keep); drop(rTiles, keep);
        for (NativeHome.App a : all) {
            TileView t = tile(gTiles, a, GK);
            h.tileArt(a, t);
        }
        regroup();
        if (was != null && zone == 2) { int i = indexOf(grid, was.id); if (i >= 0) sel = i; }
        if (was != null && zone == 1) { int i = indexOf(recent, was.id); if (i >= 0) sel = i; }
        clampSel();
        layoutAll(false);
    }
    private void drop(Map<String, TileView> m, Set<String> keep) {
        for (String id : new ArrayList<>(m.keySet())) if (!keep.contains(id)) { TileView t = m.remove(id); body.removeView(t); }
    }
    private TileView tile(Map<String, TileView> m, NativeHome.App a, float k) {
        TileView t = m.get(a.id);
        if (t == null) {
            t = new TileView(getContext(), R * k, h.fMed);
            t.setLabelRest(.72f);
            t.setRestShadow(false);           // (flat on the page: only the one you're on lifts)
            m.put(a.id, t);
            body.addView(t, body.indexOfChild(mark), new LayoutParams(h.px(19.4f * k), h.px(19.4f * k * 9f / 16f + 4 * k)));
        }
        t.setLabel(a.label);
        return t;
    }
    /** the order you asked for, Settings last; the recent row from what you opened last */
    private void regroup() {
        grid.clear();
        NativeHome.App gear = null;
        for (NativeHome.App a : all) { if (a.special) gear = a; else grid.add(a); }
        final JSONObject used = h.appsUsed();
        if (sort.equals("az")) Collections.sort(grid, new Comparator<NativeHome.App>() { @Override public int compare(NativeHome.App p, NativeHome.App q) { return p.label.compareToIgnoreCase(q.label); } });
        else if (sort.equals("used")) Collections.sort(grid, new Comparator<NativeHome.App>() { @Override public int compare(NativeHome.App p, NativeHome.App q) {
            JSONObject a = used.optJSONObject(p.id), b = used.optJSONObject(q.id);
            int d = (b == null ? 0 : b.optInt("n")) - (a == null ? 0 : a.optInt("n"));
            if (d != 0) return d;
            long e = (b == null ? 0 : b.optLong("t")) - (a == null ? 0 : a.optLong("t"));
            return e != 0 ? (e > 0 ? 1 : -1) : p.label.compareToIgnoreCase(q.label);
        } });
        if (gear != null) grid.add(gear);
        recent.clear();
        List<NativeHome.App> r = new ArrayList<>();
        for (NativeHome.App a : all) if (!a.special && used.optJSONObject(a.id) != null && used.optJSONObject(a.id).optLong("t") > 0) r.add(a);
        Collections.sort(r, new Comparator<NativeHome.App>() { @Override public int compare(NativeHome.App p, NativeHome.App q) {
            long d = used.optJSONObject(q.id).optLong("t") - used.optJSONObject(p.id).optLong("t"); return d > 0 ? 1 : d < 0 ? -1 : 0;
        } });
        for (int i = 0; i < Math.min(RMAX, r.size()); i++) recent.add(r.get(i));
        Set<String> rk = new HashSet<>();
        for (NativeHome.App a : recent) { rk.add(a.id); h.tileArt(a, tile(rTiles, a, RK)); }
        drop(rTiles, rk);
    }
    private static int indexOf(List<NativeHome.App> l, String id) { for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i; return -1; }
    private NativeHome.App current() {
        if (zone == 1 && sel < recent.size()) return recent.get(sel);
        if (zone == 2 && sel < grid.size()) return grid.get(sel);
        return null;
    }
    private TileView currentTile() {
        NativeHome.App a = current();
        return a == null ? null : (zone == 1 ? rTiles : gTiles).get(a.id);
    }
    private void clampSel() {
        if (zone == 1 && recent.isEmpty()) { zone = 2; sel = 0; }
        if (zone == 1) sel = Math.max(0, Math.min(sel, recent.size() - 1));
        if (zone == 2) sel = Math.max(0, Math.min(sel, grid.size() - 1));
    }

    // ================================================================== layout

    private float gridTop() { return recent.isEmpty() ? 2.4f : RBLOCK + 2.4f; }
    private float gx(int i) { return MX + (i % GCOLS) * (GW + GGAP); }
    private float gy(int i) { return gridTop() + (i / GCOLS) * GPITCH; }
    private float rx(int i) { return MX + i * (RW + RGAP); }
    private static final float RY = 2.4f;

    private void layoutAll(boolean animate) {
        int n = all.size() - (all.isEmpty() || !all.get(all.size() - 1).special ? 0 : 1);
        count.setText(n == 1 ? "1 app" : n + " apps");
        recLabel.setVisibility(recent.isEmpty() ? GONE : VISIBLE);
        allLabel.setY(h.px(gridTop() - 2.2f));
        hint.setY(h.px(gridTop() - 2.2f));
        String ht = moving ? "◀ ▶ ▲ ▼ move it   ·   OK puts it here   ·   Back puts it back" : "Hold OK: Move · Change icon · Hide · App info";
        if (GlassPanel.neon()) ht = moving ? NeonHome.keys(ht) : "[HOLD OK] move // change icon // hide // app info";      // (Neon Grid: keys in brackets)
        hint.setText(ht);
        for (int i = 0; i < recent.size(); i++) place(rTiles.get(recent.get(i).id), rx(i), RY, animate);
        for (int i = 0; i < grid.size(); i++) place(gTiles.get(grid.get(i).id), gx(i), gy(i), animate);
        styleHead();
        focusTiles(animate, ' ');
    }
    private void place(TileView t, float x, float y, boolean animate) {
        if (t == null) return;
        if (animate) t.animate().x(h.px(x)).y(h.px(y)).setDuration(Ui.SLIDE).setInterpolator(TileView.EASE).start();
        else { t.animate().cancel(); t.setX(h.px(x)); t.setY(h.px(y)); }
    }

    private void styleHead() {
        boolean air = GlassPanel.airLike() && !GlassPanel.neon();      // (room for On Air's slanted end; Neon Grid's cut plates are even)
        tag.setBackground(GlassPanel.buttonBg(true, .5f * R, Color.WHITE));
        tag.setTextColor(GlassPanel.buttonText(true));
        tag.setPadding(h.px(1.2f), h.px(.5f), h.px(1.2f + (air ? 1.4f : 0)), h.px(.5f));
        int chosen = Math.max(0, java.util.Arrays.asList(SORTS).indexOf(sort));
        for (int i = 0; i < 3; i++) {
            TextView c = chips[i];
            boolean on = zone == 0 && i == chipSel, picked = i == chosen;
            if (on) { c.setBackground(GlassPanel.buttonBg(true, .5f * R, Color.WHITE)); c.setTextColor(GlassPanel.buttonText(true)); }
            else {
                android.graphics.drawable.GradientDrawable g = GlassPanel.gd();
                g.setCornerRadius(GlassPanel.corner(.5f * R));
                g.setColor(picked ? Ui.WHITE_95 : Ui.WHITE_12);
                c.setBackground(g);
                c.setTextColor(picked ? 0xFF0B0B0D : Ui.WHITE_85);
                if (GlassPanel.neon()) {      // (Neon Grid: the order chosen lit cyan, the others a cyan outline, cut)
                    c.setBackground(picked ? new GlassPanel.Chamfer(GlassPanel.NEON_CYAN, 0, 0) : new GlassPanel.Chamfer(0x66120A26, 0x8019E6FF, Math.max(1, h.px(.08f))));
                    c.setTextColor(picked ? 0xFF05060C : 0xFFEAF6FF);
                }
            }
            c.setPadding(h.px(1.3f), h.px(.6f), h.px(1.3f + (on && air ? 1f : 0)), h.px(.6f));
        }
    }

    private void focusTiles(boolean animate, char dir) {
        NativeHome.App cur = current();
        for (Map.Entry<String, TileView> e : gTiles.entrySet()) e.getValue().setFocused(zone == 2 && cur != null && cur.id.equals(e.getKey()), animate, dir == 'l');
        for (Map.Entry<String, TileView> e : rTiles.entrySet()) e.getValue().setFocused(zone == 1 && cur != null && cur.id.equals(e.getKey()), animate, dir == 'l');
        // the bar under the one you're on, in the look's highlight
        mark.setBackgroundColor(GlassPanel.selFill());
        TileView t = currentTile();
        // Neon Grid (1.0.566): the light trail back the way you came and the holo tilt on the app you land on
        if (t != null && animate && !moving && "lrud".indexOf(dir) >= 0 && GlassPanel.neon() && t.card.getForeground() instanceof GlassPanel.LockOn) {
            ((GlassPanel.LockOn) t.card.getForeground()).came(dir, dir == 'l' || dir == 'r' ? t.card.getWidth() * 1.1f : t.card.getHeight() * 1.2f);
            GlassPanel.holo(t, dir);
        }
        if (t == null || moving) { mark.animate().alpha(0f).setDuration(Ui.FAST).start(); reveal(moving && zone == 2 ? gy(sel) : -1, animate); return; }
        float k = zone == 1 ? RK : GK, tw = 19.4f * k, th = tw * 9f / 16f;
        float x = zone == 1 ? rx(sel) : gx(sel), y = zone == 1 ? RY : gy(sel);
        LayoutParams lp = (LayoutParams) mark.getLayoutParams();
        int w = h.px(tw * 1.12f);
        if (lp.width != w) { lp.width = w; mark.setLayoutParams(lp); }
        float mx = h.px(x - tw * .06f), my = h.px(y + th * 1.06f + .25f);
        if (animate && mark.getAlpha() > 0) mark.animate().x(mx).y(my).alpha(1f).setDuration(Ui.MOVE).setInterpolator(TileView.EASE).start();
        else { mark.animate().cancel(); mark.setX(mx); mark.setY(my); mark.animate().alpha(1f).setDuration(Ui.FAST).start(); }
        reveal(y, animate);
    }
    /** slides the page so the row you're on shows whole (-1: to the top) */
    private void reveal(float y, boolean animate) {
        float vis = h.SH - BODY_TOP, s = scroll;
        if (y < 0 || zone != 2) s = 0;
        else {
            float top = y - 3.2f, bot = y + GPITCH + 1f;
            if (top < s) s = Math.max(0, top);
            else if (bot > s + vis) s = bot - vis;
        }
        if (s == scroll && animate) return;
        scroll = s;
        if (animate) body.animate().translationY(-h.px(s)).setDuration(Ui.SLIDE).setInterpolator(TileView.EASE).start();
        else { body.animate().cancel(); body.setTranslationY(-h.px(s)); }
    }

    // ================================================================== coming and going

    /* Opening: the dark ground spreads over Home first (a solid colour fading: cheap on this TV), and what's on it
       follows a moment later, settling up into place from a touch lower and a touch smaller. Both ease in and out,
       nothing jumps at the start. (1.0.484-486: the whole page came in at once in 0.3 s, most of it in the first
       tenth of a second; Chad found it harsh.) Closing is quicker: the apps go first, then the ground. Only `fore`
       is drawn as a ready-made picture while it moves, as before (the ground needs none). */
    static final android.view.animation.Interpolator SOFT = new android.view.animation.PathInterpolator(.4f, 0f, .2f, 1f);
    private NeonHome.ScanBar scan;
    void show(boolean animate, final Runnable done) {
        if (scan != null) { if (scan.getParent() == null) addView(scan, new LayoutParams(LayoutParams.MATCH_PARENT, h.px(9))); scan.run(true, h.H); }
        ground.animate().cancel(); fore.animate().cancel();
        if (getVisibility() != VISIBLE || !animate) {
            setAlpha(1f); setTranslationY(0);
            ground.setAlpha(animate ? 0f : 1f);
            fore.setAlpha(animate ? 0f : 1f); fore.setTranslationY(animate ? h.px(1.6f) : 0); fore.setScaleX(animate ? .985f : 1f); fore.setScaleY(animate ? .985f : 1f);
            setVisibility(VISIBLE);
        }
        if (!animate) { if (done != null) done.run(); return; }
        fore.setPivotX(getWidth() / 2f); fore.setPivotY(getHeight() * .35f);
        ground.animate().alpha(1f).setStartDelay(0).setDuration(420).setInterpolator(SOFT).start();
        fore.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setStartDelay(90).setDuration(460).setInterpolator(SOFT)
                .withLayer().withEndAction(done).start();
    }
    void hide(boolean animate, final Runnable done) {
        if (scan != null) scan.run(false, 0);
        ground.animate().cancel(); fore.animate().cancel();
        if (!animate || getVisibility() != VISIBLE) { setVisibility(INVISIBLE); if (done != null) done.run(); return; }
        fore.animate().alpha(0f).translationY(h.px(.8f)).setStartDelay(0).setDuration(220).setInterpolator(SOFT).withLayer().start();
        ground.animate().alpha(0f).setStartDelay(80).setDuration(300).setInterpolator(SOFT).withEndAction(new Runnable() { @Override public void run() {
            setVisibility(INVISIBLE);
            if (done != null) done.run();
        } }).start();
    }

    // ================================================================== the remote

    /** opened: on the app you opened last (the recent row's first), else the first app */
    void open() {
        moving = false;
        regroup();
        zone = recent.isEmpty() ? 2 : 1; sel = 0;
        scroll = -1;
        layoutAll(false);
    }

    void move(char dir) {
        if (moving) { moveStep(dir); return; }
        if (zone == 0) {
            if (dir == 'l' && chipSel > 0) chipSel--;
            else if (dir == 'r' && chipSel < 2) chipSel++;
            else if (dir == 'd') { zone = recent.isEmpty() ? 2 : 1; sel = 0; clampSel(); }
            else if (dir == 'u') { h.closeApps(); return; }
            else return;
            styleHead(); focusTiles(true, dir);
            return;
        }
        TileView was = currentTile();
        if (zone == 1) {
            int n = recent.size();
            if (dir == 'l') { if (sel > 0) sel--; else { h.appsLeftEdge(); return; } }
            else if (dir == 'r') { if (sel < n - 1) sel++; else { if (was != null) was.bump(dir); return; } }
            else if (dir == 'u') { zone = 0; chipSel = Math.max(0, java.util.Arrays.asList(SORTS).indexOf(sort)); }
            else if (dir == 'd') { zone = 2; sel = nearest(rx(sel) + RW / 2, 0); }
        } else {
            int n = grid.size(), c = sel % GCOLS;
            if (dir == 'l') { if (c > 0) sel--; else { h.appsLeftEdge(); return; } }
            else if (dir == 'r') { if (c < GCOLS - 1 && sel + 1 < n) sel++; else { if (was != null) was.bump(dir); return; } }
            else if (dir == 'u') {
                if (sel >= GCOLS) sel -= GCOLS;
                else if (!recent.isEmpty()) { float cx = gx(sel) + GW / 2; zone = 1; sel = 0; float best = 1e9f; for (int i = 0; i < recent.size(); i++) { float d = Math.abs(rx(i) + RW / 2 - cx); if (d < best) { best = d; sel = i; } } }
                else { zone = 0; chipSel = Math.max(0, java.util.Arrays.asList(SORTS).indexOf(sort)); }
            } else if (dir == 'd') {
                if (sel + GCOLS < n) sel += GCOLS;
                else if (sel / GCOLS < (n - 1) / GCOLS) sel = n - 1;
                else { if (was != null) was.bump(dir); return; }
            }
        }
        styleHead();
        focusTiles(true, dir);
    }
    /** the grid's app nearest a point across, in its first row */
    private int nearest(float cx, int row) {
        int best = 0; float bd = 1e9f;
        for (int c = 0; c < GCOLS && row * GCOLS + c < grid.size(); c++) { float d = Math.abs(gx(c) + GW / 2 - cx); if (d < bd) { bd = d; best = row * GCOLS + c; } }
        return best;
    }

    void ok() {
        if (moving) { drop(); return; }
        if (zone == 0) { setSort(SORTS[chipSel]); return; }
        NativeHome.App a = current();
        if (a == null) return;
        TileView t = currentTile();
        if (t != null) t.press();
        h.appsLaunch(a, t);
    }
    void back() {
        if (moving) { cancelMove(); return; }
        h.closeApps();
    }
    void hold() {
        if (moving || zone == 0) return;
        NativeHome.App a = current();
        if (a == null || a.special) return;
        h.appsMenu(a, currentTile());
    }

    private void setSort(String s) {
        if (s.equals(sort)) return;
        NativeHome.App was = zone == 2 ? current() : null;
        sort = s;
        h.prefs.edit().putString("ui.appsSort", s).apply();
        regroup();
        if (was != null) { int i = indexOf(grid, was.id); if (i >= 0) sel = i; }
        clampSel();
        layoutAll(true);
    }

    // ================================================================== moving an app

    /** Move from its menu: picked up where it is in Your order */
    void startMove(NativeHome.App a) {
        if (a.special) return;
        if (!sort.equals("order")) { setSort("order"); h.toast("Moving it in Your order"); }
        zone = 2; sel = indexOf(grid, a.id);
        if (sel < 0) { sel = 0; return; }
        moving = true; moveFrom = sel;
        for (Map.Entry<String, TileView> e : gTiles.entrySet()) e.getValue().setAlpha(e.getKey().equals(a.id) ? 1f : .55f);
        for (TileView t : rTiles.values()) t.setAlpha(.3f);
        TileView t = gTiles.get(a.id);
        if (t != null) t.setMoving(true);
        layoutAll(true);
    }
    /** one step: the others slide out of its way; it never passes Settings */
    private void moveStep(char dir) {
        int last = grid.size() - (grid.get(grid.size() - 1).special ? 2 : 1), c = sel % GCOLS, to = sel;
        if (dir == 'l' && c > 0) to = sel - 1;
        if (dir == 'r' && c < GCOLS - 1 && sel + 1 <= last) to = sel + 1;
        if (dir == 'u' && sel >= GCOLS) to = sel - GCOLS;
        if (dir == 'd') to = Math.min(sel + GCOLS, last);
        TileView t = gTiles.get(grid.get(sel).id);
        if (to == sel) { if (t != null) t.bump(dir); return; }
        NativeHome.App it = grid.remove(sel);
        grid.add(to, it);
        sel = to;
        layoutAll(true);
    }
    private void drop() {
        endMoving();
        h.appsOrder(withoutGear());
    }
    private void cancelMove() {
        NativeHome.App it = grid.remove(sel);
        grid.add(moveFrom, it);
        sel = moveFrom;
        endMoving();
        layoutAll(true);
    }
    private void endMoving() {
        TileView t = sel < grid.size() ? gTiles.get(grid.get(sel).id) : null;
        if (t != null) t.setMoving(false);
        for (TileView v : gTiles.values()) v.setAlpha(1f);
        for (TileView v : rTiles.values()) v.setAlpha(1f);
        moving = false;
    }
    private List<NativeHome.App> withoutGear() {
        List<NativeHome.App> l = new ArrayList<>();
        for (NativeHome.App a : grid) if (!a.special) l.add(a);
        return l;
    }
    boolean canFront(NativeHome.App a) { return !sort.equals("order") || indexOf(grid, a.id) > 0; }
    void moveToFront(NativeHome.App a) {
        if (!sort.equals("order")) setSort("order");
        int i = indexOf(grid, a.id);
        if (i <= 0) return;
        grid.remove(i); grid.add(0, a);
        zone = 2; sel = 0;
        layoutAll(true);
        h.appsOrder(withoutGear());
    }
    boolean movingNow() { return moving; }
}
