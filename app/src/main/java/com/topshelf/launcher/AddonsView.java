package com.topshelf.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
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
 * Settings › Addons: a full-screen window listing the installed addons (what each offers, on or off), with a
 * QR code to add more from your phone (paste a link, or copy your Stremio account's addons). OK on an addon:
 * turn it on/off, show its rows in Movies & TV or not, move it up/down (streams are listed in this order),
 * remove it.
 */
final class AddonsView extends FrameLayout {
    private final NativeHome h;
    private final float R;
    private final ListView listV;
    private final ImageView qr;
    private final TextView qrUrl, count;
    private int sel;
    private JSONArray list = new JSONArray();
    private final Map<String, Bitmap> logos = new HashMap<>();

    AddonsView(NativeHome host) {
        super(host.getContext());
        h = host; R = host.R;
        final boolean nn = GlassPanel.neon();
        if (nn) setBackgroundColor(GlassPanel.NEON_VOID);      // (Neon Grid: the violet-black ground)
        else setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] { 0xFF15122A, 0xFF0B0C14, 0xFF07080D }));
        setClickable(true);
        TextView t = h.text(h.fSemi, 3f, Color.WHITE); t.setText("Addons");
        if (nn) { t.setTypeface(h.fDisp); t.setAllCaps(true); t.setLetterSpacing(.1f); t.setShadowLayer(1.2f * R, 0, 0, 0x73FF2E97); }
        addView(t, h.at(5, 4, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        TextView sub = h.text(h.fReg, Ui.TEXT_M, Ui.WHITE_75);
        sub.setText("The same addons Nuvio and Stremio use. Choose a movie or show in Movies & TV Shows to see the streams your addons find for it — like your debrid service's — and play them in TopShelf's player.");
        sub.setLineSpacing(0, 1.25f);
        addView(sub, h.at(5, 8.4f, h.px(Math.min(60, h.SW - 10)), LayoutParams.WRAP_CONTENT));
        count = h.text(nn ? h.fMono : h.fSemi, Ui.TEXT_S, nn ? 0xCC19E6FF : Ui.WHITE_60); count.setLetterSpacing(nn ? .04f : .08f);
        addView(count, h.at(5, 13.6f + (h.portrait ? 4 : 0), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        listV = new ListView(getContext());
        addView(listV, h.at(4, 15.6f + (h.portrait ? 4 : 0), h.px(Math.min(62, h.SW - 8)), h.px(h.SH - 15.6f - 3 - (h.portrait ? 4 : 0))));

        // the phone panel
        LinearLayout side = new LinearLayout(getContext()); side.setOrientation(LinearLayout.VERTICAL); side.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable sb = GlassPanel.gd(); sb.setCornerRadius(2 * R); sb.setColor(0xFF17181F); sb.setStroke(Math.max(1, h.px(.1f)), Ui.WHITE_12);
        if (nn) { sb.setColor(0xF2120A26); sb.setStroke(Math.max(1, h.px(.08f)), 0xB319E6FF); }      // (Neon Grid: a violet panel with a cyan hairline)
        side.setBackground(sb); side.setPadding(h.px(2.4f), h.px(2.4f), h.px(2.4f), h.px(2.4f));
        TextView st = h.text(h.fSemi, 1.6f, Color.WHITE); st.setText("Add from your phone"); side.addView(st);
        if (nn) { st.setTypeface(h.fDisp); st.setAllCaps(true); st.setLetterSpacing(.06f); st.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 1.3f * R); }
        TextView ss = h.text(h.fReg, Ui.TEXT_S, Ui.WHITE_75); ss.setGravity(Gravity.CENTER); ss.setLineSpacing(0, 1.25f);
        ss.setText("Scan to paste an addon's link, or copy all your addons from your Stremio account.");
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); sl.topMargin = h.px(.8f);
        side.addView(ss, sl);
        FrameLayout qb = new FrameLayout(getContext());
        GradientDrawable wb = GlassPanel.gd(); wb.setCornerRadius(1.2f * R); wb.setColor(Color.WHITE); qb.setBackground(wb);
        qb.setPadding(h.px(1), h.px(1), h.px(1), h.px(1));
        qr = new ImageView(getContext()); qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qb.addView(qr, new LayoutParams(h.px(17), h.px(17)));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); ql.topMargin = h.px(1.6f);
        side.addView(qb, ql);
        qrUrl = h.text(nn ? h.fMono : h.fReg, Ui.TEXT_XS, nn ? 0x9919E6FF : Ui.WHITE_60); qrUrl.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); ul.topMargin = h.px(1.2f);
        side.addView(qrUrl, ul);
        TextView back = h.text(h.fReg, Ui.TEXT_XS, Ui.WHITE_50); back.setText("OK on an addon · options      Back · close");
        if (nn) { back.setTypeface(h.fMono); back.setTextColor(0xCC19E6FF); back.setText("[OK] addon options    [BACK] close"); }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); bl.topMargin = h.px(1.6f);
        side.addView(back, bl);
        addView(side, h.at(h.SW - 5 - 30, 15.6f, h.px(30), LayoutParams.WRAP_CONTENT));
        if (!h.act.isTv()) {
            /* On the phone itself a code to scan is no use: a button opens the same page in the phone's own browser,
               served by this TopShelf to itself. Its addons are the phone's own (the TV keeps its own list). */
            side.setVisibility(GONE);
            sub.setText("The same addons Nuvio and Stremio use, kept on this phone. Add your debrid addon here and movies and shows play in TopShelf's own player.");
            addBtn = h.text(h.fSemi, 1.5f, Color.WHITE); addBtn.setText("Add addons"); addBtn.setGravity(Gravity.CENTER);
            GlassPanel.onButton(addBtn, 2.6f * R, 0, 0);
            doneBtn = h.text(h.fSemi, 1.5f, Color.WHITE); doneBtn.setText("Done"); doneBtn.setGravity(Gravity.CENTER);
            boolean air = GlassPanel.airLike();
            doneBtn.setBackground(GlassPanel.buttonBg(false, 2.6f * R, Ui.WHITE_20)); doneBtn.setTextColor(GlassPanel.buttonText(false));
            doneBtn.setAllCaps(air); doneBtn.setLetterSpacing(air ? .06f : 0f);
            float bw = (h.SW - 8 - 1.2f) / 2f, by = h.SH - 9.4f;
            addView(addBtn, h.at(4, by, h.px(bw), h.px(5.4f)));
            addView(doneBtn, h.at(4 + bw + 1.2f, by, h.px(bw), h.px(5.4f)));
            LayoutParams ll = (LayoutParams) listV.getLayoutParams(); ll.topMargin += h.px(h.TOP); ll.height = h.px(by - 1.2f) - ll.topMargin; listV.setLayoutParams(ll);
            for (View v : new View[] { t, sub, count }) { LayoutParams l0 = (LayoutParams) v.getLayoutParams(); l0.topMargin += h.px(h.TOP); v.setLayoutParams(l0); }
        }
    }
    private TextView addBtn, doneBtn;
    /** the page for adding addons, in this phone's browser */
    private void addHere() {
        MainActivity a = h.act;
        if (a.link == null || a.link.port() == 0) { h.toast("TopShelf couldn't open its addons page just now. Close TopShelf and open it again."); return; }
        h.bridge.openWeb("http://127.0.0.1:" + a.link.port() + "/addons?here=1&k=" + Addons.get(getContext()).newSetupKey());
    }
    /** a finger (phones): the buttons, or an addon (its options) */
    void tapAt(float x, float y) {
        if (addBtn != null && h.hit(addBtn, x, y, .3f)) { addHere(); return; }
        if (doneBtn != null && h.hit(doneBtn, x, y, .3f)) { close(); return; }
        if (!h.hit(listV, x, y, 0)) return;
        int i = listV.rowAt(h.local(listV, x, y)[1]);
        if (i < 0 || i >= list.length()) return;
        sel = i; listV.invalidate();
        menu();
    }

    void open() {
        refresh();
        String url = phoneUrl();
        if (!url.isEmpty()) { qr.setImageBitmap(NativeHome.qrBitmapOf(url)); qrUrl.setText(url); }
        else { qr.setImageDrawable(null); qrUrl.setText("The TV isn't on your home network right now"); }
        setVisibility(VISIBLE); bringToFront();
        setAlpha(0f); animate().alpha(1f).setDuration(Ui.FAST).start();
    }
    void close() { animate().alpha(0f).setDuration(Ui.FAST).withEndAction(new Runnable() { @Override public void run() { setVisibility(GONE); } }).start(); }
    boolean shownNow() { return getVisibility() == VISIBLE; }

    private String phoneUrl() {
        MainActivity a = h.act;
        if (a.link == null || a.link.port() == 0 || LinkServer.localIp().isEmpty()) return "";
        return "http://" + LinkServer.localIp() + ":" + a.link.port() + "/addons?k=" + Addons.get(getContext()).newSetupKey();
    }

    void refresh() {
        list = Addons.get(getContext()).list();
        if (sel >= list.length()) sel = Math.max(0, list.length() - 1);
        count.setText(list.length() == 0 ? "NO ADDONS YET" : list.length() + (list.length() == 1 ? " ADDON" : " ADDONS") + (GlassPanel.neon() ? " // " : " · ") + "STREAMS ARE LISTED IN THIS ORDER");
        listV.invalidate();
    }

    boolean key(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int c = e.getKeyCode();
        if (c == KeyEvent.KEYCODE_BACK || c == KeyEvent.KEYCODE_ESCAPE) { close(); return true; }
        // (round both ways — Chad, 1.0.562)
        if (c == KeyEvent.KEYCODE_DPAD_UP) { if (list.length() > 0) sel = (sel - 1 + list.length()) % list.length(); listV.reveal(); listV.invalidate(); }
        else if (c == KeyEvent.KEYCODE_DPAD_DOWN) { if (list.length() > 0) sel = (sel + 1) % list.length(); listV.reveal(); listV.invalidate(); }
        else if (c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER || c == KeyEvent.KEYCODE_NUMPAD_ENTER || c == KeyEvent.KEYCODE_BUTTON_A) menu();
        return true;
    }

    private void menu() {
        final JSONObject a = list.optJSONObject(sel);
        if (a == null) return;
        final Addons ad = Addons.get(getContext());
        final String url = a.optString("url");
        JSONObject m = a.optJSONObject("manifest");
        List<String> l = new ArrayList<>(); List<Runnable> r = new ArrayList<>();
        final boolean on = a.optBoolean("on", true);
        l.add(on ? "Turn off" : "Turn on"); r.add(new Runnable() { @Override public void run() { ad.set(url, "on", !on); refresh(); } });
        if (sel > 0) { l.add("Move up"); r.add(new Runnable() { @Override public void run() { ad.move(url, -1); sel--; refresh(); } }); }
        if (sel < list.length() - 1) { l.add("Move down"); r.add(new Runnable() { @Override public void run() { ad.move(url, 1); sel++; refresh(); } }); }
        l.add("Check for an update"); r.add(new Runnable() { @Override public void run() {
            new Thread(new Runnable() { @Override public void run() {
                final String err = ad.install(url);
                post(new Runnable() { @Override public void run() { h.toast(err.isEmpty() ? "Up to date" : err); refresh(); } });
            } }).start();
        } });
        l.add("Remove"); r.add(new Runnable() { @Override public void run() { ad.remove(url); h.toast("Removed"); refresh(); } });
        h.showMenu(l, r, null, 1f, m == null ? "Addon" : m.optString("name"));
    }
    private static boolean hasRows(JSONObject m) {
        JSONArray cs = m == null ? null : m.optJSONArray("catalogs");
        if (cs != null) for (int i = 0; i < cs.length(); i++) { String t = cs.optJSONObject(i).optString("type"); if (t.equals("movie") || t.equals("series")) return true; }
        return false;
    }
    static String what(JSONObject m) {
        if (m == null) return "";
        List<String> out = new ArrayList<>();
        if (Addons.offers(m, "stream", null, null)) out.add("streams");
        if (Addons.offers(m, "subtitles", null, null)) out.add("subtitles");
        if (Addons.offers(m, "meta", null, null)) out.add("details");
        return out.isEmpty() ? "catalogs only (not used here)" : TextUtils.join(GlassPanel.neon() ? " // " : " · ", out);
    }

    /** the addons, drawn as one view (rows like the guide's) */
    private final class ListView extends View {
        private float scroll;
        private final float rowH = 5.4f * R;
        private final TextPaint tn = new TextPaint(Paint.ANTI_ALIAS_FLAG), ts = new TextPaint(Paint.ANTI_ALIAS_FLAG), tc = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF rf = new RectF();
        ListView(android.content.Context c) {
            super(c);
            tn.setTypeface(h.fSemi); tn.setTextSize(1.35f * R);
            ts.setTypeface(h.fReg); ts.setTextSize(1f * R);
            tc.setTypeface(h.fSemi); tc.setTextSize(.85f * R); tc.setTextAlign(Paint.Align.CENTER);
            if (GlassPanel.neon()) { tc.setTypeface(h.fMono); ts.setTypeface(h.fMono); ts.setTextSize(.92f * R); }      // (Neon Grid: the chip and the details in the terminal's face)
        }
        int rowAt(float y) { return (int) Math.floor((y + scroll) / rowH); }
        void reveal() {
            float y = sel * rowH, vh = getHeight();
            if (y < scroll) scroll = y; else if (y + rowH > scroll + vh) scroll = y + rowH - vh;
        }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth();
            if (list.length() == 0) {
                ts.setColor(Ui.WHITE_60);
                c.drawText(h.phone ? "No addons yet. Tap Add addons below." : "Scan the code on the right with your phone to add your first addon.", R, 2 * R, ts);
                return;
            }
            for (int i = 0; i < list.length(); i++) {
                float y = i * rowH - scroll;
                if (y + rowH < 0 || y > getHeight()) continue;
                JSONObject a = list.optJSONObject(i), m = a.optJSONObject("manifest");
                boolean f = i == sel, on = a.optBoolean("on", true);
                rf.set(R, y + .3f * R, w - R, y + rowH - .3f * R);
                boolean nn = GlassPanel.neon();
                if (nn) {      // (Neon Grid: cut rows with a cyan hairline; the one you're on magenta, outlined)
                    p.setColor(f ? 0x40FF2E97 : 0x80120A26); GlassPanel.rr(c, rf, R, R, p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(f ? Math.max(2, .14f * R) : Math.max(1, .08f * R)); p.setColor(f ? GlassPanel.NEON_MAGENTA : 0x4019E6FF); GlassPanel.rr(c, rf, R, R, p); p.setStyle(Paint.Style.FILL);
                } else {
                p.setColor(f ? 0xFF34333D : Ui.WHITE_7); GlassPanel.rr(c, rf, R, R, p);
                if (f) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2, .14f * R)); p.setColor(Ui.WHITE_85); GlassPanel.rr(c, rf, R, R, p); p.setStyle(Paint.Style.FILL); }
                }
                // logo
                Bitmap lg = logo(m == null ? "" : m.optString("logo"));
                RectF lr = new RectF(rf.left + 1.1f * R, rf.centerY() - 1.6f * R, rf.left + 4.3f * R, rf.centerY() + 1.6f * R);
                p.setColor(Ui.WHITE_12); GlassPanel.rr(c, lr, .7f * R, .7f * R, p);
                if (lg != null) { float s = Math.min(lr.width() / lg.getWidth(), lr.height() / lg.getHeight()); float dw = lg.getWidth() * s, dh = lg.getHeight() * s;
                    p.setAlpha(on ? 255 : 110); c.drawBitmap(lg, null, new RectF(lr.centerX() - dw / 2, lr.centerY() - dh / 2, lr.centerX() + dw / 2, lr.centerY() + dh / 2), p); p.setAlpha(255); }
                float tx = lr.right + 1.2f * R;
                String chip = on ? "ON" : "OFF";
                float cw = tc.measureText(chip) + 1.4f * R;
                RectF cr = new RectF(rf.right - 1.2f * R - cw, rf.centerY() - .95f * R, rf.right - 1.2f * R, rf.centerY() + .95f * R);
                p.setColor(nn ? (on ? 0x3319E6FF : Ui.WHITE_7) : on ? 0x3330D158 : Ui.WHITE_12); GlassPanel.rr(c, cr, .95f * R, .95f * R, p);
                tc.setColor(nn ? (on ? GlassPanel.NEON_CYAN : Ui.WHITE_50) : on ? 0xFF30D158 : Ui.WHITE_60); c.drawText(chip, cr.centerX(), cr.centerY() + tc.getTextSize() * .36f, tc);
                float avail = cr.left - tx - R;
                tn.setColor(on ? Color.WHITE : Ui.WHITE_60);
                if (nn && m != null && !m.optString("version").isEmpty()) {      // (Neon Grid: the version apart, in mono cyan)
                    String ver = "  v" + m.optString("version");
                    float vw = ts.measureText(ver);
                    String nm = TextUtils.ellipsize(m.optString("name"), tn, Math.max(1, avail - vw), TextUtils.TruncateAt.END).toString();
                    c.drawText(nm, tx, rf.centerY() - .15f * R, tn);
                    int was = ts.getColor(); ts.setColor(on ? 0xCC19E6FF : 0x6619E6FF);
                    c.drawText(ver, tx + tn.measureText(nm), rf.centerY() - .15f * R, ts);
                    ts.setColor(was);
                } else
                c.drawText(TextUtils.ellipsize((m == null ? a.optString("url") : m.optString("name")) + (m != null && !m.optString("version").isEmpty() ? "  v" + m.optString("version") : ""), tn, Math.max(1, avail), TextUtils.TruncateAt.END).toString(), tx, rf.centerY() - .15f * R, tn);
                ts.setColor(f ? Ui.WHITE_85 : Ui.WHITE_60);
                c.drawText(TextUtils.ellipsize(what(m) + (m != null && !m.optString("description").isEmpty() ? (nn ? "  //  " : "  ·  ") + m.optString("description") : ""), ts, Math.max(1, avail), TextUtils.TruncateAt.END).toString(), tx, rf.centerY() + 1.45f * R, ts);
            }
        }
    }
    private Bitmap logo(final String url) {
        if (url == null || url.isEmpty()) return null;
        if (logos.containsKey(url)) return logos.get(url);
        logos.put(url, null);
        h.imgs.run(new Runnable() { @Override public void run() {
            Bitmap b = null;
            try { byte[] d = HomeImages.http(url, null); if (d != null) b = HomeImages.decode(d, h.px(4), h.px(4)); } catch (Throwable ignored) { }
            final Bitmap fb = b;
            post(new Runnable() { @Override public void run() { logos.put(url, fb); listV.invalidate(); } });
        } });
        return null;
    }
}
