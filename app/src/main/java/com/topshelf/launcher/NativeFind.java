package com.topshelf.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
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
 * Search and the sports & teams picker, drawn by Android: a big glass pane with a text box at the top
 * and rows of results underneath (apps, posters, channels, teams…), each row sliding sideways. What's
 * found and what OK does stay with the page (nhFind hands the rows over); moving happens here.
 */
final class NativeFind extends FrameLayout implements NativeHome.Free {
    private static final float INSET = 0, HEAD_Y = 3.2f, HEAD_H = 5, BODY_Y = 9.6f, PADX = 4.6f, GAP = 1.3f;

    private final NativeHome h;
    private final float R;
    final FrameLayout panel;
    private final FrameLayout head;
    private final GradientDrawable headBg;
    private final EditText input;
    private final TextView btn;            // Done (picker)
    private final ImageView mic;           // voice (search)
    private final FrameLayout body;
    private final LinearLayout list;
    private final TextView big;
    private final int pw, ph;
    /* A phone (Chad picked it from a sketch, 1.0.468): below the camera cutout a back arrow, the box (with a clear ×
       and a line of the look's highlight while typing) and the mic; under it the results slide up and down under the
       finger, rows of posters slide sideways, and channels and shows are lists, one a row. A tap chooses at once. */
    private final boolean phn;
    private ImageView backBtn, clearBtn;
    private View typeLine;
    private float padX;

    private String kind = "";
    private boolean noBox;
    private boolean shown, typing, quiet;
    private int r = -1;                    // -2 the button at the right of the box, -1 the box, 0… a row
    private final Map<Integer, Integer> cols = new HashMap<>();
    private final List<Sec> secs = new ArrayList<>();
    private final List<Sec> rows = new ArrayList<>();     // sections that have items (the remote's rows)
    private View focusedItem;

    private static final class Sec {
        int ri; String kind; JSONArray items; FrameLayout strip; LinearLayout in; View view; List<View> cards = new ArrayList<>(); float scroll;
    }

    NativeFind(NativeHome host) {
        super(host.getContext());
        h = host; R = host.R;
        Context c = getContext();
        /* A whole screen of its own, painted opaque: nothing behind it has to be blended through it,
           so the graphics chip only draws what's on it (a see-through pane this big was slow). */
        panel = new FrameLayout(c);
        ImageView back = new ImageView(c);
        backV = back;
        back.setScaleType(ImageView.ScaleType.FIT_XY);
        back.setImageBitmap(backdrop(h.W, h.H));
        panel.addView(back, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        pw = h.W - h.px(2 * INSET); ph = h.H - h.px(2 * INSET);
        LayoutParams pl = new LayoutParams(pw, ph); pl.leftMargin = h.px(INSET); pl.topMargin = h.px(INSET);
        addView(panel, pl);

        phn = h.phone;
        padX = phn ? 1.9f : PADX;
        // the box
        head = new FrameLayout(c);
        headBg = GlassPanel.gd(); headBg.setCornerRadius(2.5f * R); headBg.setColor(Ui.WHITE_12);
        if (phn) { headBg.setCornerRadius(GlassPanel.corner(.6f * R)); headBg.setColor(0xFF131A23); headBg.setStroke(Math.max(1, h.px(.12f)), 0xFF222C38); }
        head.setBackground(headBg);
        ImageView mag = new ImageView(c);
        HomeIcons mi = new HomeIcons(HomeIcons.SEARCH, 2f); mi.setColor(Ui.WHITE_60);
        mag.setImageDrawable(mi);
        LayoutParams ml = new LayoutParams(h.px(2), h.px(2), Gravity.CENTER_VERTICAL); ml.leftMargin = h.px(1.6f);
        head.addView(mag, ml);
        input = new EditText(c);
        input.setBackground(null);
        input.setTypeface(GlassPanel.neon() ? h.fMono : h.fMed);      // (Neon Grid: you type in the terminal's face)
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (phn ? 1.9f : 1.6f) * R);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0x73FFFFFF);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        input.setPadding(0, 0, 0, 0);
        input.setFocusable(false);
        LayoutParams il = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        il.leftMargin = h.px(4.6f); il.rightMargin = h.px(phn ? 4.6f : 10);
        head.addView(input, il);
        if (phn) {
            clearBtn = new ImageView(c);
            HomeIcons ci = new HomeIcons(HomeIcons.CLEAR, 2.2f); ci.setColor(Ui.WHITE_75);
            clearBtn.setImageDrawable(ci); clearBtn.setPadding(h.px(1.1f), h.px(1.1f), h.px(1.1f), h.px(1.1f));
            head.addView(clearBtn, new LayoutParams(h.px(4.4f), h.px(4.4f), Gravity.CENTER_VERTICAL | Gravity.END));
            clearBtn.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { input.setText(""); } });
            typeLine = new View(c); typeLine.setVisibility(INVISIBLE);
            head.addView(typeLine, new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(2, h.px(.24f)), Gravity.BOTTOM));
        }
        mic = new ImageView(c);
        HomeIcons mc = new HomeIcons(HomeIcons.MIC, 2f); mc.setColor(Ui.WHITE_85);
        mic.setImageDrawable(mc);
        mic.setPadding(h.px(.85f), h.px(.85f), h.px(.85f), h.px(.85f));
        if (!phn) {
            LayoutParams mcl = new LayoutParams(h.px(3.6f), h.px(3.6f), Gravity.CENTER_VERTICAL | Gravity.END); mcl.rightMargin = h.px(.7f);
            head.addView(mic, mcl);
        }
        btn = h.text(h.fSemi, Ui.TEXT_M, 0xFF111111);
        btn.setText("Done");
        btn.setPadding(h.px(1.8f), h.px(.8f), h.px(1.8f), h.px(.8f));
        LayoutParams bl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.END); bl.rightMargin = h.px(.7f);
        head.addView(btn, bl);
        LayoutParams hl = new LayoutParams(pw - h.px(4.8f), h.px(HEAD_H)); hl.leftMargin = h.px(2.4f); hl.topMargin = h.px(HEAD_Y);
        if (phn) {
            float top = h.TOP + .8f, hh = 5.4f;
            hl = new LayoutParams(pw - h.px(11.6f), h.px(hh)); hl.leftMargin = h.px(5.8f); hl.topMargin = h.px(top);
            backBtn = new ImageView(c);
            HomeIcons bi = new HomeIcons(HomeIcons.BACK, 2.2f); bi.setColor(Color.WHITE);
            backBtn.setImageDrawable(bi); backBtn.setPadding(h.px(1.2f), h.px(1.2f), h.px(1.2f), h.px(1.2f));
            LayoutParams bkl = new LayoutParams(h.px(5.2f), h.px(5.2f)); bkl.leftMargin = h.px(.5f); bkl.topMargin = h.px(top + (hh - 5.2f) / 2);
            panel.addView(backBtn, bkl);
            mic.setPadding(h.px(1.1f), h.px(1.1f), h.px(1.1f), h.px(1.1f));
            LayoutParams mcl = new LayoutParams(h.px(5.2f), h.px(5.2f), Gravity.END); mcl.rightMargin = h.px(.4f); mcl.topMargin = h.px(top + (hh - 5.2f) / 2);
            panel.addView(mic, mcl);
        }
        panel.addView(head, hl);

        // the rows
        body = new FrameLayout(c);
        body.setClipChildren(true);
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        body.addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, h.px(400)));
        big = h.text(h.fMed, Ui.TEXT_L, Ui.WHITE_60);
        big.setGravity(Gravity.CENTER);
        LayoutParams gl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); gl.topMargin = h.px(4);
        body.addView(big, gl);
        LayoutParams yl = new LayoutParams(pw, ph - h.px(bodyY())); yl.topMargin = h.px(bodyY());
        panel.addView(body, yl);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable s) {
                if (clearBtn != null) clearBtn.setVisibility(s.length() > 0 && kind.equals("search") ? VISIBLE : GONE);
                if (quiet) return;
                h.main.removeCallbacks(sendQ);
                h.main.postDelayed(sendQ, 300);
            }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int action, KeyEvent ev) {
                if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_ACTION_GO
                        || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_UP)) { submit(); return true; }
                return false;
            }
        });

        panel.setAlpha(0f);
        panel.setTranslationY(0);
        setVisibility(GONE);
    }

    private float bodyY() { return phn ? h.TOP + 7.2f : BODY_Y; }

    /** Search is the app's own (NativeSearch); the sports picker and the icon picker are still the page's */
    private boolean nat() { return kind.equals("search") && h.nativeSearchOn(); }
    private final Runnable sendQ = new Runnable() { @Override public void run() {
        if (nat()) h.search.query(input.getText().toString(), false, false);
        else h.page("window.nhFindQ && nhFindQ(" + JSONObject.quote(input.getText().toString()) + ",false)");
    } };

    boolean shownNow() { return shown; }
    boolean typingNow() { return typing; }
    String kindNow() { return kind; }

    private ImageView backV;
    void show() {
        if (GlassPanel.neon() && !h.phone) h.shotLater("full-search", null);
        if (shown) return;
        shown = true;
        backV.setImageBitmap(backdrop(h.W, h.H));      // (the look may have changed since: painted again only then)
        setVisibility(VISIBLE);
        panel.animate().cancel();
        panel.animate().alpha(1f).translationY(0).setDuration(Ui.MOVE).setInterpolator(TileView.EASE).start();
        h.updateBars();
    }
    void hide() {
        if (!shown) return;
        shown = false;
        stopTyping(false);
        h.updateBars();
        panel.animate().cancel();
        panel.animate().alpha(0f).setDuration(Ui.FAST).setInterpolator(TileView.EASE)
                .withEndAction(new Runnable() { @Override public void run() { if (!shown) setVisibility(GONE); } }).start();
    }

    // ================================================================== data from the page

    void setData(JSONObject o, boolean first) {
        String k = o.optString("kind");
        boolean newKind = !k.equals(kind);
        kind = k;
        boolean search = kind.equals("search");
        boolean box = !o.optBoolean("nobox");
        head.setVisibility(box ? VISIBLE : GONE);
        ((LayoutParams) body.getLayoutParams()).topMargin = h.px(box ? bodyY() : phn ? h.TOP + 1.6f : 2.4f);
        if (backBtn != null) { backBtn.setVisibility(box ? VISIBLE : GONE); mic.setVisibility(box && k.equals("search") ? VISIBLE : GONE); }
        body.requestLayout();
        noBox = !box;
        mic.setVisibility(search ? VISIBLE : GONE);
        btn.setVisibility(search ? GONE : VISIBLE);
        input.setHint(o.optString("ph"));
        String q = o.optString("q");
        if (!typing && !q.equals(input.getText().toString())) { quiet = true; input.setText(q); input.setSelection(input.length()); quiet = false; }
        if (clearBtn != null) {
            clearBtn.setVisibility(input.length() > 0 && search ? VISIBLE : GONE);
            ((LayoutParams) input.getLayoutParams()).rightMargin = h.px(search ? 4.6f : 10); input.requestLayout();
        }
        float keepY = list.getTranslationY();
        big.setText(o.optString("big"));
        big.setVisibility(o.optString("big").isEmpty() ? GONE : VISIBLE);

        // keep your place: the same kind of row, the same column
        String curKind = r >= 0 && r < rows.size() ? rows.get(r).kind : null;
        Map<String, Float> oldScroll = new HashMap<>();
        Map<String, Integer> oldCol = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) { oldScroll.put(rows.get(i).kind, rows.get(i).scroll); oldCol.put(rows.get(i).kind, col(i)); }
        build(o.optJSONArray("sections"));
        cols.clear();
        for (int i = 0; i < rows.size(); i++) {
            Sec s = rows.get(i);
            if (oldCol.containsKey(s.kind) && !newKind) { cols.put(i, Math.min(oldCol.get(s.kind), s.items.length() - 1)); s.scroll = oldScroll.get(s.kind); s.in.setTranslationX(-s.scroll); }
        }
        if (first || newKind) r = o.optInt("start", -1);
        if (o.has("col") && !rows.isEmpty()) { cols.put(0, Math.min(o.optInt("col"), rows.get(0).items.length() - 1)); if (first || newKind) r = 0; }
        else if (r >= 0) {
            int ni = -1;
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).kind.equals(curKind)) ni = i;
            r = ni >= 0 ? ni : Math.min(r, rows.size() - 1);
        }
        if (r >= rows.size()) r = rows.size() - 1;
        if (phn) {
            // a phone: the page stays where the finger left it as results come in (a new search starts at the top)
            if (first || newKind || q.isEmpty()) keepY = 0;
            list.setTranslationY(-Math.max(0, Math.min(maxY(), -keepY)));
        }
        mark(false);
    }

    private void build(JSONArray ss) {
        list.removeAllViews();
        secs.clear(); rows.clear(); ringOf.clear(); ringRad.clear(); bellOf.clear();
        focusedItem = null;
        if (ss == null) return;
        Context c = getContext();
        for (int i = 0; i < ss.length(); i++) {
            JSONObject so = ss.optJSONObject(i);
            Sec s = new Sec();
            s.ri = so.optInt("ri", -1); s.kind = so.optString("kind"); s.items = so.optJSONArray("items") == null ? new JSONArray() : so.optJSONArray("items");
            LinearLayout v = new LinearLayout(c);
            v.setOrientation(LinearLayout.VERTICAL);
            v.setClipChildren(false); v.setClipToPadding(false);
            TextView t = h.text(h.fSemi, phn ? 2f : Ui.TEXT_L, Ui.WHITE_95);
            t.setText(so.optString("title"));
            t.setPadding(h.px(padX), phn ? h.px(1) : 0, 0, phn ? h.px(.6f) : 0);
            if (phn) { t.setAllCaps(true); t.setLetterSpacing(.04f); }
            if (GlassPanel.neon() && !phn) {      // Neon Grid: "— CHANNELS  ~/search/channels", a magenta dash, the folder in mono cyan
                t.setText(NeonHome.heading(so.optString("title"), "~/search", h.fMono)); t.setLetterSpacing(.12f);
                android.graphics.drawable.ColorDrawable dash = new android.graphics.drawable.ColorDrawable(GlassPanel.NEON_MAGENTA);
                dash.setBounds(0, 0, h.px(1.4f), h.px(.3f));
                t.setCompoundDrawables(dash, null, null, null); t.setCompoundDrawablePadding(h.px(.9f));
            }
            v.addView(t);
            boolean vert = phn && (s.kind.equals("chan") || s.kind.equals("prog"));
            if (s.items.length() == 0) {
                TextView n = h.text(h.fReg, Ui.TEXT_M, Ui.WHITE_60);
                n.setText(so.optString("note"));
                n.setPadding(h.px(padX), h.px(.8f), h.px(padX), 0);
                if ("Searching…".equals(so.optString("note"))) {
                    // (results are on their way: the shapes of a row of them)
                    Skel sk = phn ? new Skel(c, 4, h.px(12.2f), h.px(18.3f), h.px(1.2f), GlassPanel.corner(R), h.px(1), false)
                            : new Skel(c, 6, h.px(10.4f), h.px(15.6f), h.px(GAP), h.px(1.1f), h.px(1), false);
                    LinearLayout.LayoutParams skl = new LinearLayout.LayoutParams(sk.wide(), sk.tall()); skl.leftMargin = h.px(padX); skl.topMargin = h.px(1f);
                    v.addView(sk, skl);
                } else if (!so.optString("note").isEmpty()) v.addView(n);
            } else {
                s.strip = new FrameLayout(c);
                s.strip.setClipChildren(false);
                s.in = new LinearLayout(c);
                s.in.setClipChildren(false);
                s.in.setClipToPadding(false);      // (the item you're on grows past the row's padding)
                s.in.setPadding(h.px(padX), h.px(1), h.px(padX), h.px(1.4f));
                if (vert) { s.in.setOrientation(LinearLayout.VERTICAL); s.in.setPadding(0, 0, 0, h.px(.6f)); }
                for (int j = 0; j < s.items.length(); j++) {
                    View card = vert ? phoneRow(s.items.optJSONObject(j)) : item(s.items.optJSONObject(j));
                    if (!vert && GlassPanel.neon() && ringOf.get(card) != null) ringOf.get(card).setForeground(new NeonHome.Hairline(0x4019E6FF));      // (Neon Grid: every result has its edge before you visit it)
                    LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(vert ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    if (j > 0 && !vert) cl.leftMargin = h.px(phn ? 1.2f : GAP);
                    s.in.addView(card, cl);
                    s.cards.add(card);
                }
                s.strip.addView(s.in, new LayoutParams(vert ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
                v.addView(s.strip, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                rows.add(s);
            }
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); vl.topMargin = h.px(phn ? 1.6f : 1.2f);
            list.addView(v, vl);
            s.view = v;
            secs.add(s);
        }
        list.measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED);
        LayoutParams lp = (LayoutParams) list.getLayoutParams();
        lp.height = Math.max(list.getMeasuredHeight() + h.px(3), h.px(10));
        list.setLayoutParams(lp);
    }

    private int col(int row) { Integer c = cols.get(row); return c == null ? 0 : c; }

    // ================================================================== one result

    /** the part of an item that gets the focus ring */
    private final Map<View, View> ringOf = new HashMap<>();
    private final Map<View, Float> ringRad = new HashMap<>();

    private View item(JSONObject it) {
        String t = it.optString("t");
        Context c = getContext();
        boolean on = it.optBoolean("on");
        if (t.equals("chip")) {
            TextView v = h.text(h.fSemi, phn ? 1.6f : Ui.TEXT_M, on ? GlassPanel.selText() : Color.WHITE);
            v.setText(it.optString("label") + (on ? "  ✓" : ""));
            v.setSingleLine(true);
            v.setPadding(h.px(1.6f), h.px(phn ? 1.2f : .9f), h.px(1.6f), h.px(phn ? 1.2f : .9f));
            GradientDrawable b = GlassPanel.gd(); b.setCornerRadius(GlassPanel.corner(2 * R)); b.setColor(on ? GlassPanel.selFill() : Ui.WHITE_12);
            v.setBackground(b);
            ringOf.put(v, v); ringRad.put(v, 2 * R);
            return v;
        }
        if (t.equals("app")) {
            LinearLayout v = new LinearLayout(c); v.setOrientation(LinearLayout.VERTICAL);
            FrameLayout card = new FrameLayout(c);
            int tint = 0xFF2A2A2E; try { tint = Color.parseColor(it.optString("tint")); } catch (Exception ignored) { }
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] { shade(tint, .18f), shade(tint, -.25f) });
            g.setCornerRadius(R);
            card.setBackground(GlassPanel.neon() ? new GlassPanel.Chamfer(shade(tint, -.25f), 0, 0) : g);      // (Neon Grid: cut, not rounded)
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(iv, new LayoutParams(h.px(4.3f), h.px(4.3f), Gravity.CENTER));
            appIcon(iv, it.optString("id"));
            v.addView(card, new LinearLayout.LayoutParams(h.px(13), h.px(7.3f)));
            TextView l = h.text(h.fMed, Ui.TEXT_S, Color.WHITE);
            l.setText(it.optString("label")); l.setSingleLine(true); l.setEllipsize(TextUtils.TruncateAt.END); l.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(h.px(13), LayoutParams.WRAP_CONTENT); ll.topMargin = h.px(.6f);
            v.addView(l, ll);
            ringOf.put(v, card); ringRad.put(v, R);
            return v;
        }
        if (t.equals("poster")) {
            LinearLayout v = new LinearLayout(c); v.setOrientation(LinearLayout.VERTICAL);
            NativeVod.RoundFrame card = new NativeVod.RoundFrame(c, R);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] { 0xFF34343C, 0xFF1C1C22 }); g.setCornerRadius(R);
            card.setBackground(GlassPanel.neon() ? new GlassPanel.Chamfer(0xFF221640, 0, 0) : g);
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            card.seen(it.optBoolean("seen"));
            float pwR = phn ? 12.2f : 10, phR = phn ? 18.3f : 15;
            image(iv, it.optString("img"), it.optString("img2"), h.px(pwR), h.px(phR));
            v.addView(card, new LinearLayout.LayoutParams(h.px(pwR), h.px(phR)));
            TextView l = h.text(h.fSemi, phn ? 1.5f : Ui.TEXT_S, Color.WHITE);
            l.setText(it.optString("label")); l.setMaxLines(2); l.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(h.px(pwR), LayoutParams.WRAP_CONTENT); ll.topMargin = h.px(.6f);
            v.addView(l, ll);
            if (!it.optString("sub").isEmpty()) {
                TextView y = h.text(h.fReg, phn ? 1.35f : Ui.TEXT_XS, Ui.WHITE_60); y.setText(it.optString("sub"));
                v.addView(y);
            }
            ringOf.put(v, card); ringRad.put(v, R);
            return v;
        }
        if (t.equals("look")) return look(it);
        if (t.equals("team")) {
            FrameLayout v = new FrameLayout(c);
            GradientDrawable g = GlassPanel.gd(); g.setCornerRadius(1.4f * R);
            boolean nn = GlassPanel.neon();      // (Neon Grid: a chosen team cyan, not green)
            g.setColor(on ? (nn ? 0x3319E6FF : 0x3830D158) : Ui.WHITE_7);
            if (on) g.setStroke(Math.max(2, h.px(.14f)), nn ? GlassPanel.NEON_CYAN : 0xFF30D158);
            v.setBackground(g);
            LinearLayout col = new LinearLayout(c); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(h.px(.6f), h.px(1), h.px(.6f), h.px(.9f));
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            col.addView(iv, new LinearLayout.LayoutParams(h.px(4.4f), h.px(4.4f)));
            image(iv, it.optString("img"), "", h.px(4.4f), h.px(4.4f));
            TextView l = h.text(h.fSemi, Ui.TEXT_S, Color.WHITE);
            l.setText(it.optString("label")); l.setMaxLines(2); l.setEllipsize(TextUtils.TruncateAt.END); l.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); ll.topMargin = h.px(.5f);
            col.addView(l, ll);
            v.addView(col, new LayoutParams(h.px(11), h.px(8.6f)));
            if (on) {
                TextView ck = h.text(h.fSemi, Ui.TEXT_XS, nn ? GlassPanel.NEON_VOID : Color.WHITE); ck.setText("✓"); ck.setGravity(Gravity.CENTER);
                GradientDrawable cb = GlassPanel.gd(); cb.setShape(GradientDrawable.OVAL); cb.setColor(nn ? GlassPanel.NEON_CYAN : 0xFF30D158); ck.setBackground(cb);
                LayoutParams kl = new LayoutParams(h.px(1.6f), h.px(1.6f), Gravity.END | Gravity.TOP); kl.topMargin = h.px(.5f); kl.rightMargin = h.px(.5f);
                v.addView(ck, kl);
            }
            ringOf.put(v, v); ringRad.put(v, 1.4f * R);
            return v;
        }
        // a channel or a show on a channel
        LinearLayout v = new LinearLayout(c);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(h.px(1.1f), 0, h.px(1.1f), 0);
        GradientDrawable g = GlassPanel.gd(); g.setCornerRadius(1.3f * R); g.setColor(0x17FFFFFF);
        v.setBackground(g);
        FrameLayout lg = new FrameLayout(c);
        ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lg.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (it.optString("img").isEmpty()) {
            GradientDrawable lb = GlassPanel.gd(); lb.setCornerRadius(.7f * R); lb.setColor(Ui.WHITE_12); lg.setBackground(lb);
            TextView ini = h.text(h.fSemi, Ui.TEXT_L, Color.WHITE); ini.setText(it.optString("label").isEmpty() ? "" : it.optString("label").substring(0, 1)); ini.setGravity(Gravity.CENTER);
            lg.addView(ini, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        } else image(iv, it.optString("img"), "", h.px(4.6f), h.px(3.2f));
        v.addView(lg, new LinearLayout.LayoutParams(h.px(4.6f), h.px(3.2f)));
        LinearLayout tx = new LinearLayout(c); tx.setOrientation(LinearLayout.VERTICAL);
        TextView b = h.text(h.fSemi, Ui.TEXT_M, Color.WHITE);
        b.setText(it.optBoolean("bell") ? HomeIcons.before(HomeIcons.BELL, GlassPanel.neon() ? GlassPanel.NEON_CYAN : 0xFFFFD60A, b.getTextSize() * 1.05f, it.optString("label")) : it.optString("label")); b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(b);
        TextView sb = h.text(h.fReg, Ui.TEXT_XS, it.optBoolean("live") ? (GlassPanel.neon() ? GlassPanel.NEON_MAGENTA : 0xFFFF6B60) : Ui.WHITE_60);
        sb.setText(it.optString("sub")); sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); sl.topMargin = h.px(.2f);
        tx.addView(sb, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1); tl.leftMargin = h.px(1);
        v.addView(tx, tl);
        v.setLayoutParams(new LinearLayout.LayoutParams(h.px(25), h.px(6.2f)));
        FrameLayout wrap = new FrameLayout(c);
        wrap.addView(v, new LayoutParams(h.px(25), h.px(6.2f)));
        ringOf.put(wrap, v); ringRad.put(wrap, 1.3f * R);
        return wrap;
    }

    /** a phone: a channel or a show as one row of a list — logo, name, and under it what's on (with how far through
        it is) or when it's on; a later show has a bell at the end to tap for a reminder */
    private final Map<View, View> bellOf = new HashMap<>();
    private View phoneRow(JSONObject it) {
        Context c = getContext();
        LinearLayout v = new LinearLayout(c);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(h.px(padX), 0, h.px(it.optBoolean("bellBtn") ? .4f : padX), 0);
        v.setMinimumHeight(h.px(7.2f));
        FrameLayout lg = new FrameLayout(c);
        GradientDrawable lb = GlassPanel.gd(); lb.setCornerRadius(GlassPanel.corner(.5f * R)); lb.setColor(0xFF1B2430); lg.setBackground(lb);
        if (it.optString("img").isEmpty()) {
            TextView ini = h.text(h.fSemi, 1.8f, Color.WHITE); ini.setText(it.optString("label").isEmpty() ? "" : it.optString("label").substring(0, 1)); ini.setGravity(Gravity.CENTER);
            lg.addView(ini, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        } else {
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(h.px(.4f), h.px(.4f), h.px(.4f), h.px(.4f));
            lg.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            image(iv, it.optString("img"), "", h.px(4.8f), h.px(4.8f));
        }
        v.addView(lg, new LinearLayout.LayoutParams(h.px(4.8f), h.px(4.8f)));
        LinearLayout tx = new LinearLayout(c); tx.setOrientation(LinearLayout.VERTICAL);
        TextView b = h.text(h.fSemi, 1.75f, Color.WHITE);
        b.setText(it.optString("label")); b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(b);
        LinearLayout line2 = new LinearLayout(c); line2.setGravity(Gravity.CENTER_VERTICAL);
        if (it.has("pct")) {
            FrameLayout bar = new FrameLayout(c); bar.setBackgroundColor(0xFF2A3442);
            View fill = new View(c); fill.setBackgroundColor(GlassPanel.look.equals("glass") || GlassPanel.look.equals("spot") ? Color.WHITE : GlassPanel.selFill());
            int bw = h.px(9);
            bar.addView(fill, new LayoutParams(Math.round(bw * (float) Math.max(0, Math.min(1, it.optDouble("pct")))), LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(bw, Math.max(2, h.px(.35f))); bl.rightMargin = h.px(.9f);
            line2.addView(bar, bl);
        }
        TextView sb = h.text(h.fReg, 1.4f, Ui.WHITE_60);
        sb.setText(it.optString("sub")); sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        line2.addView(sb, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); l2.topMargin = h.px(.4f);
        tx.addView(line2, l2);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1); tl.leftMargin = h.px(1.4f);
        v.addView(tx, tl);
        if (it.optBoolean("bellBtn")) {
            ImageView bell = new ImageView(c);
            HomeIcons bi = new HomeIcons(HomeIcons.BELL, 2f); bi.setColor(it.optBoolean("bell") ? 0xFFFFD60A : Ui.WHITE_75);
            bell.setImageDrawable(bi); bell.setPadding(h.px(1.4f), h.px(1.4f), h.px(1.4f), h.px(1.4f));
            v.addView(bell, new LinearLayout.LayoutParams(h.px(5.4f), h.px(5.4f)));
            bellOf.put(v, bell);
        }
        // the line between rows
        LinearLayout wrap = new LinearLayout(c); wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(v, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        View rule = new View(c); rule.setBackgroundColor(0xFF161E28);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, h.px(.1f))); rl.leftMargin = h.px(padX);
        wrap.addView(rule, rl);
        if (bellOf.containsKey(v)) bellOf.put(wrap, bellOf.remove(v));
        ringOf.put(wrap, v); ringRad.put(wrap, 0f);
        return wrap;
    }

    /** how an app's tile would look (the icon picker): painted the way Home paints it */
    private View look(final JSONObject it) {
        Context c = getContext();
        LinearLayout v = new LinearLayout(c); v.setOrientation(LinearLayout.VERTICAL); v.setGravity(Gravity.CENTER_HORIZONTAL);
        NativeVod.RoundFrame card = new NativeVod.RoundFrame(c, R);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] { 0xFF3A3A42, 0xFF202026 }); g.setCornerRadius(R);
        card.setBackground(GlassPanel.neon() ? new GlassPanel.Chamfer(0xFF221640, 0, 0) : g);
        final int w = h.px(16), hh = Math.round(16 * 9 / 16f * R);
        final ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        card.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (it.optBoolean("photo")) {
            ImageView ph = new ImageView(c);
            HomeIcons pi = new HomeIcons(HomeIcons.PHOTOS, 1.6f); pi.setColor(Ui.WHITE_85);
            ph.setImageDrawable(pi);
            card.addView(ph, new LayoutParams(h.px(3.6f), h.px(3.6f), Gravity.CENTER));
        } else {
            final JSONObject app = it.optJSONObject("app");
            final JSONObject lk = it.optJSONObject("look");
            final String key = "look:" + (app == null ? "" : app.optString("id")) + ":" + (lk == null ? "" : lk.toString().hashCode());
            iv.setTag(key);
            Bitmap b = pics.get(key);
            if (b != null) iv.setImageBitmap(b);
            else if (app != null) loader.execute(new Runnable() { @Override public void run() {
                Bitmap out = null;
                try {
                    NativeHome.App a = new NativeHome.App();
                    a.id = app.optString("id"); a.label = app.optString("label"); a.tint = app.optString("tint", "#2a2a2e"); a.banner = app.optBoolean("banner");
                    out = TileArt.render(h.bridge, a, lk, w, hh, R * .82f, h.fSemi);
                    if (out != null) pics.put(key, out);
                } catch (Throwable ignored) { }
                final Bitmap fo = out;
                h.main.post(new Runnable() { @Override public void run() { if (fo != null && key.equals(iv.getTag())) iv.setImageBitmap(fo); } });
            } });
        }
        v.addView(card, new LinearLayout.LayoutParams(w, hh));
        TextView l = h.text(h.fMed, Ui.TEXT_S, Color.WHITE);
        l.setText(it.optString("label")); l.setSingleLine(true); l.setEllipsize(TextUtils.TruncateAt.END); l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(w, LayoutParams.WRAP_CONTENT); ll.topMargin = h.px(.7f);
        v.addView(l, ll);
        ringOf.put(v, card); ringRad.put(v, R);
        return v;
    }

    /** dark, with a soft light from the top: painted once */
    private static Bitmap backdropCache;
    private static String backdropLook;
    private static Bitmap backdrop(int w, int hh) {
        if (backdropCache != null && backdropCache.getWidth() == w && GlassPanel.look.equals(backdropLook)) return backdropCache;
        backdropLook = GlassPanel.look;
        Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        boolean n = GlassPanel.neon();      // (Neon Grid: the violet-black ground with a soft magenta glow)
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, hh, n ? 0xFF07050F : 0xFF17181D, n ? 0xFF07050F : 0xFF0B0B0E, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, hh, p);
        p.setShader(new android.graphics.RadialGradient(w * .5f, -hh * .25f, w * .6f, n ? 0x1FFF2E97 : 0x1F8FA8FF, n ? 0x00FF2E97 : 0x008FA8FF, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, hh, p);
        b.setHasAlpha(false);
        backdropCache = b;
        return b;
    }

    private static int shade(int c, float amt) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        if (amt > 0) { r += (255 - r) * amt; g += (255 - g) * amt; b += (255 - b) * amt; } else { r += r * amt; g += g * amt; b += b * amt; }
        return 0xFF000000 | (Math.max(0, Math.min(255, r)) << 16) | (Math.max(0, Math.min(255, g)) << 8) | Math.max(0, Math.min(255, b));
    }

    // ================================================================== pictures

    static { Diag.TRIMMERS.add(new Runnable() { @Override public void run() { pics.evictAll(); } }); }
    private static final android.util.LruCache<String, Bitmap> pics = new android.util.LruCache<String, Bitmap>(20 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final java.util.concurrent.ExecutorService loader = java.util.concurrent.Executors.newFixedThreadPool(3);

    /* pictures go through Home's picture loader: one download per picture however many times the rows
       are rebuilt while results arrive, kept for the next time */
    private void image(final ImageView iv, final String url, final String fallback, final int w, final int hh) {
        if (url == null || url.isEmpty()) return;
        final String key = "fd:" + url + ":" + w;
        iv.setTag(key);
        Bitmap b = h.imgs.cached(key);
        if (b != null) { iv.setImageBitmap(b); return; }
        h.imgs.make(key, new HomeImages.Maker() { @Override public Bitmap make() {
            Bitmap got = fetch(url, w, hh);
            if (got == null && fallback != null && !fallback.isEmpty() && !fallback.equals(url)) got = fetch(fallback, w, hh);
            return got;
        } }, new HomeImages.Done() { @Override public void done(Bitmap out) {
            if (out == null || !key.equals(iv.getTag())) return;
            iv.setAlpha(0f); iv.setImageBitmap(out); iv.animate().alpha(1f).setDuration(Ui.FAST).start();
        } });
    }
    private static Bitmap fetch(String url, int w, int hh) {
        try { byte[] d = HomeImages.http(url, null); return d == null ? null : HomeImages.decode(d, w, hh); } catch (Throwable t) { return null; }
    }
    private void appIcon(final ImageView iv, final String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        final String key = "app:" + pkg;
        iv.setTag(key);
        Bitmap b = pics.get(key);
        if (b != null) { iv.setImageBitmap(b); return; }
        loader.execute(new Runnable() { @Override public void run() {
            Bitmap out = null;
            try {
                Drawable d = getContext().getPackageManager().getApplicationIcon(pkg);
                int s = h.px(4.3f) * 2;
                out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv = new android.graphics.Canvas(out);
                d.setBounds(0, 0, s, s); d.draw(cv);
                pics.put(key, out);
            } catch (Throwable ignored) { }
            final Bitmap fo = out;
            h.main.post(new Runnable() { @Override public void run() { if (fo != null && key.equals(iv.getTag())) iv.setImageBitmap(fo); } });
        } });
    }

    // ================================================================== focus

    private void mark(boolean animate) {
        if (phn && kind.equals("search")) { if (typeLine != null) { typeLine.setBackgroundColor(GlassPanel.look.equals("glass") || GlassPanel.look.equals("spot") ? Color.WHITE : GlassPanel.selFill()); typeLine.setVisibility(typing ? VISIBLE : INVISIBLE); } return; }   // (a finger: nothing to show you're on, and the page stays where it was slid)
        // the box and the button
        headBg.setColor(r == -1 ? 0x29FFFFFF : Ui.WHITE_12);
        headBg.setStroke(r == -1 ? Math.max(2, h.px(.18f)) : 0, Ui.WHITE_95);
        if (GlassPanel.neon()) { headBg.setColor(r == -1 ? 0x33FF2E97 : 0xCC120A26); headBg.setStroke(Math.max(2, h.px(r == -1 ? .18f : .08f)), r == -1 ? GlassPanel.NEON_MAGENTA : 0x8019E6FF); }      // (Neon Grid: the box a cyan wire, magenta while you type)
        GradientDrawable bb = GlassPanel.gd(); bb.setCornerRadius(2 * R);
        if (kind.equals("search")) {
            bb.setShape(GlassPanel.neon() ? GradientDrawable.RECTANGLE : GradientDrawable.OVAL); bb.setColor(r == -2 ? (GlassPanel.neon() ? GlassPanel.NEON_MAGENTA : Color.WHITE) : Color.TRANSPARENT);
            mic.setBackground(bb);
            ((HomeIcons) mic.getDrawable()).setColor(r == -2 && !GlassPanel.neon() ? 0xFF111111 : Ui.WHITE_85);
        } else {
            bb.setColor(GlassPanel.neon() ? (r == -2 ? GlassPanel.NEON_MAGENTA : 0xCC120A26) : Color.WHITE);
            if (r == -2 && !GlassPanel.neon()) bb.setStroke(Math.max(2, h.px(.18f)), 0xFF0A84FF);
            if (GlassPanel.neon()) btn.setTextColor(Color.WHITE);
            btn.setBackground(bb);
            btn.setScaleX(r == -2 ? 1.06f : 1f); btn.setScaleY(r == -2 ? 1.06f : 1f);
        }
        // the item
        View next = null;
        if (r >= 0 && r < rows.size()) {
            Sec s = rows.get(r);
            int c = Math.min(col(r), s.cards.size() - 1);
            cols.put(r, c);
            next = s.cards.get(c);
        }
        if (focusedItem != next) {
            if (focusedItem != null) ring(focusedItem, false, animate);
            focusedItem = next;
            if (next != null) ring(next, true, animate);
        }
        if (r >= 0) reveal(animate);
        else if (animate) list.animate().translationY(0).setDuration(Ui.MOVE).setInterpolator(TileView.EASE).start(); else list.setTranslationY(0);
    }

    private void ring(View v, boolean on, boolean animate) {
        View card = ringOf.get(v);
        if (card == null) card = v;
        if (on) {
            GradientDrawable rg = GlassPanel.gd();
            Float rad = ringRad.get(v);
            boolean plain = GlassPanel.look.equals("glass") || GlassPanel.look.equals("spot");
            rg.setCornerRadius(GlassPanel.corner(rad == null ? R : rad)); rg.setStroke(Math.max(2, h.px(GlassPanel.airLike() ? .24f : .18f)), plain ? Color.WHITE : GlassPanel.selFill());
            card.setForeground(rg);
            if (GlassPanel.neon()) { GlassPanel.LockOn lo = new GlassPanel.LockOn(); card.setForeground(lo); if (animate) lo.start(); }      // (Neon Grid: the lock-on)
        } else card.setForeground(GlassPanel.neon() ? new NeonHome.Hairline(0x4019E6FF) : null);
        float s = on ? 1.07f : 1f;
        v.setPivotX(v.getWidth() / 2f); v.setPivotY(card.getHeight() / 2f);
        if (animate) v.animate().scaleX(s).scaleY(s).setDuration(Ui.FAST).setInterpolator(TileView.EASE).start(); else { v.setScaleX(s); v.setScaleY(s); }
    }

    private void reveal(boolean animate) {
        Sec s = rows.get(r);
        View card = focusedItem;
        // sideways: keep the item inside the pane
        if (card != null && card.getWidth() > 0) {
            float left = card.getLeft(), right = card.getRight(), to = s.scroll, pad = h.px(PADX);
            if (left < s.scroll + pad) to = left - pad;
            else if (right > s.scroll + pw - pad) to = right - pw + pad;
            to = Math.max(0, Math.min(to, Math.max(0, s.in.getWidth() - pw)));
            if (to != s.scroll) {
                s.scroll = to;
                if (animate) s.in.animate().translationX(-to).setDuration(Ui.BASE).setInterpolator(TileView.EASE).start(); else s.in.setTranslationX(-to);
            }
        } else if (card != null) {
            card.post(new Runnable() { @Override public void run() { if (focusedItem != null && focusedItem.getWidth() > 0) reveal(false); } });
        }
        // up and down: the row's section in view
        View sv = s.view;
        if (sv.getHeight() == 0) return;
        float viewH = body.getHeight() > 0 ? body.getHeight() : ph - h.px(BODY_Y);
        float cur = -list.getTranslationY(), top = sv.getTop() - h.px(.6f), bot = sv.getBottom() + h.px(.6f), to = cur;
        if (top < cur) to = Math.max(0, top);
        else if (bot > cur + viewH) to = bot - viewH;
        if (to == cur) return;
        if (animate) list.animate().translationY(-to).setDuration(Ui.MOVE).setInterpolator(TileView.EASE).start(); else list.setTranslationY(-to);
    }

    // ================================================================== keys

    void key(char d) {
        if (r == -2) {
            if (d == 'l' || d == 'd') { r = -1; mark(true); }
            return;
        }
        if (noBox && r < 0) { if (!rows.isEmpty()) { r = 0; mark(true); } return; }
        if (r == -1) {
            if (d == 'd' && !rows.isEmpty()) { r = 0; mark(true); }
            else if (d == 'r' || d == 'u') { r = -2; mark(true); }
            return;
        }
        Sec s = rows.get(r);
        int c = col(r);
        if (d == 'u') { if (r == 0 && noBox) return; r = r == 0 ? -1 : r - 1; }
        else if (d == 'd') { if (r < rows.size() - 1) r++; else r = 0; }      // (round to the top from the bottom — Chad, 1.0.562)
        else if (d == 'l') { if (c > 0) cols.put(r, c - 1); else return; }
        else if (d == 'r') { if (c < s.cards.size() - 1) cols.put(r, c + 1); else return; }
        mark(true);
    }
    /* a finger (phones): "ok" when something's chosen (the box, the button beside it, a result), "back" outside
       the pane, null for nothing */
    String focusAt(float x, float y) {
        if (!h.hit(panel, x, y, 0)) return "back";
        if (phn) {
            if (fling != null) fling.forceFinished(true);
            if (backBtn != null && h.hit(backBtn, x, y, .3f)) return "back";
            if (clearBtn != null && clearBtn.getVisibility() == VISIBLE && h.hit(clearBtn, x, y, .3f)) { input.setText(""); if (!typing) startTyping(); return null; }
            if (h.hit(body, x, y, 0)) for (int ri = 0; ri < rows.size(); ri++) {
                Sec s = rows.get(ri);
                for (int c = 0; c < s.cards.size(); c++) {
                    View card = s.cards.get(c);
                    if (!h.hit(card, x, y, 0)) continue;
                    View bell = bellOf.get(card);
                    if (bell != null && h.hit(bell, x, y, .2f) && nat()) { h.search.bell(s.ri, c); return null; }
                    r = ri; cols.put(ri, c); return "ok";
                }
            }
        }
        if (h.hit(btn, x, y, .4f) || h.hit(mic, x, y, .4f)) { r = -2; mark(true); return "ok"; }
        if (!noBox && h.hit(head, x, y, 0)) { r = -1; mark(true); return "ok"; }
        for (int ri = 0; ri < rows.size(); ri++) {
            Sec s = rows.get(ri);
            for (int c = 0; c < s.cards.size(); c++) if (h.hit(s.cards.get(c), x, y, 0)) { r = ri; cols.put(ri, c); mark(true); return "ok"; }
        }
        return null;
    }
    boolean overBox(float x, float y) { return phn ? h.hit(head, x, y, .2f) : h.hit(input, x, y, .6f); }
    void ok() {
        if (phn && r >= 0 && r < rows.size()) { Sec s = rows.get(r); if (nat()) h.search.ok(s.ri, col(r)); else h.page("window.nhFindOk && nhFindOk(" + s.ri + "," + col(r) + ")"); return; }
        if (r == -2) { if (nat()) h.bridge.voiceInput("Search TopShelf"); else h.page(kind.equals("search") ? "window.nhFindVoice && nhFindVoice()" : "window.nhFindClose && nhFindClose()"); return; }
        if (r == -1) { startTyping(); return; }
        Sec s = rows.get(r);
        if (focusedItem != null) {
            final View v = focusedItem;
            v.animate().scaleX(1.02f).scaleY(1.02f).setDuration(90).withEndAction(new Runnable() { @Override public void run() {
                if (v == focusedItem) v.animate().scaleX(1.07f).scaleY(1.07f).setDuration(Ui.QUICK).start();
            } }).start();
        }
        if (nat()) h.search.ok(s.ri, col(r));
        else h.page("window.nhFindOk && nhFindOk(" + s.ri + "," + col(r) + ")");
    }
    void hold() {
        if (r < 0) return;
        if (nat()) h.search.hold(rows.get(r).ri, col(r));
        else h.page("window.nhFindHold && nhFindHold(" + rows.get(r).ri + "," + col(r) + ")");
    }
    void back() {
        if (typing) { stopTyping(false); return; }
        if (nat()) h.search.close();
        else h.page("window.nhFindClose && nhFindClose()");
    }

    // ================================================================== typing

    void startTyping() {
        typing = true;
        if (typeLine != null) typeLine.setVisibility(VISIBLE);
        r = -1; mark(true);
        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        input.requestFocus();
        input.setSelection(input.length());
        input.postDelayed(new Runnable() { @Override public void run() {
            if (!typing) return;
            InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        } }, 120);
    }
    /** Enter on the keyboard: search now and go down to the results */
    void submit() {
        h.main.removeCallbacks(sendQ);
        if (nat()) h.search.query(input.getText().toString(), true, false);
        else h.page("window.nhFindQ && nhFindQ(" + JSONObject.quote(input.getText().toString()) + ",true)");
        stopTyping(true);
    }
    void stopTyping(boolean toResults) {
        if (!typing) return;
        typing = false;
        if (typeLine != null) typeLine.setVisibility(INVISIBLE);
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
        input.setFocusable(false);
        h.act.focusWeb();
        if (toResults && !rows.isEmpty()) { r = 0; }
        mark(true);
    }
    /** keys while typing: Down and Back leave the box, the rest go to the keyboard/box */
    boolean typingKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_BACK) { if (down) stopTyping(false); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) { if (down) { h.main.removeCallbacks(sendQ); sendQ.run(); stopTyping(true); } return true; }
        if (code == KeyEvent.KEYCODE_DPAD_UP) { if (down) { stopTyping(false); r = -2; mark(true); } return true; }
        return false;
    }

    // ================================================================== a finger (phones): the page and its rows slide

    private android.widget.OverScroller fling;
    private Sec flingRow;
    private Sec dragRow;
    private float maxY() {
        float viewH = body.getHeight() > 0 ? body.getHeight() : ph - h.px(bodyY());
        return Math.max(0, list.getLayoutParams().height - h.px(3) + h.px(2) - viewH);
    }
    private float maxX(Sec s) { return Math.max(0, s.in.getWidth() - pw); }
    /** whether a finger slides this (a phone, the box shown and not being typed in) */
    boolean freeOn() { return phn && shown && !typing; }
    @Override public void touchDown() { if (fling != null) fling.forceFinished(true); dragRow = null; }
    @Override public boolean drag(char axis, float x0, float y0, float d) {
        if (!phn) return false;
        if (axis == 'v') {
            list.setTranslationY(-Math.max(0, Math.min(maxY(), -list.getTranslationY() - d)));
            return true;
        }
        if (dragRow == null) for (Sec s : rows) if (s.strip != null && s.in.getOrientation() == LinearLayout.HORIZONTAL && h.hit(s.strip, x0, y0, 0)) { dragRow = s; break; }
        if (dragRow == null) return true;
        dragRow.scroll = Math.max(0, Math.min(maxX(dragRow), dragRow.scroll - d));
        dragRow.in.setTranslationX(-dragRow.scroll);
        return true;
    }
    @Override public void dragEnd(char axis, float v) {
        if (!phn) return;
        if (fling == null) fling = new android.widget.OverScroller(getContext());
        if (axis == 'v') { flingRow = null; fling.fling(0, Math.round(-list.getTranslationY()), 0, -Math.round(v), 0, 0, 0, Math.round(maxY())); }
        else if (dragRow != null) { flingRow = dragRow; fling.fling(Math.round(dragRow.scroll), 0, -Math.round(v), 0, 0, Math.round(maxX(dragRow)), 0, 0); }
        else return;
        removeCallbacks(glide); postOnAnimation(glide);
    }
    private final Runnable glide = new Runnable() { @Override public void run() {
        if (fling == null || !shown || !fling.computeScrollOffset()) return;
        if (flingRow != null) { flingRow.scroll = fling.getCurrX(); flingRow.in.setTranslationX(-flingRow.scroll); }
        else list.setTranslationY(-fling.getCurrY());
        if (!fling.isFinished()) postOnAnimation(this);
    } };
}
