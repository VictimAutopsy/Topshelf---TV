package com.topshelf.launcher;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sports, drawn by Android, laid out like a game-day broadcast ("Gameday"): a score strip running across
 * the top, the game that matters most as a big scoreboard split in the two teams' colours (the clock, the
 * down and distance and where the ball is, the count and the runners, the last play, the chance each side
 * wins), your teams down the right, the leagues as chips, and that league's games as scorebugs. The Results
 * tab has each league's finished games of the last week, the newest first (the day each was played on its card). OK on the
 * scoreboard opens the game's own page out of it. The colours, the controls (tabs, leagues) and the ring and
 * glow round what the remote is on are Sports' shared ones (SportsLook).
 *
 * Every card, the scoreboard, your-teams column and the strip are painted into one picture each (off the
 * main thread) whenever their games change, so moving around is just moving pictures.
 */
final class NativeSports extends FrameLayout implements NativeHome.Free {
    /* Fading in, this pane is drawn piece by piece at the fading strength rather than into one picture
       first: its rows and pictures are still arriving as it fades, and each one spoilt that picture,
       so the whole screen was drawn twice a frame (switching tabs ran at about 20 frames a second). */
    @Override public boolean hasOverlappingRendering() { return false; }
    private static final float PAD = 4, CW = 21.3f, CH = 15.6f, GAP = 1.4f, ROW_H = 22f, HERO_Y = 10.4f, SIDE_GAP = 2.2f, TABS_Y = 5.4f, RIB_H = 4.2f;
    /* (a phone held upright stacks them: the scoreboard full width, your teams under it, then the leagues and the games) */
    private float ROWS_Y = 43.2f, HERO_H = 27f, SIDE_W = 33.4f, RAIL_Y = 38.8f, sideY = HERO_Y;
    /* a broadcast's colours: live is a hot orange, "still to come" a gold, done a grey; cards are a dark slate */
    private final int LIVE_C = SportsLook.LIVE, GOLD = SportsLook.GOLD, DIMTXT = SportsLook.TER, CARD = SportsLook.CARD, EDGE = SportsLook.EDGE, GROUND = SportsLook.GROUND,
            SOFT = SportsLook.SOFT, SUB = SportsLook.SUB, TER = SportsLook.TER, FAINT = SportsLook.FAINT, GREEN = SportsLook.GREEN, RED_C = SportsLook.RED;

    private final NativeHome h;
    private final float R;
    private final int W, H;
    private final float SW;
    private boolean shown;
    /* condensed type for the scores, names and labels (the TV's own Roboto Condensed), at bold and extra bold */
    private final Typeface cond, heavy;

    private JSONObject data = new JSONObject();
    private final List<JSONArray> rows = new ArrayList<>();
    private final List<String> titles = new ArrayList<>(), notes = new ArrayList<>();
    private int r = 0;
    private final Map<Integer, Integer> cols = new HashMap<>();
    private final Map<Integer, Float> scrolls = new HashMap<>();

    // views
    private final ImageView bg;
    private final Rail rail;
    /* What comes in is every row (live now, my teams, each league); the screen shows one set at a time, picked
       with the tabs (Live Now · Today · My Teams · Fantasy) and, for Today, the league chips. */
    private final List<JSONArray> allRows = new ArrayList<>();
    private final List<String> allTitles = new ArrayList<>(), allNotes = new ArrayList<>();
    private int liveIdx = -1, mineIdx = -1, curSet = -1;
    /* Results rows (a league's finished games of the last week): shown on the Results tab, the leagues picking one */
    private final java.util.Set<Integer> resRows = new java.util.HashSet<>();
    private final List<String> tabs = new ArrayList<>();
    private String tab = "", zone = "grid";          // zone: tabs | hero | side | rail | grid
    private int leagueSel = 0;
    private JSONObject featured;                      // the game on the scoreboard
    private final LinearLayout tabRow;
    /* where the remote is: one ring and glow for the whole tab, gliding from one thing to the next */
    private final SportsLook.Focus ring;
    private final LinearLayout tline;
    private boolean chromeOn;
    private final TextView liveChip, updated;
    private final ImageView[] hero = new ImageView[2];
    private int heroTop = -1;
    private final FrameLayout rowsBox, rowsIn;
    private final StandingsView standings;
    private final TextView setupTitle, setupSub;
    private final Map<String, CardView> cardViews = new HashMap<>();
    private CardView focused;
    // the score strip (two copies of one picture, side by side, sliding left) and the tabs: they step aside while the app's bars are up
    private final FrameLayout chrome, ribBox;
    private final LinearLayout ribRun;
    private final ImageView[] rib = new ImageView[2];
    private ObjectAnimator ribAnim;
    private int ribW;
    // your teams, down the right of the scoreboard
    private final ImageView side;
    private static final class Side {
        final String kind; final JSONObject team, game; final int idx;     // kind: team | fy | edit
        Side(String k, JSONObject t, JSONObject g, int i) { kind = k; team = t; game = g; idx = i; }
    }
    private final List<Side> sideItems = new ArrayList<>();
    private int sideSel = 0;
    private final java.util.concurrent.ExecutorService painter = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.util.LruCache<String, Bitmap> cards = new android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    /* A phone held upright has a page of its own (PhoneView, 1.0.454; Chad picked it from a sketch — the TV's layout,
       stacked, didn't fit: the scoreboard's words ran into each other, your teams took a screen and the games sat under
       the tab bar). The tabs stay on top (they slide sideways); under them one page slides up and down: the game that
       matters as a compact scoreboard with its buttons, your teams as a row of small cards, the leagues as chips, and
       the games as a list, one a row. No score strip, no remote's ring. The TV's pieces are still made, under it, but
       not painted. Standings is as on the TV. */
    private final boolean thumb;
    private PhoneView phone;
    private float tabsX;
    private boolean lastOk;
    private android.widget.OverScroller fling;
    private int dragWhat = -1, flingWhat;          // 1 the tabs, 2 the page, 3 your teams, 4 the leagues, 5 nothing; 0 Standings' own (its table and leagues)
    private float tabsMax() { return Math.max(0, tabRow.getWidth() + (liveChip.getVisibility() == VISIBLE ? liveChip.getWidth() + h.px(1.2f) : 0) + 2 * h.px(1.2f) - W); }
    @Override public void touchDown() { if (fling != null) fling.forceFinished(true); dragWhat = -1; standings.touchDown(); }
    @Override public boolean drag(char axis, float x0, float y0, float d) {
        if (!thumb || !shown) return false;
        if (dragWhat < 0) {
            if (d == 0) return true;
            dragWhat = 5;
            if (axis == 'h' && h.hit(chrome, x0, y0, 0)) dragWhat = 1;
            else if (standings.shownNow()) dragWhat = 0;
            else if (h.hit(phone, x0, y0, 0)) dragWhat = axis == 'v' ? 2 : phone.band(h.local(phone, x0, y0)[1]);
        }
        if (dragWhat == 0) { float[] l = h.local(standings, x0, y0); return standings.drag(axis, l[0], l[1], d); }
        if (dragWhat == 1) { tabsX = Math.max(0, Math.min(tabsMax(), tabsX - d)); tline.setTranslationX(-tabsX); }
        else if (dragWhat == 2) { phone.sy -= d; phone.invalidate(); }
        else if (dragWhat == 3) { phone.teamsX -= d; phone.invalidate(); }
        else if (dragWhat == 4) { phone.chipsX -= d; phone.invalidate(); }
        return true;
    }
    @Override public void dragEnd(char axis, float v) {
        int what = dragWhat; dragWhat = -1;
        if (what == 0 && shown) { standings.dragEnd(axis, v); return; }
        if (what <= 0 || what == 5 || !shown) return;
        if (fling == null) fling = new android.widget.OverScroller(getContext());
        flingWhat = what;
        int vv = -Math.round(v);
        if (what == 1) fling.fling(Math.round(tabsX), 0, vv, 0, 0, Math.round(tabsMax()), 0, 0);
        else if (what == 2) fling.fling(0, Math.round(phone.sy), 0, vv, 0, 0, 0, Math.round(phone.maxY()));
        else if (what == 3) fling.fling(Math.round(phone.teamsX), 0, vv, 0, 0, Math.round(phone.teamsMax), 0, 0);
        else fling.fling(Math.round(phone.chipsX), 0, vv, 0, 0, Math.round(phone.chipsMax), 0, 0);
        removeCallbacks(glide); postOnAnimation(glide);
    }
    private final Runnable glide = new Runnable() { @Override public void run() {
        if (fling == null || !shown || !fling.computeScrollOffset()) return;
        if (flingWhat == 1) { tabsX = fling.getCurrX(); tline.setTranslationX(-tabsX); }
        else if (flingWhat == 2) phone.sy = fling.getCurrY();
        else if (flingWhat == 3) phone.teamsX = fling.getCurrX();
        else phone.chipsX = fling.getCurrX();
        phone.invalidate();
        if (!fling.isFinished()) postOnAnimation(this);
    } };

    /* the page's pictures (the scoreboard, a team's card, a game's row), painted off the main thread like the TV's
       cards and kept with them: first with the logos already here, then again once any missing logo has come */
    private interface Pic { Bitmap make(); }
    private final java.util.Set<String> picAsked = new java.util.HashSet<>();
    private Bitmap pic(final String key, final Pic m) {
        Bitmap b = cards.get(key);
        if (b != null) return b;
        if (!picAsked.add(key)) return null;
        try { painter.execute(new Runnable() { @Override public void run() {
            missing = false; offlineT.set(true);
            Bitmap q = null;
            try { q = m.make(); } catch (Throwable ignored) { } finally { offlineT.set(false); }
            final boolean again = missing; final Bitmap quick = q;
            main().post(new Runnable() { @Override public void run() {
                if (quick != null) cards.put(key, quick);
                if (!again && quick != null) picAsked.remove(key);          // (nothing could be painted: not asked for over and over)
                if (phone != null) phone.invalidate();
            } });
            if (!again) return;
            Bitmap o = null;
            try { o = m.make(); } catch (Throwable ignored) { }
            final Bitmap out = o;
            main().post(new Runnable() { @Override public void run() { if (out != null) cards.put(key, out); picAsked.remove(key); if (phone != null) phone.invalidate(); } });
        } }); } catch (Throwable ignored) { }
        return null;
    }
    private static boolean isGame(JSONObject it) { JSONArray ts = it == null ? null : it.optJSONArray("teams"); return ts != null && ts.length() >= 2 && !it.optBoolean("fy") && !it.optBoolean("edit"); }
    /** what's at a game's foot: {the words, "tv" when they're where to watch it} */
    private String[] footOf(JSONObject it, boolean live, boolean post) {
        String foot; boolean tvLine = false;
        if (live && !it.optString("down").isEmpty()) foot = it.optString("down") + (it.optString("spot").isEmpty() ? "" : " · " + it.optString("spot"));
        else if (live && it.has("outs")) foot = it.optInt("balls") + "–" + it.optInt("strikes") + " · " + it.optInt("outs") + (it.optInt("outs") == 1 ? " out" : " outs");
        else { String tv = it.optString("tv"); foot = !it.optString("extra").isEmpty() && tv.isEmpty() ? it.optString("extra") : tv; tvLine = !tv.isEmpty(); }
        if (post && foot.equals(it.optString("tv"))) { foot = ""; tvLine = false; }
        if (post && foot.isEmpty()) foot = it.optString("day");
        return new String[] { foot, tvLine ? "tv" : "" };
    }
    /** a game as one row of the list: the two teams with their scores (or records), and at the right the clock and where to watch */
    private Bitmap paintRowP(JSONObject it, int w, int hh) {
        JSONArray ts = it.optJSONArray("teams");
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        String state = it.optString("state");
        boolean live = state.equals("in"), post = state.equals("post"), fight = it.optBoolean("card");
        int[] cs = pairCols(ts, fight);
        c.drawColor(GROUND);
        if (live) { p.setColor(LIVE_C); c.drawRect(0, .6f * R, Math.max(3f, .36f * R), hh - .6f * R, p); }
        p.setColor(EDGE); c.drawRect(0, hh - Math.max(1f, .06f * R), w, hh, p);
        float px = 1.3f * R, colW = 11.8f * R, xS = w - colW - 1.4f * R;
        int poss = it.optInt("poss", -1);
        for (int i = 0; i < 2; i++) {
            JSONObject t = ts.optJSONObject(i);
            float cy = (2.4f + i * 3.05f) * R, d = 2.5f * R;
            boolean dim = (post && !t.optBoolean("winner") && !fight) || (live && !lead(ts, i));
            disc(c, p, t, cs[i], px + d / 2, cy, d);
            float nx = px + d + .9f * R;
            String sc = t.optString("score");
            boolean showScore = !fight && (live || post) && !sc.isEmpty();
            String right = showScore ? sc : fight && post && t.optBoolean("winner") ? "W" : t.optString("rec");
            Typeface rf = showScore ? heavy : cond;
            float rs = showScore ? 2.05f : 1.1f;
            float rw = right.isEmpty() ? 0 : measure(right, rf, rs, 0) + 1f * R;
            String nm = (t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString("name");
            String shownN = ellip(nm, cond, 1.7f, xS - nx - rw - (t.optBoolean("fav") ? 1.5f * R : 0) - (poss == i ? 1.4f * R : 0));
            text(c, shownN, cond, 1.7f, dim ? SUB : Color.WHITE, nx, cy + .6f * R, Paint.Align.LEFT, 0);
            float ex = nx + measure(shownN, cond, 1.7f, 0) + .5f * R;
            if (poss == i) { football(c, p, ex + .55f * R, cy, .55f * R); ex += 1.4f * R; }
            if (t.optBoolean("fav")) text(c, "★", h.fSemi, 1.05f, GOLD, ex, cy + .45f * R, Paint.Align.LEFT, 0);
            if (!right.isEmpty()) text(c, right, rf, rs, showScore ? (dim ? SUB : Color.WHITE) : right.equals("W") ? GOLD : DIMTXT, xS, cy + (showScore ? .72f : .42f) * R, Paint.Align.RIGHT, 0);
        }
        // at the right: the clock (or the start), then where to watch
        String st = ellip(status(it).toUpperCase(java.util.Locale.US), cond, 1.2f, colW - 1.6f * R);
        text(c, st, cond, 1.2f, live ? LIVE_C : post ? DIMTXT : GOLD, w - px, 2.85f * R, Paint.Align.RIGHT, .04f);
        if (!live && it.optBoolean("bell")) HomeIcons.at(c, HomeIcons.BELL, w - px - measure(st, cond, 1.2f, .04f) - 1.1f * R, 2.85f * R - .4f * R, 1.1f * R, GOLD);
        String[] ft = footOf(it, live, post);
        if (!ft[0].isEmpty()) {
            boolean tvLine = !ft[1].isEmpty(), on = tvLine && it.optBoolean("tvOn");
            text(c, ellip(ft[0], on ? h.fSemi : h.fReg, 1.05f, colW), on ? h.fSemi : h.fReg, 1.05f, live && !tvLine ? (it.optBoolean("red") ? LIVE_C : SOFT) : on ? GREEN : DIMTXT, w - px, 4.75f * R, Paint.Align.RIGHT, 0);
        }
        Integer mine = playersIn.get(it.optString("k").split(":")[0]);
        if (mine != null && mine > 0) text(c, "★ " + mine, h.fSemi, 1.05f, GOLD, w - px, 6.5f * R, Paint.Align.RIGHT, 0);
        out.setHasAlpha(false);
        return out;
    }
    /** where the scoreboard's buttons are (px, in the scoreboard's own box): {watch's left, watch's right (the same when there's none), the game page's left, its right, top, bottom} */
    private float[] featBtns(JSONObject it, float w) {
        float px = 1.6f * R, top = 17.4f * R, bh = 2.9f * R;
        String tv = it.optString("tv");
        boolean watch = it.optBoolean("tvOn") && !tv.isEmpty() && !"post".equals(it.optString("state"));
        float pw = measure("GAME PAGE", h.fSemi, 1.1f, .05f) + 2.4f * R;
        float ww = watch ? Math.min(measure(("Watch on " + tv).toUpperCase(java.util.Locale.US), h.fSemi, 1.1f, .05f) + 2.4f * R, w - 2 * px - pw - .8f * R) : 0;
        float x1 = px + ww, x2 = x1 + (watch ? .8f * R : 0);
        return new float[] { px, x1, x2, x2 + pw, top, top + bh };
    }
    /** the game that matters, compact: the clock and the league, the two teams with their scores, what's happening, and its buttons */
    private Bitmap paintFeatP(JSONObject it, int w, int hh) {
        JSONArray ts = it.optJSONArray("teams");
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        String state = it.optString("state"), sport = sportOf(it);
        boolean live = state.equals("in"), post = state.equals("post"), fight = it.optBoolean("card");
        int[] cs = pairCols(ts, fight);
        float rad = SportsLook.card(1.4f * R), px = 1.6f * R;
        c.drawColor(GROUND);
        Path clip = new Path(); clip.addRoundRect(new RectF(0, 0, w, hh), rad, rad, Path.Direction.CW);
        c.save(); c.clipPath(clip);
        p.setColor(CARD); c.drawRect(0, 0, w, hh, p);
        p.setColor(cs[0]); c.drawRect(0, 0, w / 2f, .5f * R, p);
        p.setColor(cs[1]); c.drawRect(w / 2f, 0, w, .5f * R, p);
        c.restore();
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, (live ? .14f : .08f) * R)); p.setColor(live ? LIVE_C : EDGE);
        GlassPanel.rr(c, new RectF(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2, w - p.getStrokeWidth() / 2, hh - p.getStrokeWidth() / 2), rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        // the clock, and the league
        String st = (live ? "LIVE · " : "") + status(it).toUpperCase(java.util.Locale.US);
        text(c, st, heavy, 1.3f, live ? LIVE_C : post ? DIMTXT : GOLD, px, 3.1f * R, Paint.Align.LEFT, .04f);
        StringBuilder top = new StringBuilder(it.optString("lgName"));
        if (it.optInt("week") > 0) top.append(" · Week ").append(it.optInt("week"));
        text(c, ellip(top.toString().toUpperCase(java.util.Locale.US), cond, 1.1f, w - 2 * px - measure(st, heavy, 1.3f, .04f) - 1.5f * R), cond, 1.1f, DIMTXT, w - px, 3.05f * R, Paint.Align.RIGHT, .06f);
        int poss = it.optInt("poss", -1);
        for (int i = 0; i < 2; i++) {
            JSONObject t = ts.optJSONObject(i);
            float cy = (6.7f + i * 4.5f) * R, d = 3.7f * R;
            boolean dim = (post && !t.optBoolean("winner") && !fight) || (live && !lead(ts, i));
            disc(c, p, t, cs[i], px + d / 2, cy, d);
            float nx = px + d + 1.1f * R;
            String sc = t.optString("score");
            boolean showScore = !fight && (live || post) && !sc.isEmpty();
            float scW = showScore ? measure(sc, heavy, 3.3f, -.02f) + 1.2f * R : 0;
            if (showScore) text(c, sc, heavy, 3.3f, dim ? SUB : Color.WHITE, w - px, cy + 1.15f * R, Paint.Align.RIGHT, -.02f);
            String rec = t.optString("rec");
            float recW = rec.isEmpty() ? 0 : measure(rec, h.fReg, 1.1f, 0) + .8f * R;
            String nm = (t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString(fight ? "full" : "name");
            String shownN = ellip(nm, cond, 2.25f, w - px - nx - scW - recW - (t.optBoolean("fav") ? 1.6f * R : 0) - (poss == i ? 1.6f * R : 0));
            text(c, shownN, cond, 2.25f, dim ? SUB : Color.WHITE, nx, cy + .8f * R, Paint.Align.LEFT, 0);
            float ex = nx + measure(shownN, cond, 2.25f, 0) + .7f * R;
            if (!rec.isEmpty()) { text(c, rec, h.fReg, 1.1f, TER, ex, cy + .75f * R, Paint.Align.LEFT, 0); ex += recW; }
            if (poss == i) { football(c, p, ex + .6f * R, cy + .1f * R, .6f * R); ex += 1.6f * R; }
            if (t.optBoolean("fav")) text(c, "★", h.fSemi, 1.15f, GOLD, ex, cy + .7f * R, Paint.Align.LEFT, 0);
        }
        // what's happening, in a line (and the last play under it)
        String d1 = "", d2 = ""; int d1c = SOFT;
        Integer mine = playersIn.get(it.optString("k").split(":")[0]);
        if (live) {
            if (!it.optString("down").isEmpty()) { d1 = (it.optBoolean("red") ? "Red zone · " : "") + it.optString("down") + (it.optString("spot").isEmpty() ? "" : " · " + it.optString("spot")); if (it.optBoolean("red")) d1c = LIVE_C; }
            else if (it.has("outs")) d1 = it.optInt("balls") + "–" + it.optInt("strikes") + " · " + it.optInt("outs") + (it.optInt("outs") == 1 ? " out" : " outs") + (it.optString("batter").isEmpty() ? "" : " · At bat " + it.optString("batter"));
            else if (fight) d1 = it.optString("extra");
            if (!it.optString("last").isEmpty()) { if (d1.isEmpty()) d1 = it.optString("last"); else d2 = "Last play: " + it.optString("last"); }
        } else if (post) {
            JSONObject wt = ts.optJSONObject(0).optBoolean("winner") ? ts.optJSONObject(0) : ts.optJSONObject(1).optBoolean("winner") ? ts.optJSONObject(1) : null;
            d1 = it.optString("headline").isEmpty() ? (wt == null ? "Final" : wt.optString("name") + " win") : it.optString("headline");
        } else {
            String word = sport.equals("baseball") ? "First pitch" : sport.equals("hockey") ? "Puck drop" : sport.equals("basketball") ? "Tip-off" : fight ? "Main card" : "Kickoff";
            long left = it.optLong("at") - System.currentTimeMillis();
            if (left > 0 && left < 24 * 3600000L) d1 = word + (left < 3600000L ? " in " + Math.max(1, left / 60000) + " min" : " in " + left / 3600000L + " h " + (left % 3600000L) / 60000 + " min");
            if (!it.optString("line").isEmpty()) d1 += (d1.isEmpty() ? "" : " · ") + it.optString("line");
            d2 = it.optString("venue");
        }
        if (d2.isEmpty() && mine != null && mine > 0) d2 = "★ " + mine + " of your fantasy players in this game";
        if (!d1.isEmpty()) text(c, ellip(d1, h.fMed, 1.15f, w - 2 * px), h.fMed, 1.15f, d1c, px, 14.4f * R, Paint.Align.LEFT, 0);
        if (!d2.isEmpty()) text(c, ellip(d2, h.fReg, 1.1f, w - 2 * px), h.fReg, 1.1f, d2.startsWith("★") ? GOLD : TER, px, (d1.isEmpty() ? 14.4f : 16.1f) * R, Paint.Align.LEFT, 0);
        // the buttons: watch (when it's on one of your channels), the game's page
        float[] b = featBtns(it, w);
        float br = SportsLook.card(.7f * R);
        if (b[1] > b[0]) {
            p.setColor(GlassPanel.selFill()); GlassPanel.rr(c, new RectF(b[0], b[4], b[1], b[5]), br, br, p);
            String ws = ellip(("Watch on " + it.optString("tv")).toUpperCase(java.util.Locale.US), h.fSemi, 1.1f, b[1] - b[0] - 1.6f * R);
            text(c, ws, h.fSemi, 1.1f, GlassPanel.selText(), (b[0] + b[1]) / 2, (b[4] + b[5]) / 2 + .42f * R, Paint.Align.CENTER, .05f);
        }
        p.setColor(0xFF27303A); GlassPanel.rr(c, new RectF(b[2], b[4], b[3], b[5]), br, br, p);
        text(c, "GAME PAGE", h.fSemi, 1.1f, Color.WHITE, (b[2] + b[3]) / 2, (b[4] + b[5]) / 2 + .42f * R, Paint.Align.CENTER, .05f);
        if (b[1] <= b[0] && !post) {
            String tv = it.optString("tv");
            text(c, ellip(tv.isEmpty() ? "No TV listing yet" : "On " + tv, h.fMed, 1.1f, w - px - b[3] - 1.2f * R), h.fMed, 1.1f, SOFT, b[3] + 1.2f * R, (b[4] + b[5]) / 2 + .42f * R, Paint.Align.LEFT, 0);
        }
        out.setHasAlpha(false);
        return out;
    }
    /** one of your teams (or your fantasy team, or "follow your teams") as a small card: {name, what's happening} */
    private String[] teamWords(Side s) {
        if (s.kind.equals("team")) {
            JSONObject t = s.team, g = s.game;
            JSONObject o = g.optJSONArray("teams").optJSONObject(1 - s.idx);
            String vs = (s.idx == 1 ? "vs " : "at ") + abbr(o), state = g.optString("state"), my = t.optString("score"), their = o.optString("score");
            String st = state.equals("in") ? "Live · " + my + "–" + their + " " + vs : state.equals("post") ? (t.optBoolean("winner") ? "W " : o.optBoolean("winner") ? "L " : "") + my + "–" + their + " " + vs : g.optString("when") + " " + vs;
            return new String[] { (t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString("name"), st, state };
        }
        if (s.kind.equals("fy")) {
            JSONObject t = s.team;
            if (t == null) return new String[] { "My fantasy team", "Tap to pick your players", "" };
            int left = t.optInt("left"), pl = t.optInt("playing");
            return new String[] { t.optString("name").isEmpty() ? "My fantasy team" : t.optString("name"), t.optString("pts") + " pts" + (pl > 0 ? " · " + pl + " playing" : left > 0 ? " · " + left + " to play" : ""), pl > 0 ? "in" : "pre" };
        }
        return new String[] { "Follow your teams", "Tap to pick your teams", "" };
    }
    private Bitmap paintTeamP(Side s, int w, int hh) {
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        String[] tw = teamWords(s);
        boolean live = tw[2].equals("in");
        float rad = SportsLook.card(1.1f * R);
        c.drawColor(GROUND);
        p.setColor(CARD); GlassPanel.rr(c, new RectF(0, 0, w, hh), rad, rad, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, (live ? .14f : .08f) * R)); p.setColor(live ? LIVE_C : EDGE);
        GlassPanel.rr(c, new RectF(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2, w - p.getStrokeWidth() / 2, hh - p.getStrokeWidth() / 2), rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        float d = 3.5f * R, dcx = 1f * R + d / 2, dcy = hh / 2f;
        if (s.kind.equals("team")) disc(c, p, s.team, teamCol(s.team, 0xFF3A4A66), dcx, dcy, d);
        else { p.setColor(s.kind.equals("fy") ? 0xFF5B4BD6 : 0xFF2E7D4F); c.drawCircle(dcx, dcy, d / 2, p); text(c, s.kind.equals("fy") ? "★" : "+", h.fSemi, d / R * .5f, Color.WHITE, dcx, dcy + d * .18f, Paint.Align.CENTER, 0); }
        float nx = dcx + d / 2 + .9f * R, maxW = w - nx - .9f * R;
        text(c, ellip(tw[0], cond, 1.65f, maxW), cond, 1.65f, Color.WHITE, nx, hh / 2f - .25f * R, Paint.Align.LEFT, 0);
        text(c, ellip(tw[1], h.fSemi, 1.05f, maxW), h.fSemi, 1.05f, live ? LIVE_C : tw[2].equals("pre") ? GOLD : SUB, nx, hh / 2f + 1.55f * R, Paint.Align.LEFT, 0);
        out.setHasAlpha(false);
        return out;
    }

    /** the page itself: lays its parts out down one column, draws their pictures, and says what's under a finger */
    private final class PhoneView extends View {
        float sy, teamsX, chipsX, teamsMax, chipsMax, total;
        private final RectF feat = new RectF(), teamsBand = new RectF(), chipsBand = new RectF(), rf = new RectF();
        private final List<RectF> itemR = new ArrayList<>();
        private float[] chipXs = new float[0];
        private float titleY; private boolean setup;
        private final TextPaint t2 = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p2 = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final float M = 1.2f * R, FEAT_H = 21.4f * R, TEAM_W = 19f * R, TEAM_H = 6.4f * R, ROWP = 7.6f * R, CHIP_H = 3.4f * R, CG = .8f * R;
        private StaticLayout setupL;
        PhoneView(android.content.Context c) { super(c); }
        float maxY() { return Math.max(0, total - getHeight()); }
        /** which sideways row a finger at y (this view's own pixels) is on: 3 your teams, 4 the leagues, 5 neither */
        int band(float y) { float cy = y + sy; return teamsBand.contains(1, cy) ? 3 : chipsBand.contains(1, cy) ? 4 : 5; }
        private String chipName(int i) { return rail.label(i); }
        private String chipCount(int i) { int[] cn = rail.counts.get(i); return cn[1] > 0 ? cn[1] + " LIVE" : String.valueOf(cn[0]); }
        private void lay() {
            float vw = getWidth(), w = vw - 2 * M, y = 1f * R;
            feat.setEmpty(); teamsBand.setEmpty(); chipsBand.setEmpty(); itemR.clear();
            setup = data.optBoolean("setup") || allRows.isEmpty();
            if (setup) { total = getHeight(); sy = 0; return; }
            if (isGame(featured)) { feat.set(M, y, M + w, y + FEAT_H); y += FEAT_H + 1.2f * R; }
            int ns = sideItems.size();
            if (ns > 0) {
                y += 2.5f * R;
                teamsBand.set(0, y, vw, y + TEAM_H);
                teamsMax = Math.max(0, 2 * M + ns * TEAM_W + (ns - 1) * CG - vw);
                teamsX = Math.max(0, Math.min(teamsMax, teamsX));
                y += TEAM_H + 1.6f * R;
            }
            int nc = rail.count();
            if (nc > 0) {
                if (chipXs.length != nc + 1) chipXs = new float[nc + 1];
                float x = M;
                for (int i = 0; i < nc; i++) {
                    chipXs[i] = x;
                    t2.setTypeface(h.fSemi); t2.setTextSize(1.2f * R); t2.setLetterSpacing(rail.sp());
                    float nw = t2.measureText(chipName(i));
                    t2.setTypeface(cond); t2.setTextSize(1.1f * R); t2.setLetterSpacing(.04f);
                    x += .5f * R + 2.4f * R + .7f * R + nw + .7f * R + t2.measureText(chipCount(i)) + 1.1f * R + CG;
                }
                t2.setLetterSpacing(0);
                chipXs[nc] = x;
                chipsBand.set(0, y, vw, y + CHIP_H);
                chipsMax = Math.max(0, x - CG + M - vw);
                chipsX = Math.max(0, Math.min(chipsMax, chipsX));
                y += CHIP_H + 1.2f * R;
            }
            titleY = y + 2.3f * R;
            y += 3.6f * R;
            JSONArray items = rows.isEmpty() ? null : rows.get(0);
            float cellW = (w - CG) / 2, cellH = cellW * CH / CW;
            int gc = 0;
            if (items != null) for (int i = 0; i < items.length(); i++) {
                if (isGame(items.optJSONObject(i))) {
                    if (gc == 1) { y += cellH + CG; gc = 0; }
                    itemR.add(new RectF(M, y, M + w, y + ROWP)); y += ROWP;
                } else {
                    float x = M + gc * (cellW + CG);
                    itemR.add(new RectF(x, y, x + cellW, y + cellH));
                    if (gc == 1) { y += cellH + CG; gc = 0; } else gc = 1;
                }
            }
            if (gc == 1) y += cellH + CG;
            if (items == null || items.length() == 0) y += 4 * ROWP;
            total = y + 1.5f * R;
            sy = Math.max(0, Math.min(maxY(), sy));
        }
        private void word(Canvas c, String s, Typeface tf, float size, int color, float x, float y, float spacing) {
            t2.setTypeface(tf); t2.setTextSize(size * R); t2.setColor(color); t2.setLetterSpacing(spacing); t2.setTextAlign(Paint.Align.LEFT);
            c.drawText(s, x, y, t2);
            t2.setLetterSpacing(0);
        }
        private void put(Canvas c, Bitmap b, RectF r, float rad) {
            if (b != null) c.drawBitmap(b, null, r, p2);
            else { p2.setColor(Ui.WHITE_7); GlassPanel.rr(c, r, rad, rad, p2); }
        }
        @Override protected void onDraw(Canvas c) {
            c.drawColor(GROUND);
            if (getWidth() == 0) return;
            lay();
            final int vw = getWidth(), vh = getHeight();
            if (setup) {
                word(c, "FOLLOW YOUR TEAMS", heavy, 2.6f, Color.WHITE, M + .4f * R, 6f * R, 0);
                if (setupL == null) {
                    t2.setTypeface(h.fReg); t2.setTextSize(1.35f * R); t2.setColor(Ui.WHITE_75); t2.setLetterSpacing(0);
                    setupL = new StaticLayout("Pick the sports and teams you follow. TopShelf shows their games, live scores, and which of your Live TV channels is showing each one.", new TextPaint(t2), Math.round(vw - 2 * M - .8f * R), Layout.Alignment.ALIGN_NORMAL, 1.3f, 0, false);
                }
                c.save(); c.translate(M + .4f * R, 7.6f * R); setupL.draw(c); c.restore();
                word(c, "Tap to pick your sports and teams", h.fSemi, 1.3f, GOLD, M + .4f * R, 9.6f * R + setupL.getHeight(), 0);
                return;
            }
            c.save(); c.translate(0, -sy);
            final String look = GlassPanel.look;
            // the scoreboard
            if (!feat.isEmpty() && feat.bottom > sy) {
                final JSONObject f = featured; final int w = Math.round(feat.width()), hh = Math.round(FEAT_H);
                Integer mine = playersIn.get(f.optString("k").split(":")[0]);
                put(c, pic("pf:" + look + ":" + f.optString("k") + ":" + f.optString("tv") + f.optBoolean("tvOn") + ":" + (mine == null ? 0 : mine) + ":" + w + ":" + (f.optLong("at") - System.currentTimeMillis()) / 300000L, new Pic() { @Override public Bitmap make() { return paintFeatP(f, w, hh); } }), feat, 1.4f * R);
            }
            // your teams
            if (!teamsBand.isEmpty() && teamsBand.bottom > sy && teamsBand.top - 3 * R < sy + vh) {
                word(c, "YOUR TEAMS", heavy, 1.1f, GOLD, M, teamsBand.top - .9f * R, .14f);
                final int w = Math.round(TEAM_W), hh = Math.round(TEAM_H);
                for (int i = 0; i < sideItems.size(); i++) {
                    float x = M + i * (TEAM_W + CG) - teamsX;
                    if (x > vw || x + TEAM_W < 0) continue;
                    final Side sd = sideItems.get(i);
                    String[] tw = teamWords(sd);
                    rf.set(x, teamsBand.top, x + TEAM_W, teamsBand.bottom);
                    put(c, pic("pt:" + look + ":" + sd.kind + ":" + tw[0] + ":" + tw[1] + ":" + tw[2], new Pic() { @Override public Bitmap make() { return paintTeamP(sd, w, hh); } }), rf, 1.1f * R);
                }
            }
            // the leagues
            if (!chipsBand.isEmpty() && chipsBand.bottom > sy && chipsBand.top < sy + vh) {
                int cur = tab.equals("Today") || tab.equals("Results") ? leagueSel : -1;
                float rad = SportsLook.ctrlRadius(CHIP_H), cy = chipsBand.centerY();
                for (int i = 0; i < chipXs.length - 1; i++) {
                    float x0 = chipXs[i] - chipsX, x1 = chipXs[i + 1] - CG - chipsX;
                    if (x0 > vw || x1 < 0) continue;
                    boolean lit = i == cur;
                    rf.set(x0, chipsBand.top, x1, chipsBand.bottom);
                    p2.setStyle(Paint.Style.FILL); p2.setColor(lit ? GlassPanel.selFill() : Ui.WHITE_7); GlassPanel.rr(c, rf, rad, rad, p2);
                    if (!lit) { p2.setStyle(Paint.Style.STROKE); p2.setStrokeWidth(Math.max(1, .08f * R)); p2.setColor(SportsLook.CHIP_EDGE); GlassPanel.rr(c, rf, rad, rad, p2); p2.setStyle(Paint.Style.FILL); }
                    float d = 2.4f * R, dx = x0 + .5f * R + d / 2;
                    p2.setColor(Color.WHITE); c.drawCircle(dx, cy, d / 2, p2);
                    Bitmap lb = i < rail.icons.size() ? rail.got.get(rail.icons.get(i)) : null;
                    if (lb != null) { float k = Math.min(d * .7f / lb.getWidth(), d * .7f / lb.getHeight()); rf.set(dx - lb.getWidth() * k / 2, cy - lb.getHeight() * k / 2, dx + lb.getWidth() * k / 2, cy + lb.getHeight() * k / 2); c.drawBitmap(lb, null, rf, p2); }
                    float tx = x0 + .5f * R + d + .7f * R;
                    word(c, chipName(i), h.fSemi, 1.2f, lit ? GlassPanel.selText() : SportsLook.ctrlText(false), tx, cy + .43f * R, rail.sp());
                    t2.setTypeface(h.fSemi); t2.setTextSize(1.2f * R); t2.setLetterSpacing(rail.sp());
                    float nw = t2.measureText(chipName(i));
                    int[] cn = rail.counts.get(i);
                    word(c, chipCount(i), cond, 1.1f, lit ? GlassPanel.selText() : cn[1] > 0 ? LIVE_C : TER, tx + nw + .7f * R, cy + .4f * R, .04f);
                }
            }
            // the games
            JSONArray items = rows.isEmpty() ? null : rows.get(0);
            if (!titles.isEmpty() && titleY > sy - 2 * R) {
                String tt = titles.get(0).toUpperCase(java.util.Locale.US);
                word(c, tt, heavy, 2f, Color.WHITE, M, titleY, .02f);
                t2.setTypeface(heavy); t2.setTextSize(2f * R); t2.setLetterSpacing(.02f);
                float tw = t2.measureText(tt);
                int games = 0, liveN = 0;
                if (items != null) for (int k = 0; k < items.length(); k++) { JSONObject g = items.optJSONObject(k); if (isGame(g)) { games++; if ("in".equals(g.optString("state"))) liveN++; } }
                if (games > 0) word(c, games + " game" + (games == 1 ? "" : "s") + (liveN > 0 && liveN < games ? " · " + liveN + " live" : ""), h.fReg, 1.2f, TER, M + tw + 1.2f * R, titleY, 0);
            }
            if (items == null || items.length() == 0) {
                String note = notes.isEmpty() ? "" : notes.get(0);
                if ("Loading…".equals(note)) { p2.setColor(Ui.WHITE_7); for (int k = 0; k < 4; k++) { rf.set(M, titleY + 1.3f * R + k * ROWP, vw - M, titleY + 1.3f * R + k * ROWP + ROWP - .6f * R); GlassPanel.rr(c, rf, R, R, p2); } }
                else word(c, NativeHome.touchWords(note), h.fMed, 1.2f, Ui.WHITE_60, M, titleY + 2.8f * R, 0);
            } else for (int i = 0; i < itemR.size() && i < items.length(); i++) {
                RectF r = itemR.get(i);
                if (r.bottom < sy) continue;
                if (r.top > sy + vh) break;
                final JSONObject it = items.optJSONObject(i);
                Integer mine = playersIn.get(it.optString("k").split(":")[0]);
                final int w = Math.round(r.width()), hh = Math.round(r.height());
                if (isGame(it)) put(c, pic("pr:" + look + ":" + it.optString("k") + ":" + it.optString("lg") + ":" + it.optString("tv") + it.optBoolean("tvOn") + it.optBoolean("bell") + ":" + (mine == null ? 0 : mine) + ":" + w, new Pic() { @Override public Bitmap make() { return paintRowP(it, w, hh); } }), r, R);
                else put(c, pic("card:" + look + ":" + it.optString("k") + ":" + it.optString("lg") + ":" + (mine == null ? 0 : mine), new Pic() { @Override public Bitmap make() { return paintCard(it); } }), r, 1.6f * R);
            }
            c.restore();
        }
        /** a finger at (x, y), this view's own pixels: "ok" when a game was chosen (OK opens its menu), "done" when the tap did it all */
        String tap(float x, float y) {
            if (getWidth() == 0) return null;
            lay();
            if (setup) { zone = "grid"; return "ok"; }
            float cy = y + sy;
            if (feat.contains(x, cy) && featured != null) {
                SportsData.Ev e = null;
                try { e = h.sportsData().find(featured.optString("k").split(":")[0]); } catch (Throwable ignored) { }
                float[] b = featBtns(featured, feat.width());
                float lx = x - feat.left, ly = cy - feat.top;
                if (e == null) { openPage(featured); return "done"; }
                if (b[1] > b[0] && lx >= b[0] - .4f * R && lx <= b[1] + .4f * R && ly >= b[4] - R) { h.sportsData().watch(e); return "done"; }
                float[] at = h.local(this, 0, 0);
                h.sportsData().details(e, new RectF(feat.left - at[0], feat.top - sy - at[1], feat.right - at[0], feat.bottom - sy - at[1]));
                return "done";
            }
            if (teamsBand.contains(x, cy)) {
                float v = x + teamsX - M; int i = (int) Math.floor(v / (TEAM_W + CG));
                if (v < 0 || i >= sideItems.size() || v - i * (TEAM_W + CG) > TEAM_W) return null;
                sideSel = i; sideOk();
                return "done";
            }
            if (chipsBand.contains(x, cy)) {
                float v = x + chipsX;
                for (int i = 0; i < chipXs.length - 1; i++) if (v >= chipXs[i] - CG / 2 && v < chipXs[i + 1] - CG / 2) { leagueSel = i; tab = railTab(); zone = "grid"; applySet(true); return "done"; }
                return null;
            }
            for (int i = 0; i < itemR.size(); i++) if (itemR.get(i).contains(x, cy)) { r = 0; cols.put(0, i); zone = "grid"; return "ok"; }
            return null;
        }
    }

    NativeSports(NativeHome host) {
        super(host.getContext());
        h = host; R = host.R; W = host.W; H = host.H; SW = host.SW;
        thumb = h.phone && h.portrait;
        if (thumb) setPadding(0, h.px(h.TOP), 0, 0);
        if (h.portrait) { HERO_H = 31f; SIDE_W = SW - 2 * PAD; sideY = HERO_Y + HERO_H + 1.6f; }
        setClipChildren(true);
        setBackgroundColor(GROUND);
        android.content.Context c = getContext();
        cond = SportsLook.cond(); heavy = SportsLook.heavy();

        bg = new ImageView(c);
        bg.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(bg, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // the score strip and the tabs
        chrome = new FrameLayout(c);
        chrome.setClipChildren(true);
        chrome.setAlpha(0f);
        addView(chrome, new LayoutParams(LayoutParams.MATCH_PARENT, h.px(thumb ? 4.8f : TABS_Y + 3.8f)));
        ribBox = new FrameLayout(c);
        ribBox.setClipChildren(true);
        ribBox.setBackgroundColor(GlassPanel.neon() ? 0xFF07050F : 0xFF05080B);
        ribBox.setVisibility(GONE);
        chrome.addView(ribBox, new LayoutParams(LayoutParams.MATCH_PARENT, h.px(RIB_H)));
        ribRun = new LinearLayout(c);
        for (int i = 0; i < 2; i++) {
            rib[i] = new ImageView(c);
            rib[i].setScaleType(ImageView.ScaleType.FIT_XY);
            ribRun.addView(rib[i], new LinearLayout.LayoutParams(1, h.px(RIB_H)));
        }
        ribBox.addView(ribRun, new LayoutParams(1, h.px(RIB_H)));
        TextView ribLab = h.text(heavy, 1.2f, GROUND);
        ribLab.setText("SCORES"); ribLab.setLetterSpacing(.1f); ribLab.setGravity(Gravity.CENTER_VERTICAL);
        ribLab.setPadding(h.px(1.6f), 0, h.px(1.6f), 0);
        ribLab.setBackgroundColor(GOLD);
        ribBox.addView(ribLab, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        View ribEdge = new View(c); ribEdge.setBackgroundColor(EDGE);
        ribBox.addView(ribEdge, new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, h.px(.08f)), Gravity.BOTTOM));
        tline = new LinearLayout(c);
        tline.setGravity(Gravity.CENTER_VERTICAL);
        tabRow = new LinearLayout(c);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        if (GlassPanel.neon() && !thumb) {      // (Neon Grid on the TV: the terminal prompt before the tabs)
            TextView ttl = h.text(h.fDisp, 2.4f, Color.WHITE); ttl.setText("SPORTS"); ttl.setLetterSpacing(.1f); ttl.setShadowLayer(1.2f * R, 0, 0, 0x73FF2E97);
            LinearLayout.LayoutParams tl0 = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); tl0.rightMargin = h.px(1.6f);
            tline.addView(ttl, tl0);
            TextView pr = h.text(h.fMono, Ui.TEXT_M, Color.WHITE);
            pr.setText(NeonHome.shortPrompt("~/sports", "", false));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); pl.rightMargin = h.px(1.2f);
            tline.addView(pr, pl);
        }
        tline.addView(tabRow, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        liveChip = h.text(heavy, 1.15f, SportsLook.ON_LIVE);
        liveChip.setLetterSpacing(.1f);
        liveChip.setPadding(h.px(.8f), h.px(.2f), h.px(.8f), h.px(.2f));
        GradientDrawable lc = GlassPanel.gd(); lc.setCornerRadius(.4f * R); lc.setColor(LIVE_C); liveChip.setBackground(lc);
        if (GlassPanel.neon()) { liveChip.setTypeface(h.fMono); liveChip.setTextColor(Color.WHITE); liveChip.setLetterSpacing(.04f); }      // (Neon Grid: "[● 3 LIVE]" in the terminal's face)
        liveChip.setVisibility(GONE);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); ll.leftMargin = h.px(1.2f);
        tline.addView(liveChip, ll);
        updated = h.text(GlassPanel.neon() ? h.fMono : h.fReg, Ui.TEXT_M, TER);      // (Neon Grid: the time in the terminal's face)
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); ul.leftMargin = h.px(1.4f);
        tline.addView(updated, ul);
        chrome.addView(tline, h.at(thumb ? 1.2f : PAD, thumb ? .9f : TABS_Y, thumb ? h.px(170) : LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));      // (a phone: room for every tab; they slide)
        if (thumb) { chrome.setBackgroundColor(GROUND); updated.setVisibility(GONE); }

        // the scoreboard (two pictures crossfading)
        for (int i = 0; i < 2; i++) {
            hero[i] = new ImageView(c);
            hero[i].setScaleType(ImageView.ScaleType.FIT_XY);
            hero[i].setAlpha(0f);
            addView(hero[i], h.at(PAD, HERO_Y, h.px(SW - 2 * PAD), h.px(HERO_H)));
        }
        // your teams (and your fantasy team), beside the scoreboard
        side = new ImageView(c);
        side.setScaleType(ImageView.ScaleType.FIT_XY);
        side.setVisibility(GONE);
        addView(side, h.at(SW - PAD - SIDE_W, sideY, h.px(SIDE_W), h.px(HERO_H)));
        // the leagues, as chips (the one you're in is lit)
        rail = new Rail(c);
        addView(rail, h.at(0, RAIL_Y, LayoutParams.MATCH_PARENT, h.px(4.4f)));

        setupTitle = h.text(heavy, 3.2f, Color.WHITE);
        setupTitle.setText("FOLLOW YOUR TEAMS"); setupTitle.setPadding(0, 0, h.px(.7f), 0); setupTitle.setVisibility(GONE);
        if (GlassPanel.neon()) { setupTitle.setTypeface(h.fDisp); setupTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 2.8f * R); setupTitle.setLetterSpacing(.08f); }      // (Neon Grid: the display face)
        addView(setupTitle, h.at(PAD, 14, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        setupSub = h.text(h.fReg, Ui.TEXT_L, Ui.WHITE_75);
        setupSub.setText("Pick the sports and teams you follow. TopShelf shows their games, live scores, and which of your Live TV channels is showing each one.");
        setupSub.setLineSpacing(0, 1.3f); setupSub.setVisibility(GONE);
        addView(setupSub, h.at(PAD, 18.6f, h.px(60), LayoutParams.WRAP_CONTENT));

        rowsBox = new FrameLayout(c);
        rowsBox.setClipChildren(true);
        addView(rowsBox, h.at(0, ROWS_Y, LayoutParams.MATCH_PARENT, H - h.px(ROWS_Y)));
        rowsIn = new FrameLayout(c);
        rowsIn.setClipChildren(false);
        rowsBox.addView(rowsIn, new LayoutParams(LayoutParams.MATCH_PARENT, h.px(400)));
        if (thumb) {
            phone = new PhoneView(c);
            LayoutParams pl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT); pl.topMargin = h.px(4.8f); pl.bottomMargin = h.px(h.BOT);
            addView(phone, pl);
        }
        ring = new SportsLook.Focus(c, R);
        addView(ring, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (thumb) ring.setVisibility(GONE);
        // Standings (its own tab): over the scoreboard, cards and leagues, under the tabs
        standings = new StandingsView(h);
        standings.setBackgroundColor(GROUND);
        standings.setVisibility(GONE);
        LayoutParams stl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT); stl.topMargin = h.px(thumb ? 4.8f : HERO_Y - 1.2f);
        addView(standings, stl);
        standings.onTables = new Runnable() { @Override public void run() {
            // (where your teams and the scoreboard's teams stand has just arrived: paint those again)
            if (data.optBoolean("setup") || allRows.isEmpty()) return;
            if (!sideItems.isEmpty()) paintSide();
            main().removeCallbacks(heroLater); main().post(heroLater);
        } };
        order();

        h.imgs.make("sportsbg:" + W + "x" + H, new HomeImages.Maker() { @Override public Bitmap make() { return bakeBg(); } }, new HomeImages.Done() {
            @Override public void done(Bitmap b) {
                if (b == null) return;
                glassL = Blur.glass(b, 4, 2, 1.9f, 1.06f); glassF = Blur.glass(b, 8, 3, 1.7f, 1f);
                if (shown) h.setTabGlass(glassL, glassF);
            }
        });
        if (GlassPanel.neon() && !thumb) { scan = new NeonHome.ScanBar(c); addView(scan, new LayoutParams(LayoutParams.MATCH_PARENT, h.px(9))); }
    }
    private NeonHome.ScanBar scan;      // (Neon Grid on the TV: the rolling scan bar)

    // ================================================================== showing

    private Bitmap glassL, glassF;
    /* (Fading out, the tab is drawn once into a layer and that layer faded. Fading in, it's drawn piece by
       piece at the fading strength: its cards are still arriving then, and each spoilt a layer.) */
    void show() {
        shown = true;
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(Ui.SLIDE).start();     // (no ready-made picture: see hasOverlappingRendering)
        chrome.animate().cancel();
        chromeOn = h.barsHiddenNow() || h.portrait;
        chrome.setAlpha(chromeOn ? 1f : 0f);
        placeRing(false);
        h.sportsData().setOn(true);
        removeCallbacks(fyTick); postDelayed(fyTick, 2000);
        ribStart();
        if (scan != null) scan.run(true, h.H);
        if (GlassPanel.neon() && !thumb) postDelayed(new Runnable() { @Override public void run() {      // (one half-size picture per version, to check the look off the TV)
            if (!shown || getWidth() <= 0) return;
            if (h.bridge.picWanted("neon-sports")) try { Bitmap b = Bitmap.createBitmap(getWidth() / 2, getHeight() / 2, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); c.drawColor(SportsLook.GROUND); c.scale(.5f, .5f); draw(c); h.bridge.reportPic("neon-sports", b); } catch (Throwable ignored) { }
        } }, 7000);
        // the bars' glass: blurred once when the backdrop was made (not again on every visit), and changed over
        // once the tab has faded in (both at once made the switch the heaviest moment on the graphics chip)
        postDelayed(new Runnable() { @Override public void run() { if (shown && glassL != null) h.setTabGlass(glassL, glassF); } }, 400);
    }
    void hide() {
        shown = false;
        removeCallbacks(fyTick);
        ribStop();
        if (scan != null) scan.run(false, 0);
        h.sportsData().setOn(false);
        animate().alpha(0f).setDuration(Ui.BASE).withLayer().withEndAction(new Runnable() { @Override public void run() { if (!shown) setVisibility(INVISIBLE); } }).start();
    }
    boolean shownNow() { return shown; }
    /** the self-check: the Standings tab, as choosing it with the remote does */
    boolean selfCheckStandings() { if (!tabs.contains("Standings")) return false; tab = "Standings"; zone = "grid"; applySet(false); return true; }
    boolean standingsShown() { return standings.shownNow(); }
    /** the app's bars went up (or stepped aside): the score strip and the tabs take their place while you're in the tab */
    void barsHidden(boolean hide) {
        if (h.portrait) return;            // (upright, the tab bar is at the bottom: the strip and tabs stay)
        chrome.animate().cancel();
        chrome.animate().alpha(hide ? 1f : 0f).setDuration(hide ? Ui.SLIDE : Ui.FAST).start();
        chromeOn = hide;
        placeRing(true);
    }


    /* "My fantasy team": your players' cards, first on the tab (made here, from the fantasy alerts' data);
       the page's rows come after it, so a page row's number is one less than ours */
    private String pageJson = "{}", fyKeys = "";
    private int off;                  // 1 while the fantasy row is there
    private JSONArray fyRow() { Fantasy f = h.act.fantasy; return f == null ? new JSONArray() : f.sportsRow(); }
    private static String keys(JSONArray a) { StringBuilder b = new StringBuilder(); for (int i = 0; i < a.length(); i++) b.append(a.optJSONObject(i).optString("k")).append('|'); return b.toString(); }
    private final Runnable fyTick = new Runnable() { @Override public void run() {
        if (!shown) return;
        String k = keys(fyRow());
        if (!k.equals(fyKeys)) setData(pageJson);
        postDelayed(this, 15000);
    } };

    /** the rows, from the page */
    void setData(String json) {
        try { data = new JSONObject(json); pageJson = json; } catch (Exception e) { return; }
        allRows.clear(); allTitles.clear(); allNotes.clear(); resRows.clear();
        JSONArray fy = data.optBoolean("setup") ? new JSONArray() : fyRow();
        fyKeys = keys(fy);
        off = fy.length() > 0 ? 1 : 0;
        if (off == 1) { allRows.add(fy); allTitles.add("My fantasy team"); allNotes.add(""); }
        JSONArray rs = data.optJSONArray("rows");
        liveIdx = -1; mineIdx = -1;
        if (rs != null) for (int i = 0; i < rs.length(); i++) {
            JSONObject o = rs.optJSONObject(i);
            String t = o.optString("title"), tl = t.toLowerCase(java.util.Locale.US);
            if (tl.startsWith("live now")) liveIdx = allRows.size();
            else if (tl.startsWith("my teams")) mineIdx = allRows.size();
            if (o.optBoolean("res")) resRows.add(allRows.size());
            allRows.add(o.optJSONArray("items") == null ? new JSONArray() : o.optJSONArray("items"));
            allTitles.add(t); allNotes.add(o.optString("note"));
        }
        int live = data.optInt("live");
        liveChip.setText(GlassPanel.neon() ? "[● " + live + " LIVE]" : "● " + live + " LIVE");
        liveChip.setVisibility(live > 0 ? VISIBLE : GONE);
        updated.setText(data.optString("updated"));
        boolean setup = data.optBoolean("setup");
        setupTitle.setVisibility(setup ? VISIBLE : GONE); setupSub.setVisibility(setup ? VISIBLE : GONE);
        playersIn.clear();
        if (off == 1) { JSONArray f = allRows.get(0); for (int i = 0; i < f.length(); i++) { JSONObject x = f.optJSONObject(i); if (x != null && !x.optString("gameId").isEmpty() && !x.optBoolean("bench")) { Integer n = playersIn.get(x.optString("gameId")); playersIn.put(x.optString("gameId"), n == null ? 1 : n + 1); } } }
        // your teams beside the scoreboard (which is narrower while they're there)
        buildSide(setup);
        boolean sideOn = !sideItems.isEmpty();
        float heroW = sideOn && !h.portrait ? SW - 2 * PAD - SIDE_W - SIDE_GAP : SW - 2 * PAD;
        if (h.portrait) {
            // stacked: your teams under the scoreboard, then the leagues, then the games
            float sh = sideOn ? sideH() : 0;
            LayoutParams sl = (LayoutParams) side.getLayoutParams(); if (sl.height != h.px(Math.max(1, sh))) { sl.height = h.px(Math.max(1, sh)); side.setLayoutParams(sl); sideKey = ""; }
            RAIL_Y = sideY + sh + (sideOn ? 1f : 0);
            ROWS_Y = RAIL_Y + 4.8f;
            LayoutParams rl = (LayoutParams) rail.getLayoutParams(); rl.topMargin = h.px(RAIL_Y); rail.setLayoutParams(rl);
            LayoutParams bl = (LayoutParams) rowsBox.getLayoutParams(); bl.topMargin = h.px(ROWS_Y); bl.height = H - h.px(ROWS_Y); rowsBox.setLayoutParams(bl);
        }
        for (View v : new View[] { hero[0], hero[1] }) { LayoutParams lp = (LayoutParams) v.getLayoutParams(); int nw = h.px(heroW); if (lp.width != nw) { lp.width = nw; v.setLayoutParams(lp); heroKey = ""; } }
        heroWidth = heroW;
        side.setVisibility(sideOn ? VISIBLE : GONE);
        if (sideOn) paintSide();
        // the tabs there's something for
        tabs.clear();
        if (liveIdx >= 0) tabs.add("Live Now");
        tabs.add("Today");
        if (mineIdx >= 0) tabs.add("My Teams");
        if (off == 1) tabs.add("Fantasy");
        if (!resRows.isEmpty()) tabs.add("Results");
        tabs.add("Standings");
        if (!tabs.contains(tab)) tab = tabs.get(0);
        String wasLg = rail.lgAt(leagueSel);
        rail.rebuild();
        int lgNow = rail.indexOf(wasLg);                 // (the league you were on, wherever it is now)
        if (lgNow >= 0) leagueSel = lgNow;
        if (leagueSel >= rail.count()) leagueSel = 0;
        paintRibbon();
        applySet(false);
    }

    /* your teams: each team you follow once, at its most interesting game (live, then the next one, then the
       last result), up to four (three when your fantasy team takes the last place) */
    private void buildSide(boolean setup) {
        sideItems.clear();
        if (setup) return;
        JSONObject fyTeam = null;
        if (off == 1) { JSONArray f = allRows.get(0); for (int i = 0; i < f.length(); i++) { JSONObject x = f.optJSONObject(i); if (x != null && x.optBoolean("fyTeam")) fyTeam = x; } }
        int max = off == 1 ? 3 : 4;
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (mineIdx >= 0) {
            JSONArray a = allRows.get(mineIdx);
            for (int i = 0; i < a.length() && sideItems.size() < max; i++) {
                JSONObject g = a.optJSONObject(i);
                JSONArray ts = g == null ? null : g.optJSONArray("teams");
                if (ts == null || ts.length() < 2 || g.optBoolean("edit") || g.optBoolean("card")) continue;
                for (int k = 0; k < ts.length() && sideItems.size() < max; k++) {
                    JSONObject t = ts.optJSONObject(k);
                    if (t != null && t.optBoolean("fav") && seen.add(g.optString("lg") + "|" + t.optString("full"))) sideItems.add(new Side("team", t, g, k));
                }
            }
        }
        if (off == 1) sideItems.add(new Side("fy", fyTeam, null, 0));
        if (sideItems.isEmpty()) sideItems.add(new Side("edit", null, null, 0));
        if (sideSel >= sideItems.size()) sideSel = sideItems.size() - 1;
    }

    // ================================================================== the score strip

    private String ribKey = "";
    /** the strip's games: live ones (your teams' first), then today's still to come, then the latest finals */
    private void paintRibbon() {
        if (thumb) return;                     // (a phone: no score strip, the list has every score)
        List<JSONObject> live = new ArrayList<>(), pre = new ArrayList<>(), fin = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        long now = System.currentTimeMillis();
        for (int k = off; k < allRows.size(); k++) {
            JSONArray a = allRows.get(k);
            for (int i = 0; i < a.length(); i++) {
                JSONObject g = a.optJSONObject(i);
                JSONArray ts = g == null ? null : g.optJSONArray("teams");
                if (ts == null || ts.length() < 2 || g.optBoolean("edit") || g.optBoolean("fy")) continue;
                if (!seen.add(g.optString("k").split(":")[0])) continue;
                String s = g.optString("state");
                long at = g.optLong("at");
                if (s.equals("in")) live.add(g);
                else if (s.equals("pre") && at - now < 20 * 3600000L) pre.add(g);
                else if (s.equals("post") && now - at < 16 * 3600000L) fin.add(g);
            }
        }
        java.util.Collections.sort(pre, new java.util.Comparator<JSONObject>() { @Override public int compare(JSONObject a, JSONObject b) { return Long.compare(a.optLong("at"), b.optLong("at")); } });
        java.util.Collections.sort(fin, new java.util.Comparator<JSONObject>() { @Override public int compare(JSONObject a, JSONObject b) { return Long.compare(b.optLong("at"), a.optLong("at")); } });
        final List<JSONObject> all = new ArrayList<>(live); all.addAll(pre); all.addAll(fin);
        while (all.size() > 40) all.remove(all.size() - 1);
        StringBuilder kb = new StringBuilder();
        for (JSONObject g : all) kb.append(g.optString("k")).append('|');
        final String key = kb.toString();
        if (key.equals(ribKey)) return;
        ribKey = key;
        if (all.isEmpty()) { ribStop(); ribBox.setVisibility(GONE); ribW = 0; return; }
        painter.execute(new Runnable() { @Override public void run() {
            final Bitmap b = paintRib(all);
            main().post(new Runnable() { @Override public void run() { if (key.equals(ribKey) && b != null) ribApply(b); } });
        } });
    }
    private float ribLabelW() { return measure("SCORES", heavy, 1.2f, .1f) + 3.2f * R; }
    private Bitmap paintRib(List<JSONObject> items) {
        int hh = h.px(RIB_H);
        float x = ribLabelW();
        for (JSONObject g : items) { float nx = ribSeg(null, g, x, hh); if (nx > 7800) break; x = nx; }
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(x)), hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(GlassPanel.neon() ? 0xFF07050F : 0xFF05080B);
        float x2 = ribLabelW();
        for (JSONObject g : items) { float nx = ribSeg(null, g, x2, hh); if (nx > x + 1) break; ribSeg(c, g, x2, hh); x2 = nx; }
        b.setHasAlpha(false);
        return b;
    }
    /** one game on the strip ("NFL  ● CAR 10  ● GB 14  Q2 4:12"); measures only when there's no canvas */
    private float ribSeg(Canvas c, JSONObject g, float x, int hh) {
        float y = hh / 2f + .5f * R;
        JSONArray ts = g.optJSONArray("teams");
        String st = g.optString("state");
        boolean live = st.equals("in"), post = st.equals("post"), fight = g.optBoolean("card");
        x += 1.7f * R;
        String lg = g.optString("lgName");
        if (lg.length() > 8) lg = g.optString("lg");
        lg = lg.toUpperCase(java.util.Locale.US);
        Typeface mf = GlassPanel.neon() ? h.fMono : cond;      // (Neon Grid: the league and the clock in the terminal's face)
        if (c != null) text(c, lg, mf, 1.0f, DIMTXT, x, y - .05f * R, Paint.Align.LEFT, .06f);
        x += measure(lg, mf, 1.0f, .06f) + 1f * R;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 2; i++) {
            JSONObject t = ts.optJSONObject(i);
            String ab = fight ? t.optString("name") : abbr(t);
            if (c != null) { p.setColor(teamCol(t, 0xFF3A4A66)); c.drawCircle(x + .38f * R, y - .45f * R, .38f * R, p); }
            x += 1.1f * R;
            boolean dim = post && !t.optBoolean("winner") && !fight;
            if (c != null) text(c, ab, cond, 1.4f, t.optBoolean("fav") ? GOLD : dim ? SUB : Color.WHITE, x, y, Paint.Align.LEFT, 0);
            x += measure(ab, cond, 1.4f, 0) + .55f * R;
            String sc = t.optString("score");
            if ((live || post) && !fight && !sc.isEmpty()) {
                if (c != null) text(c, sc, heavy, 1.45f, dim ? SUB : Color.WHITE, x, y, Paint.Align.LEFT, 0);
                x += measure(sc, heavy, 1.45f, 0) + 1.1f * R;
            } else x += .5f * R;
        }
        String s = live ? (g.optString("per") + " " + g.optString("clock")).trim() : post ? "FINAL" : g.optString("when").replaceFirst("^Today ", "");
        if (live && s.isEmpty()) s = "LIVE";
        s = s.toUpperCase(java.util.Locale.US);
        if (c != null) text(c, s, mf, 1.15f, live ? LIVE_C : post ? DIMTXT : SUB, x, y, Paint.Align.LEFT, .03f);
        x += measure(s, mf, 1.15f, .03f) + 1.7f * R;
        if (c != null) { p.setColor(EDGE); c.drawRect(x - Math.max(1, .08f * R), 0, x, hh, p); }
        return x;
    }
    private void ribApply(Bitmap b) {
        ribW = b.getWidth();
        boolean scroll = ribW > W;
        for (int i = 0; i < 2; i++) {
            rib[i].setImageBitmap(b);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) rib[i].getLayoutParams(); lp.width = ribW; rib[i].setLayoutParams(lp);
        }
        rib[1].setVisibility(scroll ? VISIBLE : GONE);
        LayoutParams rl = (LayoutParams) ribRun.getLayoutParams(); rl.width = scroll ? 2 * ribW : ribW; ribRun.setLayoutParams(rl);
        ribBox.setVisibility(VISIBLE);
        ribStart();
    }
    /* the strip slides left at a reading pace and wraps round (it carries on where it was when the scores change) */
    private void ribStart() {
        long at = ribAnim != null ? ribAnim.getCurrentPlayTime() : 0;
        ribStop();
        if (!shown || ribW <= W) { ribRun.setTranslationX(0); return; }
        ribAnim = ObjectAnimator.ofFloat(ribRun, "translationX", 0f, -ribW);
        long dur = (long) (ribW / (4.4f * R) * 1000);
        ribAnim.setDuration(dur);
        ribAnim.setInterpolator(new LinearInterpolator());
        ribAnim.setRepeatCount(ValueAnimator.INFINITE);
        ribAnim.start();
        if (at > 0) ribAnim.setCurrentPlayTime(at % dur);
    }
    private void ribStop() { if (ribAnim != null) { ribAnim.cancel(); ribAnim = null; } }

    /** the games the tab (and league) picks, as the one row on screen */
    private void applySet(boolean smooth) {
        if (tab.equals("Standings")) { standings.show(); order(); } else standings.hide();
        String curKey = curItem() != null ? curItem().optString("k").split(":")[0] : null;
        // (the leagues are for today's games, or on Results for the games played: the same league kept when it's in both)
        if (rail.results != tab.equals("Results")) { String was = rail.lgAt(leagueSel); rail.rebuild(); int at = rail.indexOf(was); leagueSel = at >= 0 ? at : 0; }
        int idx = tab.equals("Live Now") ? liveIdx : tab.equals("My Teams") ? mineIdx : tab.equals("Fantasy") ? (off == 1 ? 0 : -1) : rail.rowOf(leagueSel);
        boolean same = idx == curSet;
        curSet = idx;
        rows.clear(); titles.clear(); notes.clear();
        if (idx >= 0 && idx < allRows.size()) {
            rows.add(allRows.get(idx));
            String t = tab.equals("Live Now") ? "Live now" : tab.equals("My Teams") ? "My teams" : tab.equals("Fantasy") ? "My fantasy team" : allTitles.get(idx);
            titles.add(t); notes.add(allNotes.get(idx));
        } else if (tab.equals("Today")) { rows.add(new JSONArray()); titles.add("Today"); notes.add("Pick your sports and teams — OK on Today"); }
        else if (tab.equals("Results")) { rows.add(new JSONArray()); titles.add("Results"); notes.add("No finished games in the last week"); }
        r = 0;
        if (!same) { cols.clear(); scrolls.clear(); }
        else if (curKey != null && !rows.isEmpty()) {
            JSONArray it = rows.get(0);
            for (int c = 0; c < it.length(); c++) if (it.optJSONObject(c).optString("k").split(":")[0].equals(curKey)) { cols.put(0, c); break; }
        }
        if (!rows.isEmpty()) { Integer c = cols.get(0); if (c != null && c >= rows.get(0).length()) cols.put(0, Math.max(0, rows.get(0).length() - 1)); }
        // the scoreboard's game: the one you're on, or the best live one
        if (featured == null || !stillThere(featured)) featured = bestGame();
        drawTabs();
        rebuildRows();
        focus(smooth);
        if (thumb && phone != null) phone.invalidate();
    }
    private boolean stillThere(JSONObject g) {
        String id = g.optString("k").split(":")[0];
        for (JSONArray a : allRows) for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("k").split(":")[0].equals(id)) { featured = a.optJSONObject(i); return true; }
        return false;
    }
    /** a live game (your teams' first), else the next game coming up */
    private JSONObject bestGame() {
        for (int idx : new int[] { liveIdx, mineIdx }) if (idx >= 0) { JSONArray a = allRows.get(idx); for (int i = 0; i < a.length(); i++) { JSONObject g = a.optJSONObject(i); if (g.optJSONArray("teams") != null && !g.optBoolean("edit")) return g; } }
        for (int k = off; k < allRows.size(); k++) { JSONArray a = allRows.get(k); for (int i = 0; i < a.length(); i++) { JSONObject g = a.optJSONObject(i); if (g.optJSONArray("teams") != null && !g.optBoolean("edit") && !"post".equals(g.optString("state"))) return g; } }
        return null;
    }
    private void drawTabs() {
        tabRow.removeAllViews();
        boolean air = GlassPanel.airLike();
        int hh = h.px(SportsLook.CTRL_H);
        for (int i = 0; i < tabs.size(); i++) {
            String t = tabs.get(i);
            boolean sel = t.equals(tab);
            TextView v = h.text(h.fSemi, SportsLook.T_CTRL, SportsLook.ctrlText(sel));
            if (air) { v.setAllCaps(true); v.setLetterSpacing(.05f); }
            v.setText(t);
            v.setGravity(Gravity.CENTER);
            v.setPadding(h.px(SportsLook.CTRL_PAD), 0, h.px(SportsLook.CTRL_PAD), 0);
            GradientDrawable g = GlassPanel.gd(); g.setCornerRadius(SportsLook.ctrlRadius(hh)); g.setColor(sel ? GlassPanel.selFill() : Ui.WHITE_7);
            if (!sel) g.setStroke(Math.max(1, h.px(.08f)), SportsLook.CHIP_EDGE);
            v.setBackground(g);
            if (GlassPanel.neon()) {      // Neon Grid: the tab you're in lit cyan with dark words; the others a cyan outline
                v.setBackground(sel ? new GlassPanel.Chamfer(GlassPanel.NEON_CYAN, 0, 0) : new GlassPanel.Chamfer(0x66120A26, 0x8019E6FF, Math.max(1, h.px(.08f))));
                v.setTextColor(sel ? 0xFF05060C : 0xFFEAF6FF); v.setLetterSpacing(.12f);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, hh); lp.rightMargin = h.px(.8f);
            tabRow.addView(v, lp);
        }
        standings.remote(!zone.equals("tabs"));
        // (the ring goes round the tab once it has been laid out)
        ringTries = 0;
        removeCallbacks(ringLater); post(ringLater);
    }
    private float heroWidth;
    private String bgFor = "";
    private void paintBg(final JSONObject g) {
        final String key = g == null ? "" : g.optString("k").split(":")[0];
        if (key.equals(bgFor)) return;
        bgFor = key;
        painter.execute(new Runnable() { @Override public void run() {
            int w = 320, hh = 180;
            int c1 = 0xFF0B3A52, c2 = 0xFF5A1020;
            JSONArray ts = g == null ? null : g.optJSONArray("teams");
            if (ts != null && ts.length() >= 2) { c1 = parse(ts.optJSONObject(0).optString("color"), c1); c2 = parse(ts.optJSONObject(1).optString("color"), c2); }
            Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(GROUND);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(w * .18f, hh * .3f, w * .5f, alpha(dark(c1), .42f), alpha(dark(c1), 0), Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p);
            p.setShader(new RadialGradient(w * .82f, hh * .2f, w * .42f, alpha(dark(c2), .36f), alpha(dark(c2), 0), Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p);
            p.setShader(new LinearGradient(0, hh * .45f, 0, hh, GlassPanel.neon() ? 0x0007050F : 0x0006070C, GlassPanel.neon() ? 0xF207050F : 0xF206070C, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p);
            final Bitmap out = b;
            main().post(new Runnable() { @Override public void run() {
                if (!key.equals(bgFor)) return;
                bg.setImageBitmap(out);
                bg.setAlpha(.0f); bg.animate().alpha(1f).setDuration(Ui.SLOW).start();
            } });
        } });
    }
    /** a team colour taken down to a deep tone for the backdrop */
    private static int dark(int c) { float[] hsv = new float[3]; Color.colorToHSV(c, hsv); hsv[2] = Math.min(hsv[2], .38f); hsv[1] = Math.min(1f, hsv[1] * .9f); return Color.HSVToColor(hsv); }
    /* Where each team stands ("2nd in AFC East", "1 GB"), from Standings' own tables: looked up here (the main
       thread) for the teams about to be painted, read by the painter. Asking also fetches a league's tables when
       they aren't here yet; the scoreboard and your-teams cards are painted again when they arrive. */
    private final Map<String, String[]> places = new java.util.concurrent.ConcurrentHashMap<>();
    /** looks up both teams of a game; returns what was found, as part of a picture's key */
    private String placesOf(JSONObject g) {
        JSONArray ts = g == null ? null : g.optJSONArray("teams");
        if (ts == null || ts.length() != 2 || g.optBoolean("card") || g.optBoolean("fy")) return "";
        String lg = g.optString("lg");
        if (lg.isEmpty()) return "";
        standings.want(lg);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 2; i++) {
            String id = ts.optJSONObject(i).optString("id");
            String[] pl = standings.place(lg, id);
            if (pl == null) places.remove(lg + ":" + id); else { places.put(lg + ":" + id, pl); b.append(pl[0]).append(pl[1]); }
            b.append('/');
        }
        return b.toString();
    }
    /** a team's line under its name: its record and where it stands, as much as fits ("★" first for a team of yours) */
    private String subLine(JSONObject g, JSONObject t, Typeface tf, float size, float maxW) {
        String rec = t.optString("rec");
        boolean fav = t.optBoolean("fav");
        String[] pl = places.get(g.optString("lg") + ":" + t.optString("id"));
        if (pl == null) return fav ? (rec.isEmpty() ? "★ YOUR TEAM" : rec + "  ·  ★ YOUR TEAM") : rec;
        String a = (fav ? "★ " : "") + (rec.isEmpty() ? "" : rec + "  ·  ") + pl[0];
        String b = pl[1].isEmpty() ? a : a + "  ·  " + pl[1];
        return measure(b, tf, size, 0) <= maxW ? b : a;
    }
    /** your starters in each game (ESPN's id → how many) */
    private final Map<String, Integer> playersIn = new HashMap<>();

    private JSONObject curItem() {
        if (r >= rows.size()) return null;
        JSONArray it = rows.get(r);
        int c = col(r);
        return c < it.length() ? it.optJSONObject(c) : null;
    }
    private int col(int row) { Integer c = cols.get(row); return c == null ? 0 : c; }
    private float scroll(int row) { Float s = scrolls.get(row); return s == null ? 0 : s; }

    // ================================================================== rows

    private final Map<Integer, FrameLayout> stripOf = new HashMap<>();
    private void rebuildRows() {
        if (thumb) { if (phone != null) phone.invalidate(); return; }
        rowsIn.removeAllViews();
        stripOf.clear();
        cardViews.clear();
        focused = null;
        for (int i = 0; i < rows.size(); i++) {
            FrameLayout row = new FrameLayout(getContext());
            row.setClipChildren(false);
            rowsIn.addView(row, h.at(0, i * ROW_H, LayoutParams.MATCH_PARENT, h.px(ROW_H)));
            if (!titles.get(i).isEmpty()) {
                TextView t = h.text(heavy, 2.2f, Color.WHITE);
                t.setLetterSpacing(.02f);
                int live = 0; JSONArray ri = rows.get(i); for (int k = 0; k < ri.length(); k++) if ("in".equals(ri.optJSONObject(k).optString("state"))) live++;
                int games = 0; for (int k = 0; k < ri.length(); k++) if (ri.optJSONObject(k).optJSONArray("teams") != null && !ri.optJSONObject(k).optBoolean("fy")) games++;
                String sub = games > 0 ? "   " + games + " game" + (games == 1 ? "" : "s") + (live > 0 && live < games ? " · " + live + " live" : "") : "";
                String tt = titles.get(i).toUpperCase(java.util.Locale.US);
                android.text.SpannableString ss = new android.text.SpannableString(tt + sub);
                if (!sub.isEmpty()) { ss.setSpan(new android.text.style.AbsoluteSizeSpan(Math.round(1.3f * R)), tt.length(), ss.length(), 0); ss.setSpan(new android.text.style.ForegroundColorSpan(TER), tt.length(), ss.length(), 0); }
                t.setText(ss); t.setPadding(0, 0, h.px(.5f), 0);
                if (GlassPanel.neon()) {      // Neon Grid: "— NHL TONIGHT  ~/sports/nhl", a magenta dash, the folder in mono cyan
                    t.setText(NeonHome.heading(titles.get(i), "~/sports", h.fMono));
                    t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 1.7f * R); t.setLetterSpacing(.14f);
                    android.graphics.drawable.ColorDrawable dash = new android.graphics.drawable.ColorDrawable(GlassPanel.NEON_MAGENTA);
                    dash.setBounds(0, 0, h.px(1.4f), h.px(.3f));
                    t.setCompoundDrawables(dash, null, null, null); t.setCompoundDrawablePadding(h.px(.9f));
                }
                row.addView(t, h.at(PAD, .4f, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            }
            if (rows.get(i).length() == 0) {
                if ("Loading…".equals(notes.get(i))) {
                    // (the games are on their way: the shapes of their cards)
                    Skel sk = new Skel(getContext(), 5, CW * R, CH * R, GAP * R, 1.6f * R, R, false);
                    row.addView(sk, h.at(PAD, 3.4f, sk.wide(), sk.tall()));
                    continue;
                }
                TextView n = h.text(h.fMed, Ui.TEXT_S, Ui.WHITE_60); n.setText(notes.get(i));
                row.addView(n, h.at(PAD, 3.2f, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
                continue;
            }
            FrameLayout strip = new FrameLayout(getContext());
            strip.setClipChildren(false);
            row.addView(strip, h.at(0, 3.4f, h.px(PAD * 2 + rows.get(i).length() * (CW + GAP)), h.px(CH + 2)));
            strip.setTranslationX(-h.px(scroll(i)));
            stripOf.put(i, strip);
        }
        LayoutParams lp = (LayoutParams) rowsIn.getLayoutParams(); lp.height = h.px(rows.size() * ROW_H + 30); rowsIn.setLayoutParams(lp);
        syncCards();
    }

    /** cards exist for what's near the screen */
    private void syncCards() {
        if (thumb) return;
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (int i = Math.max(0, r - 1); i <= Math.min(rows.size() - 1, r + 2); i++) {
            FrameLayout strip = stripOf.get(i);
            if (strip == null) continue;
            JSONArray it = rows.get(i);
            int first = (int) Math.floor(scroll(i) / (CW + GAP));
            for (int c = Math.max(0, first - 1); c <= Math.min(it.length() - 1, first + 5); c++) {
                String key = i + ":" + c;
                keep.add(key);
                if (cardViews.containsKey(key)) continue;
                CardView v = new CardView(it.optJSONObject(c));
                cardViews.put(key, v);
                strip.addView(v, h.at(PAD + c * (CW + GAP), .6f, h.px(CW), h.px(CH)));
            }
        }
        for (String k : new ArrayList<>(cardViews.keySet())) if (!keep.contains(k)) {
            CardView v = cardViews.remove(k);
            if (v.getParent() != null) ((FrameLayout) v.getParent()).removeView(v);
            if (v == focused) focused = null;
        }
    }

    // ================================================================== focus

    private void focus(boolean smooth) {
        if (thumb) { JSONObject bg = bestGame(); if (bg != null) featured = bg; if (phone != null) phone.invalidate(); return; }
        if (zone.equals("side") && sideSel < sideItems.size() && sideItems.get(sideSel).game != null) featured = sideItems.get(sideSel).game;
        if (rows.isEmpty()) { showHero(featured); paintBg(featured); placeRing(smooth); return; }
        float ty = -h.px(r * ROW_H);
        if (smooth) rowsIn.animate().translationY(ty).setDuration(Ui.SLIDE).setInterpolator(TileView.EASE).start(); else rowsIn.setTranslationY(ty);
        int c = col(r);
        float left = PAD + c * (CW + GAP);
        if (left < scroll(r) + PAD || left + CW > scroll(r) + SW - PAD) {
            float s = Math.max(0, left - PAD);
            scrolls.put(r, s);
            FrameLayout strip = stripOf.get(r);
            if (strip != null) { if (smooth) strip.animate().translationX(-h.px(s)).setDuration(Ui.SLIDE).setInterpolator(TileView.EASE).start(); else strip.setTranslationX(-h.px(s)); }
        }
        syncCards();
        CardView v = zone.equals("grid") ? cardViews.get(r + ":" + c) : null;
        if (zone.equals("grid") && curItem() != null && curItem().optJSONArray("teams") != null && !curItem().optBoolean("fy")) featured = curItem();
        if (focused != v) {
            if (focused != null) focused.setFocus(false, true);
            focused = v;
            if (v != null) v.setFocus(true, smooth);
        }
        placeRing(smooth);
        main().removeCallbacks(heroLater);
        main().postDelayed(heroLater, smooth ? 120 : 0);
        rail.invalidate();
    }
    /** what's above what: Standings over the scoreboard and the games, the strip and tabs over that, the ring over all */
    private void order() {
        if (standings != null && standings.shownNow()) standings.bringToFront();
        chrome.bringToFront();
        ring.bringToFront();
    }
    private int ringTries;
    private final Runnable ringLater = new Runnable() { @Override public void run() { placeRing(true); } };
    /** a game's glow: the home team's colour (orange while it's live) */
    private static int gameGlow(JSONObject g) {
        if (g == null) return SportsLook.GOLD;
        if ("in".equals(g.optString("state"))) return SportsLook.LIVE;
        if (GlassPanel.neon()) return GlassPanel.NEON_CYAN;      // (Neon Grid: the focus is cyan, not the team's colour)
        JSONArray ts = g.optJSONArray("teams");
        if (ts != null && ts.length() == 2 && !ts.optJSONObject(1).optString("color").isEmpty()) return SportsLook.glowColor(parse(ts.optJSONObject(1).optString("color"), SportsLook.GOLD));
        return SportsLook.GOLD;
    }
    /** the ring and glow round what the remote is on: a tab, the scoreboard, one of your teams, a league, a game */
    private void placeRing(boolean smooth) {
        RectF to = null; float rad = 0; int col = GOLD; boolean ctl = false;
        if (zone.equals("tabs")) {
            int i = tabs.indexOf(tab);
            View v = chromeOn && i >= 0 && i < tabRow.getChildCount() ? tabRow.getChildAt(i) : null;
            if (v != null && v.getWidth() > 0 && !v.isLayoutRequested()) {
                float x = tline.getLeft() + tabRow.getLeft() + v.getLeft(), y = tline.getTop() + tabRow.getTop() + v.getTop();
                to = new RectF(x, y, x + v.getWidth(), y + v.getHeight()); rad = SportsLook.ctrlRadius(v.getHeight()); ctl = true;
            } else if (v != null && ringTries++ < 4) { removeCallbacks(ringLater); postDelayed(ringLater, 30); return; }
        } else if (tab.equals("Standings")) {
            // (Standings shows its own)
        } else if (zone.equals("hero") && featured != null && heroWidth > 0) {
            to = new RectF(h.px(PAD), h.px(HERO_Y), h.px(PAD) + h.px(heroWidth), h.px(HERO_Y) + h.px(HERO_H)); rad = SportsLook.card(2.2f * R); col = gameGlow(featured);
        } else if (zone.equals("side") && sideSel < sideItems.size() && side.getVisibility() == VISIBLE) {
            float[] cr = sideCard(sideSel);
            Side sd = sideItems.get(sideSel);
            float x = h.px(SW - PAD - SIDE_W), y = h.px(sideY + cr[0]);
            to = new RectF(x, y, x + h.px(SIDE_W), y + h.px(cr[1])); rad = SportsLook.card(1.4f * R);
            col = sd.game != null && "in".equals(sd.game.optString("state")) ? LIVE_C : GlassPanel.neon() ? GlassPanel.NEON_CYAN : sd.kind.equals("team") ? SportsLook.glowColor(teamCol(sd.team, GOLD)) : sd.kind.equals("fy") ? 0xFF8E7BFF : GOLD;
        } else if (zone.equals("rail") && rail.getVisibility() == VISIBLE) {
            RectF cr = rail.chipAt(leagueSel);
            if (cr != null) { to = new RectF(cr); to.offset(0, h.px(RAIL_Y)); rad = SportsLook.ctrlRadius(cr.height()); ctl = true; }
        } else if (zone.equals("grid") && focused != null && focused.getParent() != null) {
            float x = h.px(PAD + col(r) * (CW + GAP)) - h.px(scroll(r)), y = h.px(ROWS_Y) + h.px(3.4f) + h.px(.6f);
            float w = h.px(CW), hh = h.px(CH), gx = w * .03f, gy = hh * .03f;       // (the card you're on is drawn 6% larger)
            to = new RectF(x - gx, y - gy, x + w + gx, y + hh + gy); rad = SportsLook.card(1.6f * R * 1.06f); col = gameGlow(focused.item);
        }
        if (to == null) ring.off(smooth); else ring.to(to, rad, col, ctl, smooth);
        litChip(zone.equals("grid") && to != null && focused != null ? to : null);
    }
    private TextView lit;
    /** Neon Grid: under the game card you're on, "> RANGERS v HURRICANES // [OK] watch" in plain magenta text, no
        plate (Chad took the plate off Movies & TV in 1.0.536 and here in 1.0.540); a soft dark glow keeps it readable */
    private void litChip(RectF under) {
        if (!GlassPanel.neon() || thumb) return;
        if (lit == null) {
            lit = h.text(h.fSemi, Ui.TEXT_M, GlassPanel.NEON_MAGENTA);      // (readable: the look's own face, normal case, a size up — Chad picked it from the design review, 1.0.568) lit.setSingleLine(true); lit.setEllipsize(TextUtils.TruncateAt.END);
            lit.setLetterSpacing(.04f); lit.setIncludeFontPadding(false); lit.setShadowLayer(h.px(.5f), 0, 0, 0xB307050F);
            lit.setMaxWidth(h.px(CW * 1.6f));
            addView(lit, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        }
        JSONObject it = under != null ? focused.item : null;
        JSONArray ts = it != null ? it.optJSONArray("teams") : null;
        if (it == null) { lit.setVisibility(INVISIBLE); return; }
        String what = ts != null && ts.length() == 2 ? (ts.optJSONObject(0).optString("name") + " v " + ts.optJSONObject(1).optString("name")) : it.optString("name", it.optString("title"));
        if (what.trim().isEmpty()) { lit.setVisibility(INVISIBLE); return; }
        lit.setText("\u203A " + what + (ts != null && !"post".equals(it.optString("state")) ? "  //  [OK] watch" : ""));
        lit.setTranslationX(under.left); lit.setTranslationY(under.bottom + .5f * R);
        lit.setVisibility(VISIBLE);
    }
    private final Runnable heroLater = new Runnable() { @Override public void run() {
        JSONObject cur = curItem();
        // a fantasy player's card shows their game; the team / edit cards keep the scoreboard on the last game
        JSONObject show = zone.equals("grid") && cur != null && cur.optBoolean("fy") && !cur.optString("gameId").isEmpty() ? cur : featured;
        showHero(show);
        paintBg(show);
    } };
    private android.os.Handler main() { return h.main; }

    // ================================================================== keys

    boolean move(char d) {
        boolean railOn = rail.getVisibility() == VISIBLE && rail.count() > 0;
        boolean heroOn = featured != null;
        boolean sideOn = side.getVisibility() == VISIBLE && !sideItems.isEmpty();
        String below = railOn ? "rail" : "grid";
        if (zone.equals("tabs")) {
            int i = tabs.indexOf(tab);
            if (d == 'l' && i == 0) { h.leftEdge(); return true; }
            if (d == 'l' && i > 0) { tab = tabs.get(i - 1); applySet(true); }
            else if (d == 'r' && i < tabs.size() - 1) { tab = tabs.get(i + 1); applySet(true); }
            else if (d == 'u') { h.enterTopFromVod(); return true; }
            else if (d == 'd') {
                if (tab.equals("Standings")) { zone = "grid"; drawTabs(); standings.focusIn(); return true; }
                zone = heroOn ? "hero" : sideOn ? "side" : below; drawTabs(); focus(true);
            }
            return true;
        }
        if (tab.equals("Standings")) { if (!standings.move(d)) { zone = "tabs"; drawTabs(); } return true; }
        if (zone.equals("hero")) {
            if (d == 'u') { zone = "tabs"; drawTabs(); }
            else if (d == 'd') zone = below;
            else if (d == 'r' && sideOn) { zone = "side"; sideSel = sideOf(featured); }
            else if (d == 'l') { h.leftEdge(); return true; }
            focus(true);
            return true;
        }
        if (zone.equals("side")) {
            if (d == 'u') { if (sideSel > 0) sideSel--; else { zone = "tabs"; drawTabs(); } }
            else if (d == 'd') { if (sideSel < sideItems.size() - 1) sideSel++; else zone = below; }
            else if (d == 'l') { if (heroOn) zone = "hero"; }
            focus(true);
            return true;
        }
        if (zone.equals("rail")) {
            if (d == 'l' && leagueSel == 0) { h.leftEdge(); return true; }
            if (d == 'l' && leagueSel > 0) { leagueSel--; tab = railTab(); applySet(true); }
            else if (d == 'r' && leagueSel < rail.count() - 1) { leagueSel++; tab = railTab(); applySet(true); }
            else if (d == 'u') { zone = heroOn ? "hero" : sideOn ? "side" : "tabs"; drawTabs(); focus(true); }
            else if (d == 'd') { zone = "grid"; focus(true); }
            rail.invalidate();
            return true;
        }
        // the games
        if (rows.isEmpty()) { if (d == 'u') { zone = railOn ? "rail" : heroOn ? "hero" : "tabs"; drawTabs(); focus(true); } return true; }
        JSONArray it = rows.get(r);
        int c = col(r);
        if (d == 'u') { zone = railOn ? "rail" : heroOn ? "hero" : "tabs"; drawTabs(); focus(true); rail.invalidate(); return true; }
        else if (d == 'd') return true;
        else if (d == 'l') { if (c <= 0) { h.leftEdge(); return true; } cols.put(r, c - 1); }
        else if (d == 'r') { if (c >= it.length() - 1) return true; cols.put(r, c + 1); }
        focus(true);
        return true;
    }
    /* a finger (phones): "ok" when a game (or your-teams card) is chosen and OK should open it, "done" when the
       tap did all there was to do (a tab, a league), null for nothing there */
    String focusAt(float x, float y) {
        if (chrome.getAlpha() > .5f) for (int i = 0; i < tabRow.getChildCount() && i < tabs.size(); i++) if (h.hit(tabRow.getChildAt(i), x, y, .4f)) {
            tab = tabs.get(i); zone = "grid"; applySet(true); drawTabs(); return "done";
        }
        if (standings.shownNow() && h.hit(standings, x, y, 0)) {
            float[] l = h.local(standings, x, y);
            String got = standings.tapAt(l[0], l[1]);
            if (got != null) { zone = "grid"; drawTabs(); }
            return got;
        }
        if (thumb) {
            if (!h.hit(phone, x, y, 0)) return null;
            float[] l = h.local(phone, x, y);
            String got = phone.tap(l[0], l[1]);
            lastOk = "ok".equals(got);
            return got;
        }
        if (heroTop >= 0 && featured != null && h.hit(hero[heroTop], x, y, 0)) { zone = "hero"; focus(true); return "ok"; }
        if (side.getVisibility() == VISIBLE && h.hit(side, x, y, 0)) {
            float ly = h.local(side, x, y)[1] / R;
            for (int i = 0; i < sideItems.size(); i++) { float[] cr = sideCard(i); if (ly >= cr[0] && ly <= cr[0] + cr[1]) { zone = "side"; sideSel = i; focus(true); return "ok"; } }
            return null;
        }
        if (rail.getVisibility() == VISIBLE && h.hit(rail, x, y, 0)) {
            float[] l = h.local(rail, x, y);
            for (int i = 0; i < rail.chips.size(); i++) if (rail.chips.get(i).contains(l[0], l[1])) { rail.bring(i); leagueSel = i; tab = railTab(); zone = "grid"; applySet(true); rail.invalidate(); return "done"; }
            return null;
        }
        for (Map.Entry<String, CardView> en : cardViews.entrySet()) {
            if (!h.hit(en.getValue(), x, y, 0)) continue;
            String[] k = en.getKey().split(":");
            r = Integer.parseInt(k[0]); cols.put(r, Integer.parseInt(k[1]));
            zone = "grid"; drawTabs(); focus(true);
            return "ok";
        }
        return null;
    }
    /** the tab a league chip leads to: Results while you're on it, else Today */
    private String railTab() { return tab.equals("Results") ? "Results" : "Today"; }
    /** the your-teams card for the game on the scoreboard (else the first) */
    private int sideOf(JSONObject g) {
        if (g != null) { String id = g.optString("k").split(":")[0]; for (int i = 0; i < sideItems.size(); i++) { JSONObject sg = sideItems.get(i).game; if (sg != null && sg.optString("k").split(":")[0].equals(id)) return i; } }
        return 0;
    }
    void ok() {
        if (tab.equals("Standings")) { if (zone.equals("tabs")) { zone = "grid"; drawTabs(); standings.focusIn(); } else standings.ok(); return; }
        if (zone.equals("tabs") || zone.equals("rail")) { zone = "grid"; drawTabs(); focus(true); rail.invalidate(); return; }
        if (zone.equals("hero")) { openPage(featured); return; }
        if (zone.equals("side")) { sideOk(); return; }
        if (focused != null) focused.animate().scaleX(1.02f).scaleY(1.02f).setDuration(90).withEndAction(new Runnable() { @Override public void run() {
            if (focused != null) focused.animate().scaleX(1.06f).scaleY(1.06f).setDuration(Ui.FAST).setInterpolator(TileView.EASE).start();
        } }).start();
        if (allRows.isEmpty() || data.optBoolean("setup")) { h.page("spPickOpen()"); return; }
        JSONObject cur = curItem();
        if (cur == null) { if (tab.equals("Today")) h.page("spPickOpen()"); return; }
        if (curSet < off) { fyOk(cur); return; }
        h.sportsData().open(curSet - off, col(r));
    }
    /** a your-teams card: its game's menu; your fantasy team: the Fantasy tab; "follow your teams": the team picker */
    private void sideOk() {
        if (sideSel >= sideItems.size()) return;
        Side s = sideItems.get(sideSel);
        if (s.kind.equals("team")) openGame(s.game);
        else if (s.kind.equals("fy")) {
            if (s.team == null) { if (h.act.fantasy != null && !h.act.fantasy.connected()) h.setupShow("players"); return; }
            tab = "Fantasy"; zone = "grid"; applySet(true);
        } else h.page("spPickOpen()");
    }
    /** OK on the scoreboard: the game's own page grows out of it, with what its menu offered (watch on your channel,
        remind me…) as buttons on the page */
    private void openPage(JSONObject g) {
        if (g == null) return;
        String id = g.optString("k").split(":")[0];
        for (int k = off; k < allRows.size(); k++) { JSONArray a = allRows.get(k); for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("k").split(":")[0].equals(id)) {
            int[] me = new int[2], host = new int[2];
            getLocationInWindow(me); h.getLocationInWindow(host);
            float x = me[0] - host[0] + h.px(PAD), y = me[1] - host[1] + h.px(HERO_Y) + getPaddingTop();
            h.sportsData().openPage(k - off, i, new RectF(x, y, x + h.px(heroWidth), y + h.px(HERO_H)));
            return;
        } }
        if (g.optBoolean("fy")) fyOk(g);
    }
    /** a game's menu (watch on your channel, remind me…) */
    private void openGame(JSONObject g) {
        if (g == null) return;
        String id = g.optString("k").split(":")[0];
        for (int k = off; k < allRows.size(); k++) { JSONArray a = allRows.get(k); for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("k").split(":")[0].equals(id)) { h.sportsData().open(k - off, i); return; } }
        if (g.optBoolean("fy")) fyOk(g);
    }
    private void fyOk(JSONObject it) {
        if (it == null) return;
        if (it.optBoolean("fyEdit")) { if (h.act.fantasy != null && h.act.fantasy.connected()) h.toast("Your players come from Yahoo"); else h.setupShow("players"); return; }
        if (it.optBoolean("fyTeam")) { if (h.act.fantasy != null && !h.act.fantasy.connected()) h.setupShow("players"); return; }
        // the player's game: its menu (watch it on your channel, remind me…)
        if (!it.optString("gameId").isEmpty()) h.sportsData().openGame(it.optString("gameId"));
        else h.toast(it.optString("name") + " has no game this week");
    }
    void hold() { if (thumb && !lastOk && !tab.equals("Standings")) return; ok(); }
    boolean back() {
        if (tab.equals("Standings") && zone.equals("grid") && standings.back()) return true;
        if (!zone.equals("grid")) { zone = "grid"; drawTabs(); focus(true); rail.invalidate(); return true; }
        if (!tabs.isEmpty() && !tab.equals(tabs.get(0))) { tab = tabs.get(0); applySet(true); return true; }
        return false;
    }

    // ================================================================== a card

    private final class CardView extends NativeVod.RoundFrame {
        final JSONObject item;
        final ImageView img;
        CardView(JSONObject it) {
            super(NativeSports.this.getContext(), SportsLook.card(1.6f * R));     // (the frame cuts the corners too: they stayed round)
            item = it;
            img = new ImageView(getContext());
            img.setScaleType(ImageView.ScaleType.FIT_XY);
            addView(img, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            setPivotX(h.px(CW) / 2f); setPivotY(h.px(CH) / 2f);
            GradientDrawable ph = GlassPanel.gd(); ph.setCornerRadius(SportsLook.card(1.6f * R)); ph.setColor(0xFF101826);
            setBackground(ph);
            if (GlassPanel.neon()) { setBackground(new GlassPanel.Chamfer(SportsLook.CARD, 0, 0)); setForeground(new NeonHome.Hairline(0x4D19E6FF)); }      // (Neon Grid: cut, violet, a cyan hairline)
            paint();
        }
        void paint() {
            Integer mine = playersIn.get(item.optString("k").split(":")[0]);
            final String key = "card:" + GlassPanel.look + ":" + item.optString("k") + ":" + item.optString("lg") + ":" + (mine == null ? 0 : mine);
            Bitmap b = cards.get(key);
            if (b != null) { img.setImageBitmap(b); setBackground(null); return; }
            /* first with the logos already here (it shows at once: teams, times, channel), then again with any logo
               still to come from ESPN — a card used to stay an empty box until all its logos had downloaded */
            painter.execute(new Runnable() { @Override public void run() {
                missing = false; offlineT.set(true);
                final Bitmap quick;
                try { quick = paintCard(item); } finally { offlineT.set(false); }
                final boolean again = missing;
                main().post(new Runnable() { @Override public void run() {
                    if (quick == null) return;
                    if (!again) cards.put(key, quick);
                    img.setImageBitmap(quick); setBackground(null);
                } });
                if (!again) return;
                final Bitmap out = paintCard(item);
                main().post(new Runnable() { @Override public void run() {
                    if (out == null) return;
                    cards.put(key, out);
                    img.setImageBitmap(out); setBackground(null);
                } });
            } });
        }
        void setFocus(boolean f, boolean smooth) {
            float s = f ? 1.06f : 1f;
            if (smooth) animate().scaleX(s).scaleY(s).setDuration(Ui.FAST).setInterpolator(TileView.EASE).start(); else { setScaleX(s); setScaleY(s); }
            setZ(f ? 3 : 0);
            if (GlassPanel.neon()) { setElevation(0); setOutlineProvider(null); return; }      // (Neon Grid: no square shadow under the cut card)
            setElevation(f ? 1.4f * R : 0);
            setOutlineProvider(new android.view.ViewOutlineProvider() { @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), SportsLook.card(1.6f * R)); } });
        }
    }

    private static int parse(String hex, int def) { try { return Color.parseColor(hex); } catch (Exception e) { return def; } }
    private static int alpha(int c, float a) { return (Math.round(a * 255) << 24) | (c & 0xFFFFFF); }

    /** logos, fetched once (on the painter's thread) */
    // (bounded: team logos and players' photos — without a limit they piled up all session)
    private final Map<String, Bitmap> logos = new java.util.LinkedHashMap<String, Bitmap>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 120; }
    };
    private final Runnable trimmer = new Runnable() { @Override public void run() { cards.evictAll(); synchronized (logos) { logos.clear(); } } };
    { Diag.TRIMMERS.add(trimmer); }
    void dispose() { Diag.TRIMMERS.remove(trimmer); painter.shutdownNow(); cards.evictAll(); synchronized (logos) { logos.clear(); } }
    /* A logo is decoded at (about twice) the size it's drawn, and kept per size: the small card logo used to be
       reused, stretched, for the big scoreboard. ESPN's "-dark" versions are made for dark backgrounds. */
    private Bitmap logo(String url, int size) { return logo(url, size, true); }
    // (a quick paint with no downloads, on the painter's thread only; something wasn't here yet)
    private final ThreadLocal<Boolean> offlineT = new ThreadLocal<>();
    private volatile boolean missing;
    private static volatile boolean logosPruned;
    /** the logos kept on the TV: at most 800 (the oldest go) */
    private static void pruneLogos(java.io.File dir) {
        logosPruned = true;
        java.io.File[] fs = dir.listFiles();
        if (fs == null || fs.length <= 800) return;
        java.util.Arrays.sort(fs, new java.util.Comparator<java.io.File>() { @Override public int compare(java.io.File a, java.io.File b) { return Long.compare(a.lastModified(), b.lastModified()); } });
        for (int i = 0; i < fs.length - 800; i++) //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
    }
    private Bitmap logo(String url, int size, boolean dark) {
        if (url == null || url.isEmpty()) return null;
        int b = size <= 72 ? 128 : size <= 180 ? 260 : 420;
        String key = url + "@" + b + (dark ? "" : "L");
        synchronized (logos) { if (logos.containsKey(key)) return logos.get(key); }
        // logos are kept on the TV too (they were downloaded again every time TopShelf started)
        java.io.File df = new java.io.File(new java.io.File(getContext().getCacheDir(), "logos"), Integer.toHexString(key.hashCode()) + "-" + key.length() + ".png");
        if (df.exists()) {
            Bitmap c = android.graphics.BitmapFactory.decodeFile(df.getPath());
            if (c != null) { synchronized (logos) { logos.put(key, c); } return c; }
        }
        if (Boolean.TRUE.equals(offlineT.get())) { missing = true; return null; }
        if (!logosPruned) pruneLogos(df.getParentFile());
        Bitmap bm = null;
        List<String> tries = new ArrayList<>();
        if (dark && url.contains("espncdn.com") && url.contains("/500/")) tries.add(url.replace("/500/", "/500-dark/"));
        tries.add(url);
        for (String u : tries) {
            try { byte[] d = HomeImages.http(u, null); if (d != null) bm = HomeImages.decode(d, b, b); } catch (Throwable ignored) { }
            if (bm != null) break;
        }
        if (bm != null && (bm.getWidth() > b * 1.5f || bm.getHeight() > b * 1.5f)) {
            float sc = Math.min(b * 1f / bm.getWidth(), b * 1f / bm.getHeight());
            Bitmap scd = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(bm.getWidth() * sc)), Math.max(1, Math.round(bm.getHeight() * sc)), true);
            if (scd != bm) bm.recycle(); bm = scd;
        }
        if (bm != null) try {
            df.getParentFile().mkdirs();
            java.io.File tmp = new java.io.File(df.getPath() + ".tmp");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
            if (!tmp.renameTo(df)) tmp.delete();
        } catch (Throwable ignored) { }
        synchronized (logos) { logos.put(key, bm); }
        return bm;
    }
    /** each league's own logo (the page only has an emoji for it) */
    static String leagueLogo(String lg) {
        switch (lg) {
            case "nfl": case "nba": case "mlb": case "nhl": case "wnba": return "https://a.espncdn.com/i/teamlogos/leagues/500/" + lg + ".png";
            case "epl": return "https://a.espncdn.com/i/leaguelogos/soccer/500/23.png";
            case "laliga": return "https://a.espncdn.com/i/leaguelogos/soccer/500/15.png";
            case "mls": return "https://a.espncdn.com/i/leaguelogos/soccer/500/19.png";
            case "ucl": return "https://a.espncdn.com/i/leaguelogos/soccer/500/2.png";
            default: return "";
        }
    }

    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    /* team colours, made to work on a dark screen: one too pale for white writing on it takes the team's other
       colour (or is deepened), and the second of two near-matching colours takes its other one */
    private static float lum(int c) { return (.2126f * Color.red(c) + .7152f * Color.green(c) + .0722f * Color.blue(c)) / 255f; }
    private static int shade(int c, float f) { return Color.rgb(Math.round(Color.red(c) * f), Math.round(Color.green(c) * f), Math.round(Color.blue(c) * f)); }
    private static int teamCol(JSONObject t, int def) {
        int c = parse(t.optString("color"), def);
        if (lum(c) > .5f) { int a = parse(t.optString("alt"), 0); c = a != 0 && lum(a) < .5f ? a : shade(c, .45f); }
        return c;
    }
    private static int[] pairCols(JSONArray ts, boolean fight) {
        if (fight) return new int[] { 0xFFB3261E, 0xFF0A63C9 };
        int a = teamCol(ts.optJSONObject(0), 0xFF3A4A66), b = teamCol(ts.optJSONObject(1), 0xFF4A3A66);
        int dr = Color.red(a) - Color.red(b), dg = Color.green(a) - Color.green(b), db = Color.blue(a) - Color.blue(b);
        if (dr * dr + dg * dg + db * db < 60 * 60) {
            int alt = parse(ts.optJSONObject(1).optString("alt"), 0);
            b = alt != 0 && lum(alt) < .5f && lum(alt) > .04f ? alt : shade(b, .55f);
        }
        return new int[] { a, b };
    }
    /** a team's short name for tight spots ("GB"), its name when ESPN gave no abbreviation */
    private static String abbr(JSONObject t) { String a = t.optString("abbr"); return a.isEmpty() ? t.optString("name") : a; }
    private static String sportOf(JSONObject it) { SportsData.Lg l = SportsData.league(it.optString("lg")); return l == null ? "" : l.sport; }
    /** a logo in a disc of the team's colour */
    private void disc(Canvas c, Paint p, JSONObject t, int col, float cx, float cy, float d) {
        p.setColor(col); c.drawCircle(cx, cy, d / 2, p);
        Bitmap lgB = logo(t.optString("logo"), Math.round(d));
        if (lgB != null) {
            float sc0 = Math.min(d * .68f / lgB.getWidth(), d * .68f / lgB.getHeight());
            float dw = lgB.getWidth() * sc0, dh = lgB.getHeight() * sc0;
            p.setAlpha(255);
            c.drawBitmap(lgB, null, new RectF(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2), p);
        } else {
            String ab = abbr(t); if (ab.length() > 4) ab = ab.substring(0, 3);
            text(c, ab.toUpperCase(java.util.Locale.US), heavy, d / R * .3f, Color.WHITE, cx, cy + d * .11f, Paint.Align.CENTER, 0);
        }
    }
    /** what's on the clock: "Q2 4:12", "BOT 7TH", "FINAL", or the start time */
    private static String status(JSONObject it) {
        String st = it.optString("state");
        if (st.equals("in")) { String s = (it.optString("per") + " " + it.optString("clock")).trim(); return s.isEmpty() ? it.optString("when").replaceFirst("^LIVE · ", "") : s; }
        if (st.equals("post")) return it.optString("per").isEmpty() ? "FINAL" : it.optString("per");
        return it.optString("when");
    }

    /** one game as a scorebug: the teams' colours across the top, league and clock, two lines of teams with their scores, and where to watch */
    private Bitmap paintCard(JSONObject it) {
        int w = h.px(CW), hh = h.px(CH);
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (it.optBoolean("fy")) { paintPlayer(c, it, w, hh, p); out.setHasAlpha(false); return out; }
        if (it.optBoolean("edit")) {
            boolean nn = GlassPanel.neon();      // (Neon Grid: the card's violet on the ground, a dashed cyan cut edge, a cyan +, the words in mono)
            c.drawColor(nn ? GROUND : 0xFF0E1A16);
            if (nn) { p.setColor(SportsLook.CARD); c.drawPath(SportsLook.cutPath(new Path(), new RectF(0, 0, w, hh), R), p); }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.12f * R); p.setColor(nn ? 0x8019E6FF : 0x59A8FF60);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[] { .6f * R, .4f * R }, 0));
            GlassPanel.rr(c, new RectF(.4f * R, .4f * R, w - .4f * R, hh - .4f * R), SportsLook.card(1.3f * R), SportsLook.card(1.3f * R), p);
            p.setPathEffect(null); p.setStyle(Paint.Style.FILL);
            text(c, "+", h.fReg, 3.4f, nn ? GlassPanel.NEON_CYAN : GREEN, w / 2f, hh / 2f - .2f * R, Paint.Align.CENTER, 0);
            if (nn) text(c, it.optString("label").toUpperCase(java.util.Locale.US), h.fMono, 1.1f, Color.WHITE, w / 2f, hh / 2f + 2.2f * R, Paint.Align.CENTER, .04f);
            else text(c, it.optString("label"), h.fSemi, 1.2f, Color.WHITE, w / 2f, hh / 2f + 2.2f * R, Paint.Align.CENTER, 0);
            out.setHasAlpha(false);
            return out;
        }
        JSONArray ts = it.optJSONArray("teams");
        if (ts == null || ts.length() < 2) return null;
        String state = it.optString("state");
        boolean live = state.equals("in"), post = state.equals("post"), fight = it.optBoolean("card");
        int[] cs = pairCols(ts, fight);
        float rad = SportsLook.card(1.6f * R);
        c.drawColor(GROUND);
        Path clip = new Path();
        if (GlassPanel.neon()) SportsLook.cutPath(clip, new RectF(0, 0, w, hh), R);      // (Neon Grid: two corners cut)
        else clip.addRoundRect(new RectF(0, 0, w, hh), rad, rad, Path.Direction.CW);
        c.save(); c.clipPath(clip);
        p.setColor(CARD); c.drawRect(0, 0, w, hh, p);
        // the two teams' colours across the top
        p.setColor(cs[0]); c.drawRect(0, 0, w / 2f, .42f * R, p);
        p.setColor(cs[1]); c.drawRect(w / 2f, 0, w, .42f * R, p);
        c.restore();
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, (live ? .14f : .08f) * R)); p.setColor(live ? LIVE_C : EDGE);
        GlassPanel.rr(c, new RectF(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2, w - p.getStrokeWidth() / 2, hh - p.getStrokeWidth() / 2), rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        float px = 1.4f * R, y = 2.65f * R;
        // league · clock
        String lg = it.optString("lgName").toUpperCase(java.util.Locale.US);
        String st = status(it).toUpperCase(java.util.Locale.US);
        Typeface stf = GlassPanel.neon() ? h.fMono : cond;      // (Neon Grid: the clock in the terminal's face)
        float stw = measure(st, stf, 1.2f, .04f);
        text(c, ellip(lg, cond, 1.1f, w - 2 * px - stw - 2 * R), cond, 1.1f, DIMTXT, px, y, Paint.Align.LEFT, .06f);
        text(c, st, stf, 1.2f, live ? LIVE_C : post ? DIMTXT : GOLD, w - px, y, Paint.Align.RIGHT, .04f);
        if (live) { p.setColor(LIVE_C); c.drawCircle(w - px - stw - .7f * R, y - .42f * R, .3f * R, p); }
        else if (it.optBoolean("bell")) HomeIcons.at(c, HomeIcons.BELL, w - px - stw - 1.1f * R, y - .34f * R, 1.15f * R, GOLD);
        // the two teams: logo, name, then the score (or the record before the game)
        int poss = it.optInt("poss", -1);
        for (int i = 0; i < 2; i++) {
            JSONObject t = ts.optJSONObject(i);
            float cy = 5.75f * R + i * 3.75f * R;
            boolean dim = (post && !t.optBoolean("winner") && !fight) || (live && !lead(ts, i));
            float d = 2.8f * R;
            disc(c, p, t, cs[i], px + d / 2, cy, d);
            float nx = px + d + 1f * R;
            String sc = t.optString("score");
            boolean showScore = !fight && (live || post) && !sc.isEmpty();
            String right = showScore ? sc : fight && post && t.optBoolean("winner") ? "W" : t.optString("rec");
            Typeface rf = showScore ? heavy : cond;
            float rs = showScore ? 2.5f : 1.15f;
            float rw = right.isEmpty() ? 0 : measure(right, rf, rs, 0) + 1f * R;
            String nm = (t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString("name");
            float nmW = w - px - nx - rw - (t.optBoolean("fav") ? 1.5f * R : 0) - (poss == i ? 1.4f * R : 0);
            String shown = ellip(nm, cond, 1.75f, nmW);
            text(c, shown, cond, 1.75f, dim ? SUB : Color.WHITE, nx, cy + .62f * R, Paint.Align.LEFT, 0);
            float ex = nx + measure(shown, cond, 1.75f, 0) + .5f * R;
            if (poss == i) { football(c, p, ex + .55f * R, cy, .55f * R); ex += 1.4f * R; }
            if (t.optBoolean("fav")) text(c, "★", h.fSemi, 1.1f, GOLD, ex, cy + .5f * R, Paint.Align.LEFT, 0);
            if (!right.isEmpty()) text(c, right, rf, rs, showScore ? (dim ? SUB : Color.WHITE) : right.equals("W") ? GOLD : DIMTXT, w - px, cy + (showScore ? .85f : .45f) * R, Paint.Align.RIGHT, 0);
        }
        // foot: the down and distance / the count while it's on, else where to watch (green when it's one of your channels); your fantasy players in it
        String foot;
        boolean tvLine = false;
        if (live && !it.optString("down").isEmpty()) foot = it.optString("down") + (it.optString("spot").isEmpty() ? "" : " · " + it.optString("spot"));
        else if (live && it.has("outs")) foot = it.optInt("balls") + "–" + it.optInt("strikes") + " · " + it.optInt("outs") + (it.optInt("outs") == 1 ? " out" : " outs");
        else { String tv = it.optString("tv"); foot = !it.optString("extra").isEmpty() && tv.isEmpty() ? it.optString("extra") : tv; tvLine = !tv.isEmpty(); }
        if (post && foot.equals(it.optString("tv"))) foot = "";
        if (post && foot.isEmpty()) foot = it.optString("day");          // (a finished game: the day it was played)
        float by = hh - 1.3f * R;
        Integer mine = playersIn.get(it.optString("k").split(":")[0]);
        float starW = 0;
        if (mine != null && mine > 0) {
            String sm = "★ " + mine;
            starW = measure(sm, h.fSemi, 1.1f, 0) + 1 * R;
            text(c, sm, h.fSemi, 1.1f, GOLD, w - px, by, Paint.Align.RIGHT, 0);
        }
        if (!foot.isEmpty()) {
            boolean on = tvLine && it.optBoolean("tvOn");
            float fx = px;
            if (tvLine) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.14f * R); p.setColor(on ? (GlassPanel.neon() ? GlassPanel.NEON_CYAN : GREEN) : DIMTXT);
                GlassPanel.rr(c, new RectF(px, by - 1.05f * R, px + 1.3f * R, by - .2f * R), .25f * R, .25f * R, p);
                c.drawLine(px + .35f * R, by + .1f * R, px + .95f * R, by + .1f * R, p);
                p.setStyle(Paint.Style.FILL);
                fx += 1.8f * R;
            }
            boolean sit = live && !tvLine;
            Typeface ff = sit ? cond : on ? h.fSemi : h.fReg;
            int fc = sit ? (it.optBoolean("red") ? LIVE_C : SOFT) : on ? (GlassPanel.neon() ? GlassPanel.NEON_CYAN : GREEN) : DIMTXT;
            text(c, ellip(sit ? foot.toUpperCase(java.util.Locale.US) : foot, ff, sit ? 1.2f : 1.1f, w - fx - px - starW), ff, sit ? 1.2f : 1.1f, fc, fx, by, Paint.Align.LEFT, sit ? .03f : 0);
        }
        out.setHasAlpha(false);
        return out;
    }
    /** a little football (who has the ball) */
    private static void football(Canvas c, Paint p, float cx, float cy, float rx) {
        p.setColor(SportsLook.GOLD);
        c.drawOval(new RectF(cx - rx, cy - rx * .66f, cx + rx, cy + rx * .66f), p);
        p.setColor(GlassPanel.neon() ? SportsLook.GROUND : 0xFF3A2A00); p.setStrokeWidth(Math.max(1, rx * .14f));
        c.drawLine(cx - rx * .45f, cy, cx + rx * .45f, cy, p);
        for (int k = -1; k <= 1; k++) c.drawLine(cx + k * rx * .22f, cy - rx * .2f, cx + k * rx * .22f, cy + rx * .2f, p);
    }
    private static boolean lead(JSONArray ts, int i) {
        try { double a = Double.parseDouble(ts.optJSONObject(i).optString("score")), b = Double.parseDouble(ts.optJSONObject(1 - i).optString("score")); return a >= b; } catch (Exception e) { return true; }
    }

    /* The big scoreboard (Gameday): the board split corner to corner in the two teams' colours with their logos
       large and faint behind, LIVE · league · week · venue, where to watch, the logos and names at each side, big
       scores and the clock in the middle; along the bottom a dark band with what's happening: the down and
       distance on a little field, the count and the runners, the last play and the chance each side wins (before
       the game: the start, the line and where it's on; after it: the recap's headline). */
    private Bitmap paintGameHero(JSONObject it) {
        if (h.portrait) return paintGameHeroTall(it);
        int w = Math.round(heroWidth * R), hh = Math.round(HERO_H * R);
        if (w <= 0) w = Math.round((SW - 2 * PAD) * R);
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float rad = SportsLook.card(2.2f * R);
        Path clip = new Path();
        if (GlassPanel.neon()) GlassPanel.Chamfer.shape(clip, 0, 0, w, hh, 1.4f * R);      // (Neon Grid: two corners cut)
        else clip.addRoundRect(new RectF(0, 0, w, hh), rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        JSONArray ts = it.optJSONArray("teams");
        String state = it.optString("state"), sport = sportOf(it);
        boolean live = state.equals("in"), post = state.equals("post"), fight = it.optBoolean("card");
        int[] cs = pairCols(ts, fight);
        // the split
        p.setColor(cs[0]); c.drawRect(0, 0, w, hh, p);
        Path sp = new Path(); sp.moveTo(w * .545f, 0); sp.lineTo(w, 0); sp.lineTo(w, hh); sp.lineTo(w * .455f, hh); sp.close();
        p.setColor(cs[1]); c.drawPath(sp, p);
        // the logos, large and faint, cut by the edges
        if (!fight) for (int i = 0; i < 2; i++) {
            float sz = hh * 1.15f;
            Bitmap lgB = logo(ts.optJSONObject(i).optString("logo"), Math.round(sz * .5f));
            if (lgB == null) continue;
            float s = Math.min(sz / lgB.getWidth(), sz / lgB.getHeight()), dw = lgB.getWidth() * s, dh = lgB.getHeight() * s;
            float lx = i == 0 ? -dw * .3f : w - dw * .7f, ly = (hh - dh) / 2f - hh * .06f;
            p.setAlpha(34); c.drawBitmap(lgB, null, new RectF(lx, ly, lx + dw, ly + dh), p); p.setAlpha(255);
        }
        p.setColor(GlassPanel.neon() ? 0x6B07050F : 0x6B04070A); c.drawRect(0, 0, w, hh, p);
        p.setShader(new RadialGradient(w / 2f, hh * .4f, w * .2f, Ui.BLACK_45, 0x00000000, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p); p.setShader(null);
        float px = 2.6f * R, cx = w / 2f;
        // top: LIVE · league · week · note · venue, and where to watch
        float tx = px;
        if (live) {
            String liveW = GlassPanel.neon() ? "[● LIVE]" : "LIVE";
            float cw0 = measure(liveW, heavy, 1.15f, .1f) + (GlassPanel.neon() ? 1.4f : 2.6f) * R;
            p.setColor(LIVE_C); GlassPanel.rr(c, new RectF(px, 1.45f * R, px + cw0, 3.75f * R), .45f * R, .45f * R, p);
            p.setColor(SportsLook.ON_LIVE); c.drawCircle(px + 1f * R, 2.6f * R, .32f * R, p);
            if (GlassPanel.neon()) { p.setColor(LIVE_C); c.drawRect(px, 1.45f * R, px + cw0, 3.75f * R, p); text(c, liveW, heavy, 1.15f, Color.WHITE, px + .7f * R, 3.05f * R, Paint.Align.LEFT, .1f); }
            else text(c, "LIVE", heavy, 1.15f, SportsLook.ON_LIVE, px + 1.7f * R, 3.05f * R, Paint.Align.LEFT, .1f);
            tx += cw0 + 1.1f * R;
        }
        String tv = it.optString("tv");
        boolean on = it.optBoolean("tvOn");
        float ww = 0;
        if (!tv.isEmpty() && !post) {
            boolean nn = GlassPanel.neon();      // (Neon Grid: a magenta button, white words in the terminal's face)
            Typeface bf = nn ? h.fMono : cond;
            String lab = (on ? "WATCH ON " : "ON ") + tv.toUpperCase(java.util.Locale.US);
            lab = ellip(lab, bf, 1.25f, w * .34f);
            ww = measure(lab, bf, 1.25f, .05f) + (on ? 4.4f : 2.8f) * R;
            RectF b = new RectF(w - px - ww, 1.2f * R, w - px, 4f * R);
            p.setColor(on ? (nn ? GlassPanel.NEON_MAGENTA : Color.WHITE) : Ui.BLACK_25); GlassPanel.rr(c, b, 1.4f * R, 1.4f * R, p);
            if (on) {
                Path tri = new Path(); float tl = b.left + 1.4f * R, tc = b.centerY();
                tri.moveTo(tl, tc - .55f * R); tri.lineTo(tl + .95f * R, tc); tri.lineTo(tl, tc + .55f * R); tri.close();
                p.setColor(nn ? Color.WHITE : GROUND); c.drawPath(tri, p);
            }
            text(c, lab, bf, 1.25f, on && !nn ? GROUND : Color.WHITE, b.right - 1.4f * R, b.centerY() + .45f * R, Paint.Align.RIGHT, .05f);
            ww += 1.4f * R;
        }
        StringBuilder top = new StringBuilder(it.optString("lgName"));
        if (it.optInt("week") > 0) top.append(" · Week ").append(it.optInt("week"));
        if (!it.optString("note").isEmpty()) top.append(" · ").append(it.optString("note"));
        if (!it.optString("venue").isEmpty()) top.append(" · ").append(it.optString("venue"));
        text(c, ellip(top.toString().toUpperCase(java.util.Locale.US), cond, 1.3f, w - tx - px - ww), cond, 1.3f, SOFT, tx, 3.05f * R, Paint.Align.LEFT, .08f);

        // the teams: logo, name (ranked, a star for yours), record
        float ld = 7f * R, ly = 5.4f * R;
        int poss = it.optInt("poss", -1);
        String s0 = ts.optJSONObject(0).optString("score"), s1 = ts.optJSONObject(1).optString("score");
        boolean scores = (live || post) && !fight && !s0.isEmpty();
        float ss = scores && Math.max(s0.length(), s1.length()) >= 3 ? 7.2f : 9.6f;
        float scoreW = scores ? Math.max(measure(s0, heavy, ss, -.02f), measure(s1, heavy, ss, -.02f)) : 0;
        float gapC = 6.8f * R;
        for (int i = 0; i < 2; i++) {
            JSONObject t = ts.optJSONObject(i);
            boolean left = i == 0;
            boolean dim = post && !t.optBoolean("winner") && !fight;
            float lx = left ? px : w - px - ld;
            if (fight) { p.setColor(Ui.WHITE_20); c.drawCircle(lx + ld / 2, ly + ld / 2, ld / 2, p); Bitmap fl = logo(t.optString("logo"), Math.round(ld)); if (fl != null) { float s = Math.min(ld * .6f / fl.getWidth(), ld * .6f / fl.getHeight()); c.drawBitmap(fl, null, new RectF(lx + ld / 2 - fl.getWidth() * s / 2, ly + ld / 2 - fl.getHeight() * s / 2, lx + ld / 2 + fl.getWidth() * s / 2, ly + ld / 2 + fl.getHeight() * s / 2), p); } }
            else {
                SportsLook.badge(c, p, lx + ld / 2, ly + ld / 2, ld / 2, R);
                Bitmap lgB = logo(t.optString("logo"), Math.round(ld), false);
                if (lgB != null) {
                    float s = Math.min(ld * .7f / lgB.getWidth(), ld * .7f / lgB.getHeight()), dw = lgB.getWidth() * s, dh = lgB.getHeight() * s;
                    p.setAlpha(dim ? 170 : 255);
                    c.drawBitmap(lgB, null, new RectF(lx + (ld - dw) / 2, ly + (ld - dh) / 2, lx + (ld + dw) / 2, ly + (ld + dh) / 2), p);
                    p.setAlpha(255);
                } else text(c, abbr(t).toUpperCase(java.util.Locale.US), heavy, 2f, cs[i], lx + ld / 2, ly + ld / 2 + .7f * R, Paint.Align.CENTER, 0);
            }
            float nmax = cx - gapC - scoreW - 1.6f * R - px;
            if (!scores) nmax = cx - 9 * R - px;
            String nm = (t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString(fight ? "full" : "name");
            nm = nm.toUpperCase(java.util.Locale.US);
            float ns = measure(nm, heavy, 2.7f, .01f) > nmax ? 2.2f : 2.7f;
            float nx = left ? px : w - px;
            Paint.Align al = left ? Paint.Align.LEFT : Paint.Align.RIGHT;
            text(c, ellip(nm, heavy, ns, nmax), heavy, ns, dim ? SUB : Color.WHITE, nx, ly + ld + 2.75f * R, al, .01f);
            String sub = subLine(it, t, h.fMed, 1.3f, nmax);
            if (!sub.isEmpty()) text(c, ellip(sub, h.fMed, 1.3f, nmax), h.fMed, 1.3f, t.optBoolean("fav") ? GOLD : SOFT, nx, ly + ld + 4.75f * R, al, 0);
        }
        // the middle: the scores and the clock, the start time, or VS
        float sy = 14.4f * R;
        if (scores) {
            boolean w0 = post && ts.optJSONObject(0).optBoolean("winner"), w1 = post && ts.optJSONObject(1).optBoolean("winner");
            boolean d0 = (post && !w0) || (live && !lead(ts, 0)), d1 = (post && !w1) || (live && !lead(ts, 1));
            int lead0 = GlassPanel.neon() && !d0 && d1 ? GlassPanel.NEON_CYAN : Color.WHITE, lead1 = GlassPanel.neon() && !d1 && d0 ? GlassPanel.NEON_CYAN : Color.WHITE;      // (Neon Grid: the side ahead in cyan)
            text(c, s0, heavy, ss, d0 ? SUB : lead0, cx - gapC, sy, Paint.Align.RIGHT, -.02f);
            text(c, s1, heavy, ss, d1 ? SUB : lead1, cx + gapC, sy, Paint.Align.LEFT, -.02f);
            float sh = ss * R * .36f;
            if (poss == 0) football(c, p, cx - gapC - scoreW - 1.6f * R, sy - sh, .75f * R);
            if (poss == 1) football(c, p, cx + gapC + scoreW + 1.6f * R, sy - sh, .75f * R);
            // the winner's arrow
            if (w0 || w1) {
                Path tri = new Path(); float ax = w0 ? cx - gapC + .9f * R : cx + gapC - .9f * R, ay = sy - sh, sgn = w0 ? -1 : 1;
                tri.moveTo(ax, ay - .7f * R); tri.lineTo(ax, ay + .7f * R); tri.lineTo(ax + sgn * .9f * R, ay); tri.close();
                p.setColor(GOLD); c.drawPath(tri, p);
            }
            String per = live ? it.optString("per") : post ? (it.optString("per").isEmpty() ? "FINAL" : it.optString("per")) : "";
            if (per.isEmpty() && live) per = "LIVE";
            String clock = live ? it.optString("clock") : "";
            float pz = measure(per, heavy, 2.6f, .02f) > 2 * gapC - 1.2f * R ? 1.8f : 2.6f;
            text(c, per, heavy, pz, Color.WHITE, cx, clock.isEmpty() ? sy - 2.6f * R : sy - 4.2f * R, Paint.Align.CENTER, .02f);
            if (!clock.isEmpty()) text(c, clock, GlassPanel.neon() ? h.fMono : cond, GlassPanel.neon() ? 2.1f : 2.3f, GOLD, cx, sy - 1.3f * R, Paint.Align.CENTER, 0);
        } else if (fight) {
            text(c, "VS", heavy, 4.4f, Color.WHITE, cx, sy - 2 * R, Paint.Align.CENTER, 0);
        } else {
            String when = it.optString("when");
            int spc = when.indexOf(' ');
            String day = spc > 0 && !Character.isDigit(when.charAt(0)) ? when.substring(0, spc) : "", time = spc > 0 && !day.isEmpty() ? when.substring(spc + 1) : when;
            if (!day.isEmpty()) text(c, day.toUpperCase(java.util.Locale.US), cond, 1.5f, SOFT, cx, sy - 6.4f * R, Paint.Align.CENTER, .12f);
            float tz = measure(time, heavy, 3.6f, 0) > 2 * 9 * R ? 2.4f : 3.6f;
            text(c, time, heavy, tz, Color.WHITE, cx, sy - 2.8f * R, Paint.Align.CENTER, 0);
        }

        // the band along the bottom
        float bandY = hh - 7.4f * R;
        p.setColor(GlassPanel.neon() ? 0xD907050F : 0xD9030508); c.drawRect(0, bandY, w, hh, p);
        float c1w = 15.5f * R, c3w = Math.min(25 * R, w * .33f);
        float x2 = px + c1w + 1.6f * R, x2e = w - px - c3w - 2f * R;
        float c3x = w - px - c3w;
        String a0 = abbr(ts.optJSONObject(0)), a1 = abbr(ts.optJSONObject(1));
        float hw = (float) it.optDouble("homeWin", -1);
        Integer mine = playersIn.get(it.optString("k").split(":")[0]);
        String fyNote = mine != null && mine > 0 ? "★ " + mine + " of your fantasy players" + (mine == 1 ? " is" : " are") + " in this game" : "";
        if (live && (!it.optString("down").isEmpty() || it.optDouble("ball", -1) >= 0)) {
            // football: the down and distance, and the field
            boolean red = it.optBoolean("red");
            String dn = it.optString("down").toUpperCase(java.util.Locale.US);
            text(c, ellip(dn.isEmpty() ? "LIVE" : dn, heavy, 2.7f, c1w), heavy, 2.7f, red ? LIVE_C : Color.WHITE, px, bandY + 3.5f * R, Paint.Align.LEFT, 0);
            String spot = it.optString("spot");
            String who = poss == 0 ? a0 : poss == 1 ? a1 : "";
            String sl = (red ? "RED ZONE · " : "") + (who.isEmpty() ? "" : who + " ball") + (spot.isEmpty() ? "" : (who.isEmpty() ? "Ball on " : " on ") + spot);
            text(c, ellip(sl, h.fMed, 1.2f, c1w), h.fMed, 1.2f, red ? (GlassPanel.neon() ? 0xFFFFA8D0 : 0xFFFFB4A1) : SUB, px, bandY + 5.6f * R, Paint.Align.LEFT, 0);
            drawField(c, p, it, cs, x2, bandY + 1.5f * R, x2e - x2, 2.6f * R);
            if (hw >= 0) winLine(c, x2, x2e, bandY + 5.9f * R, a0, a1, hw, false, cs, p);
        } else if (live && it.has("outs")) {
            // baseball: the runners, the count and the outs; who's up
            float dx = px + 2.2f * R, dy = bandY + 3.7f * R;
            JSONArray bs = it.optJSONArray("bases");
            for (int b = 0; b < 3; b++) {
                boolean onb = bs != null && bs.optBoolean(b);
                float bx = b == 0 ? dx + 1.5f * R : b == 1 ? dx : dx - 1.5f * R, byy = b == 1 ? dy - 1.5f * R : dy;
                Path dia = new Path(); float q = .85f * R;
                dia.moveTo(bx, byy - q); dia.lineTo(bx + q, byy); dia.lineTo(bx, byy + q); dia.lineTo(bx - q, byy); dia.close();
                if (onb) { p.setColor(GOLD); c.drawPath(dia, p); }
                else { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, .14f * R)); p.setColor(FAINT); c.drawPath(dia, p); p.setStyle(Paint.Style.FILL); }
            }
            int outs = it.optInt("outs");
            text(c, it.optInt("balls") + "–" + it.optInt("strikes"), heavy, 2.5f, Color.WHITE, px + 5.6f * R, bandY + 3.4f * R, Paint.Align.LEFT, 0);
            text(c, outs + (outs == 1 ? " OUT" : " OUTS"), cond, 1.35f, SUB, px + 5.6f * R, bandY + 5.5f * R, Paint.Align.LEFT, .06f);
            String ab = it.optString("batter"), pi = it.optString("pitcher");
            if (!ab.isEmpty()) labelled(c, "AT BAT", ab, x2, bandY + 3.1f * R, x2e - x2);
            if (!pi.isEmpty()) labelled(c, "PITCHING", pi, x2, bandY + 5.6f * R, x2e - x2);
        } else if (live) {
            String clk = (it.optString("per") + " " + it.optString("clock")).trim();
            text(c, ellip(clk.isEmpty() ? "LIVE" : clk, heavy, 2.7f, c1w), heavy, 2.7f, Color.WHITE, px, bandY + 3.5f * R, Paint.Align.LEFT, 0);
            text(c, ellip(it.optString("lgName"), h.fMed, 1.2f, c1w), h.fMed, 1.2f, SUB, px, bandY + 5.6f * R, Paint.Align.LEFT, 0);
            if (hw >= 0) winLine(c, x2, x2e, bandY + 4.4f * R, a0, a1, hw, true, cs, p);
            else if (!fyNote.isEmpty()) { text(c, ellip(fyNote, h.fSemi, 1.25f, x2e - x2), h.fSemi, 1.25f, GOLD, x2, bandY + 4.3f * R, Paint.Align.LEFT, 0); fyNote = ""; }
            else if (fight && !it.optString("extra").isEmpty()) text(c, ellip(it.optString("extra"), h.fMed, 1.25f, x2e - x2), h.fMed, 1.25f, SOFT, x2, bandY + 4.3f * R, Paint.Align.LEFT, 0);
        } else if (post) {
            text(c, it.optString("per").isEmpty() ? "FINAL" : it.optString("per"), heavy, 2.7f, Color.WHITE, px, bandY + 3.5f * R, Paint.Align.LEFT, 0);
            JSONObject wt = ts.optJSONObject(0).optBoolean("winner") ? ts.optJSONObject(0) : ts.optJSONObject(1).optBoolean("winner") ? ts.optJSONObject(1) : null;
            if (wt != null) text(c, ellip(wt.optString("name") + " win", h.fMed, 1.2f, c1w), h.fMed, 1.2f, SUB, px, bandY + 5.6f * R, Paint.Align.LEFT, 0);
            String hl = it.optString("headline");
            if (!hl.isEmpty()) { label(c, "RECAP", x2, bandY + 2.3f * R); wrap(c, hl, h.fMed, 1.25f, SOFT, x2, bandY + 2.9f * R, x2e - x2, 2); }
            else if (fight && !it.optString("extra").isEmpty()) wrap(c, it.optString("extra"), h.fMed, 1.25f, SOFT, x2, bandY + 2.9f * R, x2e - x2, 2);
        } else {
            // before the game: the start, the line, the venue
            String word = sport.equals("baseball") ? "FIRST PITCH" : sport.equals("hockey") ? "PUCK DROP" : sport.equals("basketball") ? "TIP-OFF" : fight ? "MAIN CARD" : "KICKOFF";
            label(c, word, px, bandY + 2.3f * R);
            long left = it.optLong("at") - System.currentTimeMillis();
            String cd = left <= 0 ? "ANY MINUTE" : left < 3600000L ? "IN " + Math.max(1, left / 60000) + " MIN" : left < 24 * 3600000L ? "IN " + left / 3600000L + "H " + (left % 3600000L) / 60000 + "M" : it.optString("when").toUpperCase(java.util.Locale.US);
            // (too long for the column even a size smaller — "TOMORROW 8:15 P…" — it says the day's short name: "THU 8:15 PM";
            //  the scoreboard above already says "tomorrow")
            if (measure(cd, heavy, 1.6f, 0) > c1w && it.optLong("at") > 0)
                cd = new java.text.SimpleDateFormat("EEE h:mm a", java.util.Locale.US).format(new java.util.Date(it.optLong("at"))).toUpperCase(java.util.Locale.US);
            float cs2 = Math.max(1.3f, Math.min(2.4f, 2.4f * c1w / Math.max(1f, measure(cd, heavy, 2.4f, 0))));      // ("TOMORROW 8:15 PM" a size smaller, not cut)
            text(c, ellip(cd, heavy, cs2, c1w), heavy, cs2, Color.WHITE, px, bandY + 5.3f * R, Paint.Align.LEFT, 0);
            if (!it.optString("line").isEmpty()) labelled(c, "LINE", it.optString("line"), x2, bandY + 3.1f * R, x2e - x2);
            else if (fight && !it.optString("extra").isEmpty()) labelled(c, "CARD", it.optString("extra"), x2, bandY + 3.1f * R, x2e - x2);
            if (!it.optString("venue").isEmpty()) labelled(c, "VENUE", it.optString("venue"), x2, bandY + 5.6f * R, x2e - x2);
        }
        // the right of the band: the last play, else where to watch / your fantasy players
        String last = it.optString("last");
        if (live && !last.isEmpty()) { label(c, "LAST PLAY", c3x, bandY + 2.3f * R); wrap(c, last, h.fMed, 1.2f, SOFT, c3x, bandY + 2.8f * R, c3w, 3); }
        else if (!fyNote.isEmpty()) { label(c, "FANTASY", c3x, bandY + 2.3f * R); wrap(c, fyNote, h.fSemi, 1.2f, GOLD, c3x, bandY + 2.8f * R, c3w, 2); }
        else if (!post) {
            label(c, "WATCH", c3x, bandY + 2.3f * R);
            String wt = tv.isEmpty() ? "No TV listing yet" : on ? tv + " · on your channels" : tv;
            wrap(c, wt, on ? h.fSemi : h.fMed, 1.25f, on ? (GlassPanel.neon() ? GlassPanel.NEON_CYAN : GREEN) : SOFT, c3x, bandY + 2.8f * R, c3w, 2);
        }
        return out;
    }
    /* The scoreboard on a phone held upright: the two teams one above the other (logo, name, record, score) on
       their colours, the clock at the top right, and under them the same band of what's happening, stacked. */
    private Bitmap paintGameHeroTall(JSONObject it) {
        int w = Math.round(heroWidth * R), hh = Math.round(HERO_H * R);
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float rad = SportsLook.card(2f * R);
        Path clip = new Path(); clip.addRoundRect(new RectF(0, 0, w, hh), rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        JSONArray ts = it.optJSONArray("teams");
        String state = it.optString("state"), sport = sportOf(it);
        boolean live = state.equals("in"), post = state.equals("post"), fight = it.optBoolean("card");
        int[] cs = pairCols(ts, fight);
        float bandY = hh - 11.6f * R;
        p.setColor(cs[0]); c.drawRect(0, 0, w, bandY, p);
        Path sp = new Path(); sp.moveTo(0, 12.9f * R); sp.lineTo(w, 11.3f * R); sp.lineTo(w, bandY); sp.lineTo(0, bandY); sp.close();
        p.setColor(cs[1]); c.drawPath(sp, p);
        p.setColor(0x5904070A); c.drawRect(0, 0, w, bandY, p);
        float px = 2f * R;
        // top: LIVE · league · venue, and the clock (or the start)
        float tx = px;
        if (live) {
            float cw0 = measure("LIVE", heavy, 1.05f, .1f) + 2.4f * R;
            p.setColor(LIVE_C); GlassPanel.rr(c, new RectF(px, 1.2f * R, px + cw0, 3.3f * R), .45f * R, .45f * R, p);
            p.setColor(SportsLook.ON_LIVE); c.drawCircle(px + .95f * R, 2.25f * R, .3f * R, p);
            text(c, "LIVE", heavy, 1.05f, SportsLook.ON_LIVE, px + 1.6f * R, 2.65f * R, Paint.Align.LEFT, .1f);
            tx += cw0 + 1f * R;
        }
        String clock = live ? (it.optString("per") + "  " + it.optString("clock")).trim() : post ? (it.optString("per").isEmpty() ? "FINAL" : it.optString("per")) : it.optString("when").toUpperCase(java.util.Locale.US);
        if (live && clock.isEmpty()) clock = "LIVE";
        float clw = measure(clock, heavy, 1.6f, .02f);
        text(c, clock, heavy, 1.6f, live ? GOLD : Color.WHITE, w - px, 2.85f * R, Paint.Align.RIGHT, .02f);
        StringBuilder top = new StringBuilder(it.optString("lgName"));
        if (it.optInt("week") > 0) top.append(" · Week ").append(it.optInt("week"));
        if (!it.optString("note").isEmpty()) top.append(" · ").append(it.optString("note"));
        text(c, ellip(top.toString().toUpperCase(java.util.Locale.US), cond, 1.15f, w - tx - px - clw - 1.5f * R), cond, 1.15f, SOFT, tx, 2.75f * R, Paint.Align.LEFT, .08f);
        // the teams, one above the other
        int poss = it.optInt("poss", -1);
        String s0 = ts.optJSONObject(0).optString("score"), s1 = ts.optJSONObject(1).optString("score");
        boolean scores = (live || post) && !fight && !s0.isEmpty();
        for (int i = 0; i < 2; i++) {
            JSONObject t = ts.optJSONObject(i);
            float cy = (i == 0 ? 7.9f : 15.4f) * R, d = 5.4f * R;
            boolean dim = (post && !t.optBoolean("winner") && !fight) || (live && !lead(ts, i));
            p.setColor(fight ? Ui.WHITE_20 : Color.WHITE); c.drawCircle(px + d / 2, cy, d / 2, p);
            Bitmap lgB = logo(t.optString("logo"), Math.round(d), fight);
            if (lgB != null) {
                float s = Math.min(d * .7f / lgB.getWidth(), d * .7f / lgB.getHeight()), dw = lgB.getWidth() * s, dh = lgB.getHeight() * s;
                c.drawBitmap(lgB, null, new RectF(px + d / 2 - dw / 2, cy - dh / 2, px + d / 2 + dw / 2, cy + dh / 2), p);
            } else text(c, abbr(t).toUpperCase(java.util.Locale.US), heavy, 1.5f, cs[i], px + d / 2, cy + .55f * R, Paint.Align.CENTER, 0);
            String sc = scores ? t.optString("score") : "";
            float scW = sc.isEmpty() ? 0 : measure(sc, heavy, 4.6f, -.02f);
            if (!sc.isEmpty()) text(c, sc, heavy, 4.6f, dim ? SUB : Color.WHITE, w - px, cy + 1.65f * R, Paint.Align.RIGHT, -.02f);
            if (poss == i) football(c, p, w - px - scW - 1.6f * R, cy, .7f * R);
            if (post && t.optBoolean("winner")) { Path tri = new Path(); float ax = w - px - scW - 1.2f * R; tri.moveTo(ax, cy - .7f * R); tri.lineTo(ax, cy + .7f * R); tri.lineTo(ax - .9f * R, cy); tri.close(); p.setColor(GOLD); c.drawPath(tri, p); }
            float nx = px + d + 1.3f * R, nmax = w - nx - px - scW - 3f * R;
            String nm = ((t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString(fight ? "full" : "name")).toUpperCase(java.util.Locale.US);
            float ns = measure(nm, heavy, 2.3f, .01f) > nmax ? 1.8f : 2.3f;
            text(c, ellip(nm, heavy, ns, nmax), heavy, ns, dim ? SUB : Color.WHITE, nx, cy + .15f * R, Paint.Align.LEFT, .01f);
            String sub = t.optString("rec") + (t.optBoolean("fav") ? (t.optString("rec").isEmpty() ? "" : "  ·  ") + "★ YOUR TEAM" : "");
            if (!sub.isEmpty()) text(c, ellip(sub, h.fMed, 1.15f, nmax), h.fMed, 1.15f, t.optBoolean("fav") ? GOLD : SOFT, nx, cy + 2f * R, Paint.Align.LEFT, 0);
        }
        // the band: what's happening, stacked
        p.setColor(0xE6030508); c.drawRect(0, bandY, w, hh, p);
        float bw = w - 2 * px, y1 = bandY + 2.7f * R, y2 = bandY + 4.1f * R, y3 = bandY + 8.2f * R;
        String a0 = abbr(ts.optJSONObject(0)), a1 = abbr(ts.optJSONObject(1));
        float hw = (float) it.optDouble("homeWin", -1);
        String tv = it.optString("tv"); boolean on = it.optBoolean("tvOn");
        Integer mine = playersIn.get(it.optString("k").split(":")[0]);
        boolean usedSecond = false;
        if (live && (!it.optString("down").isEmpty() || it.optDouble("ball", -1) >= 0)) {
            boolean red = it.optBoolean("red");
            String dn = it.optString("down").toUpperCase(java.util.Locale.US);
            text(c, dn.isEmpty() ? "LIVE" : dn, heavy, 2.1f, red ? LIVE_C : Color.WHITE, px, y1, Paint.Align.LEFT, 0);
            String who = poss == 0 ? a0 : poss == 1 ? a1 : "", spot = it.optString("spot");
            String sl = (red ? "RED ZONE · " : "") + (who.isEmpty() ? "" : who + " ball") + (spot.isEmpty() ? "" : (who.isEmpty() ? "Ball on " : " on ") + spot);
            float dw0 = measure(dn.isEmpty() ? "LIVE" : dn, heavy, 2.1f, 0) + 1.2f * R;
            text(c, ellip(sl, h.fMed, 1.1f, bw - dw0), h.fMed, 1.1f, red ? 0xFFFFB4A1 : SUB, px + dw0, y1 - .1f * R, Paint.Align.LEFT, 0);
            drawField(c, p, it, cs, px, y2 - .2f * R, bw, 1.9f * R);
            if (hw >= 0) winLine(c, px, w - px, y2 + 3.6f * R, a0, a1, hw, false, cs, p);
            usedSecond = true;
        } else if (live && it.has("outs")) {
            JSONArray bs = it.optJSONArray("bases");
            float dx = px + 1.8f * R, dy = y1 - .5f * R;
            for (int b = 0; b < 3; b++) {
                boolean onb = bs != null && bs.optBoolean(b);
                float bx = b == 0 ? dx + 1.2f * R : b == 1 ? dx : dx - 1.2f * R, byy = b == 1 ? dy - 1.2f * R : dy;
                Path dia = new Path(); float q = .7f * R;
                dia.moveTo(bx, byy - q); dia.lineTo(bx + q, byy); dia.lineTo(bx, byy + q); dia.lineTo(bx - q, byy); dia.close();
                if (onb) { p.setColor(GOLD); c.drawPath(dia, p); }
                else { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, .12f * R)); p.setColor(FAINT); c.drawPath(dia, p); p.setStyle(Paint.Style.FILL); }
            }
            int outs = it.optInt("outs");
            text(c, it.optInt("balls") + "–" + it.optInt("strikes") + "  ·  " + outs + (outs == 1 ? " OUT" : " OUTS"), heavy, 1.8f, Color.WHITE, px + 4.4f * R, y1, Paint.Align.LEFT, 0);
            String ab = it.optString("batter"), pi = it.optString("pitcher");
            if (!ab.isEmpty() || !pi.isEmpty()) labelled(c, "AT BAT", ab + (pi.isEmpty() ? "" : "   ·   P " + pi), px, y2 + 1.9f * R, bw);
            usedSecond = true;
        } else if (live) {
            if (hw >= 0) { winLine(c, px, w - px, y1, a0, a1, hw, true, cs, p); usedSecond = true; }
            else if (fight && !it.optString("extra").isEmpty()) text(c, ellip(it.optString("extra"), h.fMed, 1.2f, bw), h.fMed, 1.2f, SOFT, px, y1, Paint.Align.LEFT, 0);
        } else if (post) {
            JSONObject wt = ts.optJSONObject(0).optBoolean("winner") ? ts.optJSONObject(0) : ts.optJSONObject(1).optBoolean("winner") ? ts.optJSONObject(1) : null;
            text(c, wt == null ? "FINAL" : (wt.optString("name") + " win").toUpperCase(java.util.Locale.US), heavy, 1.9f, Color.WHITE, px, y1, Paint.Align.LEFT, 0);
            String hl = it.optString("headline");
            if (!hl.isEmpty()) { wrap(c, hl, h.fMed, 1.2f, SOFT, px, y2 - .2f * R, bw, 2); usedSecond = true; }
        } else {
            String word = sport.equals("baseball") ? "FIRST PITCH" : sport.equals("hockey") ? "PUCK DROP" : sport.equals("basketball") ? "TIP-OFF" : fight ? "MAIN CARD" : "KICKOFF";
            long left = it.optLong("at") - System.currentTimeMillis();
            String cd = left <= 0 ? "ANY MINUTE" : left < 3600000L ? "IN " + Math.max(1, left / 60000) + " MIN" : left < 24 * 3600000L ? "IN " + left / 3600000L + "H " + (left % 3600000L) / 60000 + "M" : it.optString("when").toUpperCase(java.util.Locale.US);
            float lw = measure(word, cond, 1.05f, .1f) + 1f * R;
            label(c, word, px, y1 - .15f * R);
            text(c, cd, heavy, 1.9f, Color.WHITE, px + lw, y1, Paint.Align.LEFT, 0);
            if (!it.optString("line").isEmpty()) { labelled(c, "LINE", it.optString("line"), px, y2 + 1.4f * R, bw); usedSecond = true; }
            if (!it.optString("venue").isEmpty()) { labelled(c, "VENUE", it.optString("venue"), px, y2 + (usedSecond ? 3.4f : 1.4f) * R, bw); usedSecond = true; }
        }
        // last: the last play, else your fantasy players / where to watch
        String last = it.optString("last");
        float ly = usedSecond ? y3 : y2 + .3f * R;
        if (live && !last.isEmpty()) { label(c, "LAST PLAY", px, ly); wrap(c, last, h.fMed, 1.1f, SOFT, px + measure("LAST PLAY", cond, 1.05f, .1f) + 1f * R, ly - 1f * R, bw - measure("LAST PLAY", cond, 1.05f, .1f) - 1f * R, 2); }
        else if (mine != null && mine > 0) text(c, ellip("★ " + mine + " of your fantasy players in this game", h.fSemi, 1.15f, bw), h.fSemi, 1.15f, GOLD, px, ly, Paint.Align.LEFT, 0);
        else if (!post) {
            String wt = tv.isEmpty() ? "No TV listing yet" : (on ? "▶  OK · Watch on " : "On ") + tv;
            text(c, ellip(wt, on ? h.fSemi : h.fMed, 1.2f, bw), on ? h.fSemi : h.fMed, 1.2f, on ? GREEN : SOFT, px, ly, Paint.Align.LEFT, 0);
        }
        return out;
    }
    /** a small label's face: Neon Grid's terminal face on the TV */
    private Typeface labTf() { return GlassPanel.neon() && !h.portrait ? h.fMono : cond; }
    private void label(Canvas c, String s, float x, float y) { text(c, s, labTf(), 1.05f, GOLD, x, y, Paint.Align.LEFT, .1f); }
    private void labelled(Canvas c, String lab, String val, float x, float y, float maxW) {
        float lw = measure(lab, labTf(), 1.05f, .1f) + 1f * R;
        text(c, lab, labTf(), 1.05f, GOLD, x, y, Paint.Align.LEFT, .1f);
        text(c, ellip(val, h.fMed, 1.3f, maxW - lw), h.fMed, 1.3f, SOFT, x + lw, y, Paint.Align.LEFT, 0);
    }
    /** text wrapped onto a few lines below y (the top of the first line) */
    private void wrap(Canvas c, String s, Typeface tf, float sizeRem, int color, float x, float y, float width, int maxLines) {
        TextPaint wp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        wp.setTypeface(tf); wp.setTextSize(sizeRem * R); wp.setColor(color);
        StaticLayout sl = StaticLayout.Builder.obtain(s, 0, s.length(), wp, Math.max(1, Math.round(width)))
                .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0, 1.12f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
        c.save(); c.translate(x, y); sl.draw(c); c.restore();
    }
    /** "CAR 36%   WIN CHANCE   GB 64%" (with a bar split in the teams' colours when there's no field above it) */
    private void winLine(Canvas c, float x, float xe, float y, String a0, String a1, float home, boolean bar, int[] cs, Paint p) {
        int hp = Math.round(home * 100), ap = 100 - hp;
        text(c, a0 + " " + ap + "%", cond, 1.3f, ap > hp ? Color.WHITE : SUB, x, y, Paint.Align.LEFT, 0);
        text(c, a1 + " " + hp + "%", cond, 1.3f, hp > ap ? Color.WHITE : SUB, xe, y, Paint.Align.RIGHT, 0);
        text(c, "WIN CHANCE", cond, 1.0f, DIMTXT, (x + xe) / 2, y - .05f * R, Paint.Align.CENTER, .1f);
        if (bar && GlassPanel.neon()) {      // Neon Grid: a segmented meter, ten blocks, cyan for one side and magenta for the other
            float by = y + 1.1f * R, bh = .6f * R, gap = .3f * R, sw = ((xe - x) - gap * 9) / 10f;
            int on = Math.round(ap / 10f);
            for (int k = 0; k < 10; k++) { p.setColor(k < on ? GlassPanel.NEON_CYAN : GlassPanel.NEON_MAGENTA); float bx = x + k * (sw + gap); c.drawRect(bx, by, bx + sw, by + bh, p); }
        } else if (bar) {
            float by = y + 1.1f * R, bh = .6f * R, split = x + (xe - x) * ap / 100f;
            p.setColor(cs[0]); GlassPanel.rr(c, new RectF(x, by, split, by + bh), bh / 2, bh / 2, p);
            p.setColor(cs[1]); GlassPanel.rr(c, new RectF(split, by, xe, by + bh), bh / 2, bh / 2, p);
            p.setColor(Color.WHITE); c.drawRect(split - .1f * R, by - .2f * R, split + .1f * R, by + bh + .2f * R, p);
        }
    }
    /** the field: end zones in the teams' colours, the yard lines, the line of scrimmage (blue) and the line to gain (gold), and the ball */
    private void drawField(Canvas c, Paint p, JSONObject it, int[] cs, float x, float y, float w, float fh) {
        float ez = w * .08f, play = w - 2 * ez;
        RectF f = new RectF(x, y, x + w, y + fh);
        c.save();
        Path cl = new Path();
        if (GlassPanel.neon()) GlassPanel.Chamfer.shape(cl, f.left, f.top, f.right, f.bottom, Math.min(fh * .3f, .8f * R));      // (Neon Grid: cut)
        else cl.addRoundRect(f, .45f * R, .45f * R, Path.Direction.CW);
        c.clipPath(cl);
        p.setColor(0xFF2A6B3F); c.drawRect(f, p);
        p.setColor(cs[0]); c.drawRect(x, y, x + ez, y + fh, p);
        p.setColor(cs[1]); c.drawRect(x + w - ez, y, x + w, y + fh, p);
        for (int yd = 10; yd < 100; yd += 10) { p.setColor(yd == 50 ? Ui.WHITE_50 : Ui.WHITE_25); float lx = x + ez + play * yd / 100f; c.drawRect(lx - Math.max(1, .05f * R), y, lx + Math.max(1, .05f * R), y + fh, p); }
        float ball = (float) it.optDouble("ball", -1), first = (float) it.optDouble("first", -1);
        if (ball >= 0) {
            float bx = x + ez + play * ball / 100f;
            p.setColor(0xFF4FC3F7); c.drawRect(bx - .12f * R, y, bx + .12f * R, y + fh, p);
            if (first >= 0) { float fx = x + ez + play * first / 100f; p.setColor(GOLD); c.drawRect(fx - .14f * R, y, fx + .14f * R, y + fh, p); }
            p.setColor(0xFF8A4B1F); RectF bo = new RectF(bx - .8f * R, y + fh / 2 - .5f * R, bx + .8f * R, y + fh / 2 + .5f * R); c.drawOval(bo, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, .12f * R)); p.setColor(Color.WHITE); c.drawOval(bo, p); p.setStyle(Paint.Style.FILL);
        }
        c.restore();
    }

    /* your teams down the right: each a dark card with the team's short name huge and faint in its colour, its logo
       in a disc of that colour, the name and record, and the game's state; your fantasy team's points last */
    private float[] sideCard(int i) {
        int n = Math.max(1, sideItems.size());
        float top = 2.6f, gap = .8f, ch = h.portrait ? 6.4f : Math.min(6.4f, (HERO_H - top - (n - 1) * gap) / n);
        return new float[] { top + i * (ch + gap), ch };
    }
    private String sideKey = "";
    /** the your-teams column's height (rem) when it's stacked under the scoreboard */
    private float sideH() { int n = Math.max(1, sideItems.size()); return 2.6f + n * 6.4f + (n - 1) * .8f; }
    private void paintSide() {
        if (thumb) { if (phone != null) phone.invalidate(); return; }
        final List<Side> items = new ArrayList<>(sideItems);
        StringBuilder kb = new StringBuilder();
        for (Side s : items) kb.append(s.kind).append(s.team == null ? "" : s.team.optString("full") + s.team.optString("pts") + s.team.optString("proj") + s.team.optInt("left")).append(s.game == null ? "" : s.game.optString("k") + placesOf(s.game)).append('|');
        final String key = kb.toString();
        if (key.equals(sideKey)) return;
        sideKey = key;
        final int w = h.px(SIDE_W), hh = h.px(h.portrait ? sideH() : HERO_H);
        painter.execute(new Runnable() { @Override public void run() {
            final Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            text(c, "YOUR TEAMS", heavy, 1.15f, GOLD, 0, 1.7f * R, Paint.Align.LEFT, .14f);
            for (int i = 0; i < items.size(); i++) paintSideCard(c, p, items.get(i), sideCard(i), w);
            main().post(new Runnable() { @Override public void run() { if (key.equals(sideKey)) side.setImageBitmap(out); } });
        } });
    }
    private void paintSideCard(Canvas c, Paint p, Side s, float[] cr, int w) {
        float top = cr[0] * R, ch = cr[1] * R, rad = SportsLook.card(1.4f * R);
        RectF rc = new RectF(0, top, w, top + ch);
        boolean live = s.game != null && "in".equals(s.game.optString("state"));
        c.save();
        Path cl = new Path();
        if (GlassPanel.neon()) SportsLook.cutPath(cl, rc, R);      // (Neon Grid: two corners cut)
        else cl.addRoundRect(rc, rad, rad, Path.Direction.CW);
        c.clipPath(cl);
        p.setColor(CARD); c.drawRect(rc, p);
        int col; String mark, name, rec, st; int stc;
        if (s.kind.equals("team")) {
            JSONObject t = s.team, g = s.game;
            col = teamCol(t, 0xFF3A4A66);
            mark = abbr(t).toUpperCase(java.util.Locale.US);
            name = (t.optInt("rank") > 0 ? "#" + t.optInt("rank") + " " : "") + t.optString("name");
            rec = t.optString("rec");
            JSONArray ts = g.optJSONArray("teams");
            JSONObject o = ts.optJSONObject(1 - s.idx);
            String vs = (s.idx == 1 ? "vs " : "at ") + abbr(o);
            String state = g.optString("state");
            String my = t.optString("score"), their = o.optString("score");
            if (state.equals("in")) {
                double a = num(my), b = num(their);
                st = "LIVE · " + (a > b ? "Up " : a < b ? "Down " : "Tied ") + my + "–" + their + " " + vs + " · " + status(g);
                stc = LIVE_C;
            } else if (state.equals("post")) {
                st = (t.optBoolean("winner") ? "W " : o.optBoolean("winner") ? "L " : "") + my + "–" + their + " " + vs + " · Final";
                stc = SUB;
            } else {
                st = g.optString("when") + " " + vs + (g.optString("tv").isEmpty() ? "" : " · " + g.optString("tv"));
                stc = GOLD;
            }
        } else if (s.kind.equals("fy")) {
            col = 0xFF5B4BD6; mark = "FANTASY";
            JSONObject t = s.team;
            if (t == null) { name = "My fantasy team"; rec = ""; st = "OK to pick your players"; stc = SUB; }
            else {
                name = t.optString("name").isEmpty() ? "My fantasy team" : t.optString("name");
                rec = t.optInt("week") > 0 ? "Week " + t.optInt("week") : "";
                int left = t.optInt("left"), pl = t.optInt("playing");
                st = t.optString("pts") + " pts" + (t.optString("proj").isEmpty() ? "" : " · Proj " + t.optString("proj")) + (pl > 0 ? " · " + pl + " playing" : left > 0 ? " · " + left + " to play" : "");
                stc = pl > 0 ? LIVE_C : GOLD;
            }
        } else { col = 0xFF2E7D4F; mark = "TEAMS"; name = "Follow your teams"; rec = ""; st = "OK to pick your sports and teams"; stc = SUB; }
        // the big faint mark
        int mc = lum(col) < .1f ? Color.rgb((Color.red(col) + 90) / 2 + 20, (Color.green(col) + 90) / 2 + 20, (Color.blue(col) + 90) / 2 + 20) : col;
        text(c, mark, heavy, ch / R * 1.45f, alpha(mc, .17f), w + .5f * R, top + ch * 1.08f, Paint.Align.RIGHT, -.02f);
        // the disc
        float d = ch * .64f, dcx = 1.2f * R + d / 2, dcy = top + ch / 2;
        if (s.kind.equals("team")) disc(c, p, s.team, col, dcx, dcy, d);
        else { p.setColor(col); c.drawCircle(dcx, dcy, d / 2, p); text(c, s.kind.equals("fy") ? "★" : "+", h.fSemi, d / R * .5f, Color.WHITE, dcx, dcy + d * .18f, Paint.Align.CENTER, 0); }
        float nx = dcx + d / 2 + 1.1f * R, maxW = w - nx - 1f * R;
        // (after the record, where the team stands, as much of it as there's room for beside the name)
        String[] pl = s.kind.equals("team") ? places.get(s.game.optString("lg") + ":" + s.team.optString("id")) : null;
        if (pl != null) {
            float room = maxW - measure(name, cond, 1.75f, 0) - .8f * R;
            String a = (rec.isEmpty() ? "" : rec + "  ·  ") + pl[0], b = pl[1].isEmpty() ? a : a + "  ·  " + pl[1];
            if (measure(b, h.fReg, 1.15f, 0) <= room) rec = b; else if (measure(a, h.fReg, 1.15f, 0) <= room) rec = a;
        }
        String nm = ellip(name, cond, 1.75f, maxW - (rec.isEmpty() ? 0 : measure(rec, h.fReg, 1.15f, 0) + .8f * R));
        text(c, nm, cond, 1.75f, Color.WHITE, nx, top + ch * .46f, Paint.Align.LEFT, 0);
        if (!rec.isEmpty()) text(c, rec, h.fReg, 1.15f, TER, nx + measure(nm, cond, 1.75f, 0) + .7f * R, top + ch * .46f, Paint.Align.LEFT, 0);
        text(c, ellip(st, h.fSemi, 1.15f, maxW), h.fSemi, 1.15f, stc, nx, top + ch * .78f, Paint.Align.LEFT, 0);
        c.restore();
        if (GlassPanel.neon()) {      // Neon Grid: a cyan hairline round the cut card, a bar down the left edge, magenta while live, cyan otherwise
            SportsLook.hair(c, p, rc, R, live ? 0x99FF2E97 : SportsLook.HAIR);
            p.setStyle(Paint.Style.FILL); p.setColor(live ? LIVE_C : 0xB319E6FF);
            c.drawRect(0, top + Math.min(ch * .3f, .8f * R), Math.max(2, .3f * R), top + ch, p);      // (below the cut corner)
            return;
        }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1, (live ? .14f : .08f) * R)); p.setColor(live ? LIVE_C : EDGE);
        float sw = p.getStrokeWidth() / 2;
        GlassPanel.rr(c, new RectF(sw, top + sw, w - sw, top + ch - sw), rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }
    private static double num(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return -1; } }

    /** the leagues you follow, as chips (logo, name, how many games, how many live): the one you're in is lit */
    private final class Rail extends View {
        private final List<int[]> rowsOf = new ArrayList<>();       // {row}
        private final List<String> names = new ArrayList<>(), icons = new ArrayList<>(), lgs = new ArrayList<>(), emoji = new ArrayList<>();
        private final List<int[]> counts = new ArrayList<>();       // {games, live}
        private final Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Map<String, Bitmap> got = new HashMap<>();
        final List<RectF> chips = new ArrayList<>();               // where each chip was drawn (for a finger)
        Rail(android.content.Context c) { super(c); }
        /** showing the leagues' Results rows (the Results tab) rather than their games today */
        boolean results;
        String lgAt(int i) { return i >= 0 && i < lgs.size() ? lgs.get(i) : ""; }
        int indexOf(String lg) { return lgs.indexOf(lg); }
        int count() { return rowsOf.size(); }
        int rowOf(int i) { return i >= 0 && i < rowsOf.size() ? rowsOf.get(i)[0] : -1; }
        void rebuild() {
            rowsOf.clear(); names.clear(); icons.clear(); lgs.clear(); emoji.clear(); counts.clear();
            results = tab.equals("Results");
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = off; i < allRows.size(); i++) {
                if (resRows.contains(i) != results) continue;
                JSONArray it = allRows.get(i);
                String t = allTitles.get(i);
                if (t.toLowerCase(java.util.Locale.US).startsWith("live now") || t.toLowerCase(java.util.Locale.US).startsWith("my teams") || it.length() == 0) continue;
                JSONObject f = it.optJSONObject(0);
                String lg = f.optString("lg");
                if (lg.isEmpty() || !seen.add(lg)) continue;
                int games = 0, live = 0;
                for (int k = 0; k < it.length(); k++) { JSONObject g = it.optJSONObject(k); if (g.optJSONArray("teams") == null) continue; games++; if ("in".equals(g.optString("state"))) live++; }
                rowsOf.add(new int[] { i }); names.add(f.optString("lgName")); icons.add(f.optString("lgLogo").isEmpty() ? leagueLogo(lg) : f.optString("lgLogo")); lgs.add(lg); emoji.add(f.optString("icon"));
                counts.add(new int[] { games, live });
            }
            for (final String u : icons) if (!u.isEmpty() && !got.containsKey(u)) {
                got.put(u, null);
                painter.execute(new Runnable() { @Override public void run() {
                    final Bitmap b = logo(u, h.px(3f), false);     // (drawn on a white disc: the light-background version)
                    main().post(new Runnable() { @Override public void run() { got.put(u, b); invalidate(); } });
                } });
            }
            setVisibility(rowsOf.isEmpty() ? GONE : VISIBLE);
            invalidate();
        }
        private float[] ws = new float[0], nws = new float[0];
        private String label(int i) { String n = names.get(i); return GlassPanel.airLike() ? n.toUpperCase(java.util.Locale.US) : n; }
        private float sp() { return GlassPanel.airLike() ? .05f : 0; }
        /** where each league is (slid along so the one you're on is on screen) */
        private void lay() {
            float hh = SportsLook.CTRL_H * R, top = (4.4f - SportsLook.CTRL_H) / 2 * R, x = PAD * R, d = (SportsLook.CTRL_H - 1f) * R;
            int n = rowsOf.size();
            if (ws.length != n) { ws = new float[n]; nws = new float[n]; }
            float selR = 0;
            for (int i = 0; i < n; i++) {
                int[] cn = counts.get(i);
                nws[i] = NativeSports.this.measure(label(i), h.fSemi, SportsLook.T_CTRL, sp());
                ws[i] = .5f * R + d + .8f * R + nws[i] + .8f * R + NativeSports.this.measure(cn[1] > 0 ? cn[1] + " LIVE" : String.valueOf(cn[0]), cond, SportsLook.T_LABEL, .04f) + SportsLook.CTRL_PAD * R;
                if (i <= leagueSel) selR += ws[i] + (i > 0 ? .8f * R : 0);
            }
            float auto = Math.max(0, x + selR - (getWidth() - PAD * R));
            if (thumb) {
                // (a phone: the row stays where a finger left it)
                float total = 0; for (int i = 0; i < n; i++) total += ws[i] + (i > 0 ? .8f * R : 0);
                slideMax = Math.max(0, total + 2 * PAD * R - getWidth());
                if (!fingered) slideX = auto;
                slideX = Math.max(0, Math.min(slideMax, slideX));
                x -= slideX;
            } else x -= auto;
            chips.clear();
            for (int i = 0; i < n; i++) { chips.add(new RectF(x, top, x + ws[i], top + hh)); x += ws[i] + .8f * R; }
        }
        float slideX, slideMax; boolean fingered;
        float maxX() { return slideMax; }
        void slideTo(float x) { fingered = true; slideX = Math.max(0, Math.min(slideMax, x)); invalidate(); }
        /** a chip that was tapped while partly off the edge comes fully in */
        void bring(int i) {
            if (!thumb || i < 0 || i >= chips.size()) return;
            RectF c = chips.get(i); float pad = PAD * R;
            fingered = true;
            if (c.left < pad) slideX -= pad - c.left; else if (c.right > getWidth() - pad) slideX += c.right - (getWidth() - pad);
        }
        /** a league's chip, in this view's own coordinates (null before there's room to lay them out) */
        RectF chipAt(int i) {
            if (getWidth() <= 0) return null;
            lay();
            return i >= 0 && i < chips.size() ? chips.get(i) : null;
        }
        @Override protected void onDraw(Canvas c) {
            lay();
            float d = (SportsLook.CTRL_H - 1f) * R;
            int cur = tab.equals("Today") || tab.equals("Results") ? leagueSel : -1;
            boolean foc = zone.equals("rail");
            for (int i = 0; i < chips.size(); i++) {
                RectF chip = chips.get(i);
                if (chip.left > getWidth()) break;
                if (chip.right < 0) continue;
                boolean lit = i == cur || (foc && i == leagueSel);
                int[] n = counts.get(i);
                String cnt = n[1] > 0 ? n[1] + " LIVE" : String.valueOf(n[0]);
                SportsLook.ctrl(c, rp, chip, R, lit);
                float dcx = chip.left + .5f * R + d / 2, dcy = chip.centerY();
                Bitmap b = got.get(icons.get(i));
                rp.setColor(lit ? 0xFFEEF1F5 : Color.WHITE); c.drawCircle(dcx, dcy, d / 2, rp);
                if (b != null) {
                    float s0 = Math.min(d * .66f / b.getWidth(), d * .66f / b.getHeight());
                    float dw = b.getWidth() * s0, dh = b.getHeight() * s0;
                    c.drawBitmap(b, null, new RectF(dcx - dw / 2, dcy - dh / 2, dcx + dw / 2, dcy + dh / 2), rp);
                } else if (!emoji.get(i).isEmpty()) text(c, emoji.get(i), h.fReg, 1.2f, Color.BLACK, dcx, dcy + .42f * R, Paint.Align.CENTER, 0);
                float tx = chip.left + .5f * R + d + .8f * R;
                int st = SportsLook.ctrlText(lit);
                text(c, label(i), h.fSemi, SportsLook.T_CTRL, st, tx, dcy + .46f * R, Paint.Align.LEFT, sp());
                // (how many games; while some are on, how many of those: orange, or the chosen words' own colour on a chosen chip)
                int cc = lit ? (st & 0x00FFFFFF) | Ui.BLACK_70 : n[1] > 0 ? LIVE_C : DIMTXT;
                text(c, cnt, cond, SportsLook.T_LABEL, cc, tx + nws[i] + .8f * R, dcy + .42f * R, Paint.Align.LEFT, .04f);
            }
        }
    }

    /** a fantasy player's card: position, name, their game and score, their line so far (or injury) */
    private void paintPlayer(Canvas c, JSONObject it, int w, int hh, Paint p) {
        if (it.optBoolean("fyTeam")) { paintTeam(c, it, w, hh, p); return; }
        JSONArray ts = it.optJSONArray("teams");
        String abbr = it.optString("abbr");
        int tc = 0xFF3A4A66;
        String logoUrl = "";
        if (ts != null) for (int i = 0; i < ts.length(); i++) if (ts.optJSONObject(i).optString("abbr").equals(abbr)) { tc = parse(ts.optJSONObject(i).optString("color"), tc); logoUrl = ts.optJSONObject(i).optString("logo"); }
        boolean live = "in".equals(it.optString("state")), post = "post".equals(it.optString("state"));
        boolean nn = GlassPanel.neon();      // (Neon Grid: violet, not blue-slate)
        p.setShader(new LinearGradient(0, 0, 0, hh, nn ? 0xFF170C30 : 0xFF141C2B, nn ? 0xFF120A26 : 0xFF0B111C, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p);
        p.setShader(new LinearGradient(w, 0, w * .35f, hh, alpha(tc, .55f), alpha(tc, 0), Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p);
        p.setShader(null);
        // the player's photo (or the team's logo) on the right, fading in
        Bitmap ph = it.optString("photo").isEmpty() ? null : logo(it.optString("photo"), h.px(11));
        if (ph == null && !logoUrl.isEmpty()) ph = logo(logoUrl, h.px(8));
        if (ph != null) {
            float bh = hh * (it.optString("photo").isEmpty() ? .55f : .86f), s = bh / ph.getHeight(), bw = ph.getWidth() * s;
            float x = w - bw - (it.optString("photo").isEmpty() ? 1.2f * R : 0), y = hh - bh - (it.optString("photo").isEmpty() ? 2.2f * R : 0);
            p.setAlpha(it.optBoolean("bench") ? 120 : 235); c.drawBitmap(ph, null, new RectF(x, y, x + bw, y + bh), p); p.setAlpha(255);
            p.setShader(new LinearGradient(x - .5f * R, 0, x + bw * .55f, 0, nn ? 0xFF150B2C : 0xFF101826, nn ? 0x00150B2C : 0x00101826, Shader.TileMode.CLAMP)); c.drawRect(x - R, 0, x + bw, hh, p); p.setShader(null);
        }
        p.setColor(live ? LIVE_C : alpha(tc, .9f)); c.drawRect(0, 0, w, live ? .22f * R : .14f * R, p);
        float px = 1.3f * R;
        // position chip · team, and the game's state
        String pos = it.optString("pos");
        int pc = pos.equals("QB") ? RED_C : pos.equals("RB") ? 0xFF30D158 : pos.equals("WR") ? 0xFF0A84FF : pos.equals("TE") ? GOLD : pos.equals("K") ? 0xFFBF5AF2 : 0xFF8E8E93;
        float cw = measure(pos, h.fSemi, .85f, .04f) + 1.1f * R;
        p.setColor(alpha(pc, .3f)); GlassPanel.rr(c, new RectF(px, 1.1f * R, px + cw, 2.6f * R), .4f * R, .4f * R, p);
        text(c, pos, h.fSemi, .85f, pc, px + cw / 2, 2.15f * R, Paint.Align.CENTER, .04f);
        text(c, abbr + (it.optBoolean("bench") ? " · BENCH" : ""), h.fSemi, .9f, Ui.WHITE_60, px + cw + .7f * R, 2.15f * R, Paint.Align.LEFT, .06f);
        // fantasy points (and the projection) at the top right
        String pts = it.optString("pts"), pj = it.optString("proj");
        if (!pts.isEmpty() || !pj.isEmpty()) {
            float rx = w - px;
            if (!pts.isEmpty()) {
                Typeface ptf = nn ? h.fDisp : Typeface.create(h.fSemi, Typeface.BOLD);      // (Neon Grid: points in the display face)
                p.setColor(Ui.BLACK_70); float tw = measure(pts, ptf, nn ? 1.7f : 1.9f, 0) + 1.2f * R;
                GlassPanel.rr(c, new RectF(rx - tw, .9f * R, rx, 3.4f * R), .6f * R, .6f * R, p);
                text(c, pts, ptf, nn ? 1.7f : 1.9f, live ? GOLD : Color.WHITE, rx - .6f * R, 2.85f * R, Paint.Align.RIGHT, 0);
                if (!pj.isEmpty()) text(c, "proj " + pj, h.fMed, .85f, Ui.WHITE_85, rx - .2f * R, 4.5f * R, Paint.Align.RIGHT, 0);
            } else {
                p.setColor(Ui.BLACK_60); float tw = measure("proj " + pj, h.fSemi, 1f, 0) + 1.2f * R;
                GlassPanel.rr(c, new RectF(rx - tw, .9f * R, rx, 2.9f * R), .6f * R, .6f * R, p);
                text(c, "proj " + pj, h.fSemi, 1f, Ui.WHITE_95, rx - .6f * R, 2.3f * R, Paint.Align.RIGHT, 0);
            }
        }
        // the name
        float nameMax = w - 2 * px - (ph != null ? 5 * R : 0) - (!pts.isEmpty() || !pj.isEmpty() ? 2 * R : 0);
        text(c, ellip(it.optString("name"), h.fSemi, 1.55f, nameMax), h.fSemi, 1.55f, it.optBoolean("bench") ? Ui.WHITE_75 : Color.WHITE, px, 4.9f * R, Paint.Align.LEFT, 0);
        // the game
        String game = it.optString("opp") + (it.optString("score").isEmpty() ? "" : "   " + it.optString("score"));
        String when = it.optString("when");
        if (!it.optString("opp").isEmpty()) {
            text(c, ellip(game, h.fMed, 1.05f, nameMax), h.fMed, 1.05f, Ui.WHITE_85, px, 6.9f * R, Paint.Align.LEFT, 0);
            if (live) { float tw = measure(when.replaceFirst("^LIVE · ", ""), h.fSemi, .95f, 0); p.setColor(LIVE_C); c.drawCircle(px + .27f * R, 8.5f * R, .27f * R, p);
                text(c, ellip(when.replaceFirst("^LIVE · ", ""), h.fSemi, .95f, nameMax - R), h.fSemi, .95f, LIVE_C, px + .8f * R, 8.85f * R, Paint.Align.LEFT, 0); }
            else text(c, ellip(when + (it.optString("tv").isEmpty() || post ? "" : " · " + it.optString("tv")), h.fSemi, .95f, nameMax), h.fSemi, .95f, post ? Ui.WHITE_60 : nn ? GlassPanel.NEON_CYAN : GREEN, px, 8.85f * R, Paint.Align.LEFT, 0);
        } else text(c, "No game this week", h.fMed, 1.05f, Ui.WHITE_60, px, 6.9f * R, Paint.Align.LEFT, 0);
        // the line so far, an injury, or the last alert
        String st = it.optString("status");
        float by = hh - 1.1f * R;
        if (!st.isEmpty() && !(live && !it.optString("line").isEmpty())) {
            boolean bad = st.equals("O") || st.startsWith("IR") || st.equals("D") || st.equals("SUSP");
            String lab = it.optString("statusFull") + (it.optString("note").isEmpty() ? "" : " · " + it.optString("note"));
            float bw = Math.min(w - 2 * px, measure(lab, h.fSemi, .9f, 0) + 1.4f * R);
            p.setColor(bad ? 0x40FF453A : nn ? 0x4019E6FF : 0x40FFD60A); GlassPanel.rr(c, new RectF(px, by - 1.35f * R, px + bw, by + .45f * R), .5f * R, .5f * R, p);
            text(c, ellip(lab, h.fSemi, .9f, bw - 1.4f * R), h.fSemi, .9f, bad ? RED_C : GOLD, px + .7f * R, by - .15f * R, Paint.Align.LEFT, 0);
        } else if (!it.optString("line").isEmpty()) {
            text(c, ellip(it.optString("line"), h.fSemi, 1f, w - 2 * px), h.fSemi, 1f, Color.WHITE, px, by, Paint.Align.LEFT, 0);
        } else if (!it.optString("last").isEmpty()) {
            text(c, ellip("Last: " + it.optString("last"), h.fReg, .95f, w - 2 * px), h.fReg, .95f, Ui.WHITE_75, px, by, Paint.Align.LEFT, 0);
        }
    }

    /** your team: points so far, the projection, who's still to play */
    private void paintTeam(Canvas c, JSONObject it, int w, int hh, Paint p) {
        p.setShader(new LinearGradient(0, 0, w, hh, 0xFF2A1F4D, 0xFF0E0B1E, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p); p.setShader(null);
        p.setColor(Ui.WHITE_7); for (float x = -hh; x < w; x += .7f * R) c.drawLine(x, hh, x + hh, 0, p);
        boolean live = it.optInt("playing") > 0;
        p.setColor(live ? LIVE_C : 0xFF8E7BFF); c.drawRect(0, 0, w, live ? .22f * R : .14f * R, p);
        float px = 1.3f * R;
        text(c, ellip(it.optString("name").toUpperCase(java.util.Locale.US), h.fSemi, .95f, w - 2 * px - 6 * R), h.fSemi, .95f, Ui.WHITE_75, px, 2.1f * R, Paint.Align.LEFT, .06f);
        if (it.optInt("week") > 0) text(c, "WEEK " + it.optInt("week"), h.fSemi, .95f, Ui.WHITE_60, w - px, 2.1f * R, Paint.Align.RIGHT, .06f);
        Typeface ptf = GlassPanel.neon() ? h.fDisp : Typeface.create(h.fSemi, Typeface.BOLD_ITALIC);      // (Neon Grid: the display face)
        float psz = GlassPanel.neon() ? 3.6f : 4.2f;
        text(c, it.optString("pts"), ptf, psz, Color.WHITE, px, 7.2f * R, Paint.Align.LEFT, 0);
        float pw = measure(it.optString("pts"), ptf, psz, 0);
        text(c, "pts", h.fSemi, 1.2f, Ui.WHITE_75, px + pw + .6f * R, 7.2f * R, Paint.Align.LEFT, 0);
        if (!it.optString("proj").isEmpty()) text(c, "Projected " + it.optString("proj"), h.fSemi, 1.15f, 0xFFB9A8FF, px, 9.4f * R, Paint.Align.LEFT, 0);
        int left = it.optInt("left"), pl = it.optInt("playing");
        String st = (pl > 0 ? pl + " playing now" : "") + (pl > 0 && left > 0 ? " · " : "") + (left > 0 ? left + " yet to play" : "") + (pl == 0 && left == 0 ? "All done this week" : "");
        if (pl > 0) { p.setColor(LIVE_C); c.drawCircle(px + .27f * R, hh - 1.45f * R, .27f * R, p); }
        text(c, st + "  ·  " + it.optString("scoring"), h.fMed, .95f, Ui.WHITE_85, px + (pl > 0 ? .8f * R : 0), hh - 1.1f * R, Paint.Align.LEFT, 0);
    }

    private void text(Canvas c, String s, Typeface tf, float sizeRem, int color, float x, float y, Paint.Align a, float spacing) {
        synchronized (tp) {
            tp.setTypeface(tf); tp.setTextSize(sizeRem * R); tp.setColor(color); tp.setTextAlign(a); tp.setLetterSpacing(spacing);
            tp.setShadowLayer(0, 0, 0, 0);
            c.drawText(s, x, y, tp);
            tp.setLetterSpacing(0);
        }
    }
    private float measure(String s, Typeface tf, float sizeRem, float spacing) { synchronized (tp) { tp.setTypeface(tf); tp.setTextSize(sizeRem * R); tp.setLetterSpacing(spacing); float w = tp.measureText(s); tp.setLetterSpacing(0); return w; } }
    private String ellip(String s, Typeface tf, float sizeRem, float max) { synchronized (tp) { tp.setTypeface(tf); tp.setTextSize(sizeRem * R); return TextUtils.ellipsize(s, tp, Math.max(1, max), TextUtils.TruncateAt.END).toString(); } }

    // ================================================================== the scoreboard

    private String heroKey = "";
    private void showHero(final JSONObject it) {
        if (thumb) { if (phone != null) phone.invalidate(); return; }
        Integer mine = it == null ? null : playersIn.get(it.optString("k").split(":")[0]);
        final String key = it == null ? "" : "hero:" + GlassPanel.look + ":" + it.optString("k") + ":" + Math.round(heroWidth) + ":" + (mine == null ? 0 : mine) + ":" + placesOf(it);
        if (key.equals(heroKey)) return;
        heroKey = key;
        if (it == null || it.optBoolean("edit") && rows.size() <= 1) { for (ImageView v : hero) v.animate().alpha(0f).setDuration(Ui.BASE).start(); return; }
        Bitmap have = cards.get(key);
        if (have != null) { swapHero(have); return; }
        painter.execute(new Runnable() { @Override public void run() {
            if (!key.equals(heroKey)) return;
            final Bitmap b = paintHero(it);
            main().post(new Runnable() { @Override public void run() {
                if (b == null) return;
                cards.put(key, b);
                if (key.equals(heroKey)) swapHero(b);
            } });
        } });
    }
    private void swapHero(Bitmap b) {
        int next = heroTop == 0 ? 1 : 0;
        final ImageView nv = hero[next];
        nv.animate().cancel();
        nv.setImageBitmap(b);
        nv.bringToFront();
        nv.setAlpha(0f); nv.setTranslationY(.4f * R);
        final int under = heroTop;
        heroTop = next;
        // (Standings covers the scoreboard: a new scoreboard brought forward went over the tables)
        order();
        nv.animate().alpha(1f).translationY(0).setDuration(Ui.MOVE).setInterpolator(TileView.EASE).withEndAction(new Runnable() { @Override public void run() {
            if (heroTop == 1 - under || under < 0) { } if (under >= 0 && heroTop != under) hero[under].setAlpha(0f);
        } }).start();
    }

    /** the big scoreboard for the game you're on (a broadcast-style graphic, painted into one picture) */
    private Bitmap paintHero(JSONObject it) {
        if (!it.optBoolean("fy") && !it.optBoolean("edit") && it.optJSONArray("teams") != null && it.optJSONArray("teams").length() >= 2) return paintGameHero(it);
        if (it.optBoolean("fy") && !it.optString("gameId").isEmpty()) {
            for (int i = off; i < allRows.size(); i++) { JSONArray a = allRows.get(i); for (int k = 0; k < a.length(); k++) { JSONObject g = a.optJSONObject(k); if (g.optString("k").split(":")[0].equals(it.optString("gameId"))) return paintGameHero(g); } }
        }
        int w = Math.round(heroWidth * R), hh = Math.round(HERO_H * R);
        if (w <= 0) w = Math.round((SW - 2 * PAD) * R);
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float rad = SportsLook.card(2.4f * R);
        Path clip = new Path();
        boolean nn = GlassPanel.neon();
        if (nn) GlassPanel.Chamfer.shape(clip, 0, 0, w, hh, 1.4f * R);      // (Neon Grid: two corners cut, as the game's scoreboard)
        else clip.addRoundRect(new RectF(0, 0, w, hh), rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        Typeface ttf = nn ? h.fDisp : Typeface.create(h.fSemi, Typeface.BOLD_ITALIC);      // (Neon Grid: titles in the display face)
        float tsz = nn ? 2.3f : 2.6f;
        if (it.optBoolean("fyEdit")) {
            p.setShader(new LinearGradient(0, 0, w, 0, 0xE61A1430, 0xB30E0A1C, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p); p.setShader(null);
            text(c, "YOUR FANTASY TEAM", ttf, tsz, Color.WHITE, 3 * R, 6.5f * R, Paint.Align.LEFT, .03f);
            text(c, "Pick your players on your phone: their games, live stat lines and injury news show here, and alerts pop up during games.", h.fReg, 1.3f, Ui.WHITE_75, 3 * R, 9.5f * R, Paint.Align.LEFT, 0);
            if (nn) text(c, NeonHome.keys("OK · Pick my players"), h.fMono, 1.1f, 0xCC19E6FF, 3 * R, 12.6f * R, Paint.Align.LEFT, 0);
            else text(c, "OK · Pick my players", h.fSemi, 1.1f, 0xFFB9A8FF, 3 * R, 12.6f * R, Paint.Align.LEFT, .04f);
            return out;
        }
        if (it.optBoolean("fyTeam")) {
            p.setShader(new LinearGradient(0, 0, w, 0, 0xE62A1F4D, 0xB30E0B1E, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p); p.setShader(null);
            text(c, (it.optString("name") + (it.optInt("week") > 0 ? " · WEEK " + it.optInt("week") : "")).toUpperCase(java.util.Locale.US), h.fSemi, 1.1f, Ui.WHITE_75, 3 * R, 4 * R, Paint.Align.LEFT, .08f);
            text(c, it.optString("pts") + (nn ? " PTS" : " pts"), nn ? h.fDisp : Typeface.create(h.fSemi, Typeface.BOLD_ITALIC), nn ? 4f : 4.6f, Color.WHITE, 3 * R, 9.4f * R, Paint.Align.LEFT, 0);
            if (!it.optString("proj").isEmpty()) text(c, "Projected " + it.optString("proj"), h.fSemi, 1.5f, 0xFFB9A8FF, 3 * R, 12.2f * R, Paint.Align.LEFT, 0);
            text(c, "Points worked out with " + it.optString("scoring") + " scoring (Settings › Sports › Fantasy scoring) · projections from ESPN", h.fReg, 1f, Ui.WHITE_60, 3 * R, 14.6f * R, Paint.Align.LEFT, 0);
            return out;
        }
        if (it.optBoolean("fy") && (it.optJSONArray("teams") == null || it.optJSONArray("teams").length() < 2)) {
            p.setShader(new LinearGradient(0, 0, w, 0, nn ? 0xE6170C30 : 0xE6141C2B, nn ? 0xB3120A26 : 0xB30B111C, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p); p.setShader(null);
            text(c, it.optString("name").toUpperCase(java.util.Locale.US), ttf, tsz, Color.WHITE, 3 * R, 7 * R, Paint.Align.LEFT, .03f);
            text(c, it.optString("pos") + " · " + it.optString("abbr") + " · no game on this week's schedule", h.fReg, 1.3f, Ui.WHITE_75, 3 * R, 10 * R, Paint.Align.LEFT, 0);
            return out;
        }
        if (it.optBoolean("edit")) {
            p.setShader(new LinearGradient(0, 0, w, 0, nn ? 0xE6170C30 : 0xE6102018, nn ? 0xB3120A26 : 0xB30A1410, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hh, p); p.setShader(null);
            text(c, "YOUR TEAMS, EVERYWHERE", ttf, tsz, Color.WHITE, 3 * R, 6.5f * R, Paint.Align.LEFT, .03f);
            text(c, "Pick the sports and teams you follow: their games, live scores and the channel each one is on.", h.fReg, 1.3f, Ui.WHITE_75, 3 * R, 9.5f * R, Paint.Align.LEFT, 0);
            if (nn) text(c, NeonHome.keys("OK · Edit sports & teams"), h.fMono, 1.1f, 0xCC19E6FF, 3 * R, 12.6f * R, Paint.Align.LEFT, 0);
            else text(c, "OK · Edit sports & teams", h.fSemi, 1.1f, GREEN, 3 * R, 12.6f * R, Paint.Align.LEFT, .04f);
            return out;
        }
        JSONArray ts = it.optJSONArray("teams");
        return ts == null || ts.length() < 2 ? null : paintGameHero(it);
    }

    // ================================================================== the backdrop: a stadium at night

    private Bitmap bakeBg() {
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, H, new int[] { 0xFF050A16, 0xFF071426, 0xFF07170F }, new float[] { 0, .55f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        // floodlights
        glowAt(c, W * .12f, -H * .08f, W * .42f, H * .5f, 0x52DCEBFF);
        glowAt(c, W * .88f, -H * .08f, W * .42f, H * .5f, 0x52DCEBFF);
        glowAt(c, W * .12f, -H * .02f, W * .06f, H * .05f, Ui.WHITE_60);
        glowAt(c, W * .88f, -H * .02f, W * .06f, H * .05f, Ui.WHITE_60);
        // the field glowing up from below
        glowAt(c, W * .5f, H * 1.12f, W * .9f, H * .55f, 0x6628A050);
        // a perspective grid running across the turf (the "high tech" part)
        float horizon = H * .5f, vx = W * .5f;
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG); g.setStrokeWidth(Math.max(1, .06f * R));
        for (int i = -14; i <= 14; i++) {
            float bx = vx + i * W * .09f;
            g.setShader(new LinearGradient(vx, horizon, bx, H, 0x0060FF9A, 0x2E60FF9A, Shader.TileMode.CLAMP));
            c.drawLine(vx + (bx - vx) * .02f, horizon + (H - horizon) * .02f, bx, H, g);
        }
        g.setShader(null);
        for (int k = 1; k <= 12; k++) {
            float t = (float) Math.pow(k / 12.0, 1.8);
            float y = horizon + (H - horizon) * t;
            g.setColor(alpha(GREEN, .02f + .14f * t));
            c.drawLine(0, y, W, y, g);
        }
        // the horizon line, lit
        Paint hl = new Paint(Paint.ANTI_ALIAS_FLAG);
        hl.setShader(new LinearGradient(0, 0, W, 0, new int[] { 0x0060FF9A, 0x6660FF9A, 0x0060FF9A }, new float[] { 0, .5f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, horizon - 1, W, horizon + Math.max(1, .08f * R), hl);
        // mown stripes fading up from the bottom
        for (float x = 0; x < W; x += 14 * R) {
            Paint st = new Paint();
            st.setShader(new LinearGradient(0, H, 0, H * .45f, 0x0EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRect(x, H * .45f, x + 7 * R, H, st);
        }
        // shade behind the title and rows, so text reads on top of it
        Paint sh = new Paint();
        sh.setShader(new LinearGradient(0, 0, 0, H, new int[] { Ui.BLACK_45, 0x00000000, 0x00000000, Ui.BLACK_55 }, new float[] { 0, .2f, .5f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, sh);
        out.setHasAlpha(false);
        return out;
    }
    private static void glowAt(Canvas c, float cx, float cy, float rx, float ry, int col) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(0, 0, 1, new int[] { col, col & 0xFFFFFF }, new float[] { 0, 1 }, Shader.TileMode.CLAMP));
        c.save(); c.translate(cx, cy); c.scale(rx, ry); c.drawCircle(0, 0, 1, p); c.restore();
    }
}

