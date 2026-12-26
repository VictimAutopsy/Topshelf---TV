package com.topshelf.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Trakt: what you watch here is scrobbled (start / pause / stop with how far in — Trakt marks it watched past
 * 80%), and what you've watched elsewhere comes back: part-watched movies and episodes join Continue watching
 * (carrying on at the same point), and watched episodes get their ticks. My List and the watchlist are kept the
 * same (listSync), and a title can be rated as it ends (rate). Signed in with Trakt's TV sign-in
 * (a code at trakt.tv/activate) using a Trakt app of your own (made on the phone page).
 */
final class Trakt {
    private static final String P = "tk.", API = "https://api.trakt.tv";
    private final MainActivity act;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    volatile String setupKey = ""; volatile long setupUntil;
    volatile String userCode = "", verifyUrl = "", setupState = "";
    private volatile int pollGen;
    private long syncedAt;

    Trakt(MainActivity a) {
        act = a;
        prefs = a.getSharedPreferences(Bridge.PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(listWatch);
    }

    void dispose() { prefs.unregisterOnSharedPreferenceChangeListener(listWatch); main.removeCallbacks(listLater); }

    boolean connected() { return !prefs.getString(P + "refresh", "").isEmpty(); }
    /** Trakt's public data (ratings, related titles, comments): needs only the app key, not a sign-in. null if there's no key or it failed */
    /** the Trakt app ID is set up (public lists can be read, signed in or not) */
    boolean hasApp() { return !prefs.getString(P + "id", "").isEmpty(); }
    String pub(String path) {
        if (prefs.getString(P + "id", "").isEmpty()) return null;
        try {
            HttpURLConnection c = open(API + path, "GET", false);
            int code = c.getResponseCode();
            String s = code < 400 ? slurp(c.getInputStream()) : null;
            c.disconnect();
            return s;
        } catch (Exception e) { return null; }
    }
    /** marks a movie watched / not watched on Trakt too (when signed in) */
    void history(final boolean add, final String imdb) {
        if (!connected() || imdb == null || imdb.isEmpty()) return;
        new Thread(new Runnable() { @Override public void run() {
            postOrKeep("/sync/history" + (add ? "" : "/remove"), "{\"movies\":[{\"ids\":{\"imdb\":\"" + imdb + "\"}}]}");
        } }, "trakt-history").start();
    }
    /** marks a show's episodes (or the whole show, when eps is null) watched / not watched on Trakt too */
    void historyShow(final boolean add, final String imdb, final java.util.List<int[]> eps) {
        if (!connected() || imdb == null || !imdb.startsWith("tt")) return;
        new Thread(new Runnable() { @Override public void run() {
            try {
                JSONObject show = new JSONObject().put("ids", new JSONObject().put("imdb", imdb));
                if (eps != null) {
                    java.util.Map<Integer, JSONArray> by = new java.util.TreeMap<>();
                    for (int[] se : eps) { JSONArray a = by.get(se[0]); if (a == null) { a = new JSONArray(); by.put(se[0], a); } a.put(new JSONObject().put("number", se[1])); }
                    JSONArray ss = new JSONArray();
                    for (java.util.Map.Entry<Integer, JSONArray> en : by.entrySet()) ss.put(new JSONObject().put("number", en.getKey()).put("episodes", en.getValue()));
                    show.put("seasons", ss);
                }
                postOrKeep("/sync/history" + (add ? "" : "/remove"), new JSONObject().put("shows", new JSONArray().put(show)).toString());
            } catch (Exception ignored) { }
        } }, "trakt-history").start();
    }
    JSONObject status() {
        JSONObject o = new JSONObject();
        try {
            o.put("connected", connected()).put("user", prefs.getString(P + "user", "")).put("hasApp", !prefs.getString(P + "id", "").isEmpty())
             .put("state", setupState).put("code", userCode).put("url", verifyUrl).put("err", prefs.getString(P + "err", ""))
             .put("synced", prefs.getLong(P + "synced", 0)).put("pkce", pkce()).put("authUrl", authUrl);
        } catch (Exception ignored) { }
        return o;
    }
    void disconnect() {
        final String tok = prefs.getString(P + "access", "");
        final String id = prefs.getString(P + "id", ""), sec = prefs.getString(P + "secret", "");
        SharedPreferences.Editor e = prefs.edit();
        for (String k : new String[] { "access", "refresh", "exp", "user", "err", "synced", "pend" }) e.remove(P + k);
        e.apply();
        forgetLists();
        if (!tok.isEmpty()) io.execute(new Runnable() { @Override public void run() {
            try { JSONObject b = new JSONObject().put("token", tok).put("client_id", id); if (!sec.isEmpty()) b.put("client_secret", sec); post(API + "/oauth/revoke", b.toString(), false); } catch (Exception ignored) { }
        } });
        Diag.ev("trakt: disconnected");
    }

    // ================================================================== setup (the phone page)

    String newSetupKey() {
        if (!setupKey.isEmpty() && System.currentTimeMillis() < setupUntil) { setupUntil = System.currentTimeMillis() + 30 * 60000L; return setupKey; }
        String a = "abcdefghjkmnpqrstuvwxyz23456789"; StringBuilder b = new StringBuilder();
        java.security.SecureRandom r = new java.security.SecureRandom();
        for (int i = 0; i < 10; i++) b.append(a.charAt(r.nextInt(a.length())));
        setupKey = b.toString(); setupUntil = System.currentTimeMillis() + 30 * 60000L;
        setupState = connected() ? "Connected" : "Waiting for your phone";
        return setupKey;
    }
    String setupUrl() {
        if (act.link == null || act.link.port() == 0 || LinkServer.localIp().isEmpty()) return "";
        Diag.ev("trakt: a setup code was made (port " + act.link.port() + ")");
        return "http://" + LinkServer.localIp() + ":" + act.link.port() + "/trakt?k=" + newSetupKey();
    }
    boolean setupOk(String k) { return k != null && !setupKey.isEmpty() && setupKey.equals(k) && System.currentTimeMillis() < setupUntil; }

    String saveApp(String id, String secret) {
        id = id == null ? "" : id.trim(); secret = secret == null ? "" : secret.trim();
        if (id.length() < 20) return "Copy the Client ID from your Trakt app's page (it's a long code).";
        if (!secret.isEmpty() && secret.length() < 20) return "That Client Secret looks too short — copy it again, or leave it empty if Trakt says it wasn't issued.";
        prefs.edit().putString(P + "id", id).putString(P + "secret", secret).apply();
        return startSignIn();
    }
    /* Newer Trakt apps have no Client Secret: they sign in with PKCE. You allow it on Trakt (on the phone), Trakt shows a
       code, and you paste that code back into the phone page; the TV turns it into a sign-in. */
    boolean pkce() { return !prefs.getString(P + "id", "").isEmpty() && prefs.getString(P + "secret", "").isEmpty(); }
    private String verifier = "", authUrl = "";
    private String startPkce() {
        java.security.SecureRandom r = new java.security.SecureRandom();
        byte[] v = new byte[48]; r.nextBytes(v);
        verifier = android.util.Base64.encodeToString(v, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII"));
            String ch = android.util.Base64.encodeToString(h, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
            authUrl = "https://trakt.tv/oauth/authorize?response_type=code&client_id=" + android.net.Uri.encode(prefs.getString(P + "id", ""))
                    + "&redirect_uri=" + android.net.Uri.encode("urn:ietf:wg:oauth:2.0:oob") + "&code_challenge=" + ch + "&code_challenge_method=S256";
        } catch (Exception e) { return "Couldn't prepare the sign-in: " + e.getMessage(); }
        userCode = ""; verifyUrl = "";
        setupState = "Open Trakt, allow TopShelf, then paste the code Trakt shows";
        // a second way, if Trakt allows it for this app: the TV-style code at trakt.tv/activate
        new Thread(new Runnable() { @Override public void run() {
            try {
                JSONObject o = new JSONObject(post(API + "/oauth/device/code", new JSONObject().put("client_id", prefs.getString(P + "id", "")).toString(), false));
                if (o.optString("user_code").isEmpty()) return;
                userCode = o.optString("user_code"); verifyUrl = o.optString("verification_url", "https://trakt.tv/activate");
                Diag.ev("trakt: Trakt gave a code for " + verifyUrl.replace("https://", "") + " (" + userCode.length() + " characters, good for " + o.optLong("expires_in", 0) + " s)");
                final String dc = o.optString("device_code");
                final long interval = Math.max(5, o.optLong("interval", 5)) * 1000L, until = System.currentTimeMillis() + o.optLong("expires_in", 600) * 1000L;
                final int gen = ++pollGen;
                refreshUi();
                poll(gen, dc, interval, until);
            } catch (Exception e) { Diag.ev("trakt: no TV code for this app (" + e.getMessage() + ")"); }
        } }, "trakt-device").start();
        refreshUi();
        return "";
    }
    /** the code Trakt showed after you allowed it */
    String finishPkce(String code) {
        code = code == null ? "" : code.trim();
        if (code.isEmpty()) return "Paste the code Trakt showed you.";
        if (verifier.isEmpty()) return "Start again: tap Open Trakt first.";
        try {
            HttpURLConnection c = open(API + "/oauth/token", "POST", false);
            c.setDoOutput(true);
            try (OutputStream o = c.getOutputStream()) {
                o.write(new JSONObject().put("code", code).put("client_id", prefs.getString(P + "id", "")).put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
                        .put("grant_type", "authorization_code").put("code_verifier", verifier).toString().getBytes("UTF-8"));
            }
            int rc = c.getResponseCode();
            String body = rc < 400 ? slurp(c.getInputStream()) : (c.getErrorStream() == null ? "" : slurp(c.getErrorStream()));
            c.disconnect();
            if (rc != 200) { Diag.ev("trakt: code refused " + rc + " " + (body.length() > 120 ? body.substring(0, 120) : body)); return rc == 400 || rc == 401 ? "Trakt didn't accept that code — tap Open Trakt again and paste the new code." : "Trakt said " + rc + " — try again."; }
            saveTokens(new JSONObject(body));
            verifier = ""; authUrl = "";
            try { JSONObject me = new JSONObject(get(API + "/users/me")); prefs.edit().putString(P + "user", me.optString("username")).apply(); } catch (Exception ignored) { }
            setupState = "Connected" + (prefs.getString(P + "user", "").isEmpty() ? "" : " · " + prefs.getString(P + "user", ""));
            Diag.ev("trakt: connected (PKCE)");
            refreshUi();
            sync(true);
            return "";
        } catch (Exception e) { return "Couldn't reach Trakt: " + e.getMessage(); }
    }
    String startSignIn() {
        if (pkce()) return startPkce();
        try {
            JSONObject o = new JSONObject(post(API + "/oauth/device/code", new JSONObject().put("client_id", prefs.getString(P + "id", "")).toString(), false));
            if (o.optString("user_code").isEmpty()) return "Trakt didn't accept that Client ID.";
            userCode = o.optString("user_code"); verifyUrl = o.optString("verification_url", "https://trakt.tv/activate");
                Diag.ev("trakt: Trakt gave a code for " + verifyUrl.replace("https://", "") + " (" + userCode.length() + " characters, good for " + o.optLong("expires_in", 0) + " s)");
            setupState = "Enter the code " + userCode + " at " + verifyUrl.replace("https://", "");
            final String dc = o.optString("device_code");
            final long interval = Math.max(5, o.optLong("interval", 5)) * 1000L, until = System.currentTimeMillis() + o.optLong("expires_in", 600) * 1000L;
            final int gen = ++pollGen;
            new Thread(new Runnable() { @Override public void run() { poll(gen, dc, interval, until); } }, "trakt-signin").start();
            refreshUi();
            return "";
        } catch (Exception e) { return "Couldn't reach Trakt: " + e.getMessage(); }
    }
    private void poll(int gen, String dc, long interval, long until) {
        long wait = interval;
        while (gen == pollGen && System.currentTimeMillis() < until) {
            try { Thread.sleep(wait); } catch (InterruptedException e) { return; }
            try {
                HttpURLConnection c = open(API + "/oauth/device/token", "POST", false);
                c.setDoOutput(true);
                try (OutputStream o = c.getOutputStream()) { JSONObject b = new JSONObject().put("code", dc).put("client_id", prefs.getString(P + "id", "")); if (!prefs.getString(P + "secret", "").isEmpty()) b.put("client_secret", prefs.getString(P + "secret", "")); o.write(b.toString().getBytes("UTF-8")); }
                int code = c.getResponseCode();
                String body = code < 400 ? slurp(c.getInputStream()) : "";
                c.disconnect();
                if (code == 400) continue;                         // still waiting for you
                if (code == 429) { wait += 2000; continue; }
                if (code != 200 && pkce()) { Diag.ev("trakt: TV code refused " + code); userCode = ""; refreshUi(); return; }
                if (code != 200) Diag.ev("trakt: waiting for the code ended with " + code);
                if (code != 200) { setupState = code == 418 ? "You chose not to allow it — start again" : code == 410 ? "The code expired — start again" : "Trakt said " + code + " — start again"; userCode = ""; refreshUi(); return; }
                saveTokens(new JSONObject(body));
                userCode = "";
                try { JSONObject me = new JSONObject(get(API + "/users/me")); prefs.edit().putString(P + "user", me.optString("username")).apply(); } catch (Exception ignored) { }
                setupState = "Connected" + (prefs.getString(P + "user", "").isEmpty() ? "" : " · " + prefs.getString(P + "user", ""));
                Diag.ev("trakt: connected");
                refreshUi();
                sync(true);
                return;
            } catch (Exception e) { /* (a blip: keep asking) */ }
        }
        if (gen == pollGen && !connected()) { if (!pkce()) setupState = "The code expired — start again"; userCode = ""; refreshUi(); }
    }
    private void refreshUi() { main.post(new Runnable() { @Override public void run() { NativeHome h = act.nativeHome(); if (h != null) h.setupRefresh(); } }); }

    private void saveTokens(JSONObject t) {
        prefs.edit().putString(P + "access", t.optString("access_token")).putString(P + "refresh", t.optString("refresh_token"))
                .putLong(P + "exp", System.currentTimeMillis() + Math.max(600, t.optLong("expires_in", 86400) - 600) * 1000L).remove(P + "err")
                /* written before going on (it was left to be written a moment later). Trakt gives a new renewal key each
                   day and the old one stops working at once: if TopShelf was closed in that moment (an update installing,
                   say) the new key was lost and Trakt signed it out. That's the likely cause of "sign-in expired" on 8 Nov,
                   a day of many updates. */
                .commit();
    }
    private synchronized String token() throws Exception {
        if (!connected()) throw new Exception("not connected to Trakt");
        if (System.currentTimeMillis() < prefs.getLong(P + "exp", 0)) return prefs.getString(P + "access", "");
        HttpURLConnection c = open(API + "/oauth/token", "POST", false);
        c.setDoOutput(true);
        try (OutputStream o = c.getOutputStream()) {
            JSONObject b = new JSONObject().put("refresh_token", prefs.getString(P + "refresh", "")).put("client_id", prefs.getString(P + "id", ""))
                    .put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob").put("grant_type", "refresh_token");
            if (!prefs.getString(P + "secret", "").isEmpty()) b.put("client_secret", prefs.getString(P + "secret", ""));
            o.write(b.toString().getBytes("UTF-8"));
        }
        int code = c.getResponseCode();
        String body = code < 400 ? slurp(c.getInputStream()) : "";
        c.disconnect();
        if (code == 400 || code == 401) { prefs.edit().remove(P + "refresh").putString(P + "err", "Trakt signed TopShelf out — set it up again").apply(); throw new Exception("Trakt sign-in expired"); }
        if (code != 200) throw new Exception("Trakt " + code);
        saveTokens(new JSONObject(body));
        return prefs.getString(P + "access", "");
    }

    // ================================================================== scrobbling

    /** start / pause / stop for a movie (video = its id) or an episode (video = show:season:episode) */
    void scrobble(final String what, final String type, final String titleId, final String video, final double pct) {
        if (!connected() || !titleId.startsWith("tt")) return;
        io.execute(new Runnable() { @Override public void run() {
            try {
                JSONObject b = new JSONObject().put("progress", Math.round(pct * 100) / 100.0);
                if ("series".equals(type)) {
                    String[] p = video.split(":");
                    if (p.length < 3) return;
                    b.put("show", new JSONObject().put("ids", new JSONObject().put("imdb", titleId)));
                    b.put("episode", new JSONObject().put("season", Integer.parseInt(p[p.length - 2])).put("number", Integer.parseInt(p[p.length - 1])));
                } else b.put("movie", new JSONObject().put("ids", new JSONObject().put("imdb", titleId)));
                post(API + "/scrobble/" + what, b.toString(), true);
                Diag.ev("trakt: " + what + " " + video + " at " + Math.round(pct) + "%");
            } catch (Exception e) {
                Diag.ev("trakt: scrobble " + what + " failed " + e.getMessage());
                // (watched to the end while Trakt couldn't be reached: put in your history at the next sync, with the time it was)
                if (what.equals("stop") && pct >= 80 && unsent(e)) try {
                    SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.000'Z'", Locale.US); f.setTimeZone(TimeZone.getTimeZone("UTC"));
                    String when = f.format(new java.util.Date());
                    JSONObject ids = new JSONObject().put("imdb", titleId);
                    if ("series".equals(type)) {
                        String[] p = video.split(":");
                        JSONObject ep = new JSONObject().put("number", Integer.parseInt(p[p.length - 1])).put("watched_at", when);
                        JSONObject se = new JSONObject().put("number", Integer.parseInt(p[p.length - 2])).put("episodes", new JSONArray().put(ep));
                        keep("/sync/history", new JSONObject().put("shows", new JSONArray().put(new JSONObject().put("ids", ids).put("seasons", new JSONArray().put(se)))).toString());
                    } else keep("/sync/history", new JSONObject().put("movies", new JSONArray().put(new JSONObject().put("ids", ids).put("watched_at", when))).toString());
                } catch (Exception ignored) { }
            }
        } });
    }

    // ================================================================== what you watched elsewhere

    /** Trakt's paused movies/episodes into Continue watching, and watched episodes as ticks (every 15 minutes at most unless forced) */
    // show → {when you last watched it, as of asking for its next episode; when that was asked; 1: there was one}
    private final Map<String, long[]> nextFor = new java.util.concurrent.ConcurrentHashMap<>();
    void sync(boolean force) {
        if (!connected()) return;
        if (!force && System.currentTimeMillis() - syncedAt < 15 * 60000L) return;
        syncedAt = System.currentTimeMillis();
        io.execute(new Runnable() { @Override public void run() {
            try {
                flushPending();
                try { listSync(); } catch (Exception e) { Diag.ev("trakt: My List and the watchlist weren't matched (" + e.getMessage() + ")"); }
                // part-watched, newest first
                JSONArray pb = new JSONArray(get(API + "/sync/playback?limit=30"));
                SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US); iso.setTimeZone(TimeZone.getTimeZone("UTC"));
                for (int i = 0; i < pb.length(); i++) {
                    JSONObject x = pb.optJSONObject(i);
                    long at = 0; try { at = iso.parse(x.optString("paused_at")).getTime(); } catch (Exception ignored) { }
                    double pct = x.optDouble("progress", 0);
                    if ("movie".equals(x.optString("type"))) {
                        JSONObject mv = x.optJSONObject("movie");
                        String imdb = mv == null || mv.optJSONObject("ids") == null ? "" : mv.optJSONObject("ids").optString("imdb");
                        if (imdb.isEmpty()) continue;
                        Progress.putRemote(act, imdb, pct, at, "", 0, 0, title("movie", imdb, mv.optString("title")), "");
                    } else if ("episode".equals(x.optString("type"))) {
                        JSONObject ep = x.optJSONObject("episode"), sh = x.optJSONObject("show");
                        String imdb = sh == null || sh.optJSONObject("ids") == null ? "" : sh.optJSONObject("ids").optString("imdb");
                        if (imdb.isEmpty() || ep == null) continue;
                        int s = ep.optInt("season"), n = ep.optInt("number");
                        Progress.putRemote(act, imdb + ":" + s + ":" + n, pct, at, imdb, s, n, title("series", imdb, sh.optString("title")),
                                "S" + s + " · E" + n + "  " + ep.optString("title"));
                    }
                }
                List<JSONObject> lately = watchedSync(iso, force);
                /* The next episode of each show you've been watching, wherever you watched it (Continue watching
                   only had what was paused part-way, and next episodes of shows finished on this TV: a show
                   you'd been watching in another app never appeared). Trakt is asked once per show each time
                   you watch more of it; the fifteen most recent. */
                Collections.sort(lately, new Comparator<JSONObject>() { @Override public int compare(JSONObject a, JSONObject b) { return Long.compare(b.optLong("at"), a.optLong("at")); } });
                int nexts = 0, asked = 0;
                for (int i = 0; i < lately.size() && i < 15; i++) {
                    JSONObject sh = lately.get(i);
                    String imdb = sh.optString("imdb"); long at = sh.optLong("at");
                    // (a show you're caught up with is asked about again every six hours: its new episode used to stay out
                    //  of Continue watching until TopShelf was started afresh)
                    long[] had = nextFor.get(imdb);
                    if (had != null && had[0] == at && (had[2] == 1 || System.currentTimeMillis() - had[1] < 6 * 3600000L)) continue;
                    try {
                        asked++;
                        JSONObject pr = new JSONObject(get(API + "/shows/" + imdb + "/progress/watched?hidden=false&specials=false&count_specials=false"));
                        JSONObject nx = pr.optJSONObject("next_episode"), last = pr.optJSONObject("last_episode");
                        nextFor.put(imdb, new long[] { at, System.currentTimeMillis(), nx != null && last != null ? 1 : 0 });
                        if (nx == null || last == null) continue;                 // (caught up, or nothing watched)
                        int ls = last.optInt("season"), le = last.optInt("number"), ns = nx.optInt("season"), ne = nx.optInt("number");
                        Progress.putRemoteNext(act, imdb + ":" + ls + ":" + le, at, imdb, ls, le, title("series", imdb, sh.optString("name")),
                                "S" + ls + " · E" + le + "  " + last.optString("title"), imdb + ":" + ns + ":" + ne, "S" + ns + " · E" + ne + "  " + nx.optString("title"));
                        nexts++;
                    } catch (Exception e) { Diag.ev("trakt: a show's next episode failed " + e.getMessage()); }
                }
                prefs.edit().putLong(P + "synced", System.currentTimeMillis()).remove(P + "err").apply();
                Diag.ev("trakt: synced (" + pb.length() + " in progress, " + watchedNote + ", " + Math.min(15, lately.size()) + " shows watched lately: " + asked + " asked, " + nexts + " with a next episode)");
            } catch (Exception e) {
                prefs.edit().putString(P + "err", String.valueOf(e.getMessage())).apply();
                Diag.ev("trakt: sync failed " + e.getMessage());
            }
        } });
    }
    // ================================================================== what Trakt has: watched, ratings, the watchlist

    /* What Trakt said last time, kept in a file (not the settings: a long history is thousands of episodes, and the
       settings are written whole each time): movies / eps = watched there, list = on both My List and the watchlist,
       sent = put on the watchlist from here and not yet seen in its answer, here = only on My List on purpose,
       over = only on the watchlist because My List is full, rated = your ratings ("movie:tt…" → 1–10). */
    private JSONObject st;
    private java.io.File stFile() { return new java.io.File(act.getFilesDir(), "trakt-state.json"); }
    private synchronized JSONObject st() {
        if (st == null) try {
            java.io.File f = stFile(); byte[] b = new byte[(int) f.length()];
            java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f));
            try { in.readFully(b); } finally { in.close(); }
            st = new JSONObject(new String(b, "UTF-8"));
        } catch (Exception e) { st = new JSONObject(); }
        return st;
    }
    private synchronized void stSave() {
        try {
            java.io.File f = stFile(), t = new java.io.File(f.getPath() + ".tmp");
            java.io.FileOutputStream o = new java.io.FileOutputStream(t);
            try { o.write(st().toString().getBytes("UTF-8")); } finally { o.close(); }
            t.renameTo(f);
        } catch (Exception ignored) { }
    }
    private Set<String> stSet(String k) { Set<String> s = new HashSet<>(); JSONArray a = st().optJSONArray(k); if (a != null) for (int i = 0; i < a.length(); i++) s.add(a.optString(i)); return s; }
    /** a backup was put back, or Trakt disconnected: what's missing from My List then isn't something you took off it */
    void forgetLists() { synchronized (this) { st = new JSONObject(); stFile().delete(); } recentAdd.clear(); recentDel.clear(); }

    /** Every page of one of Trakt's lists (since summer 2026 it gives them in pages: only the first 100 used to come). An
        exception when a page doesn't: half a list must never pass for all of it. */
    private JSONArray paged(String path) throws Exception {
        JSONArray all = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (int pg = 1; pg <= 200; pg++) {
            int[] pages = new int[1];
            String body = get(API + path + (path.contains("?") ? "&" : "?") + "page=" + pg + "&limit=250", pages);
            JSONArray a = new JSONArray(body);
            if (a.length() == 0 || !seen.add(body)) break;               // (past the end, or the last page once more)
            for (int i = 0; i < a.length(); i++) all.put(a.opt(i));
            if (pages[0] > 0 && pg >= pages[0]) break;
        }
        return all;
    }
    private static String imdbOf(JSONObject m) { JSONObject ids = m == null ? null : m.optJSONObject("ids"); String s = ids == null ? "" : ids.optString("imdb"); return s.startsWith("tt") ? s : ""; }

    private String watchedNote = "";
    /** your whole history into the ticks (when it changed since last time, else twice a day); gives the shows watched lately */
    private List<JSONObject> watchedSync(SimpleDateFormat iso, boolean force) throws Exception {
        String key = "", rk = "";
        try {
            JSONObject la = new JSONObject(get(API + "/sync/last_activities"));
            JSONObject m = la.optJSONObject("movies"), e = la.optJSONObject("episodes"), s = la.optJSONObject("shows");
            if (m != null && e != null) key = m.optString("watched_at") + "|" + e.optString("watched_at");
            if (m != null && s != null) rk = m.optString("rated_at") + "|" + s.optString("rated_at");
        } catch (Exception ignored) { }
        try { if (rk.isEmpty() || !rk.equals(st().optString("ratedKey"))) ratingsSync(rk); } catch (Exception e) { Diag.ev("trakt: your ratings didn't come (" + e.getMessage() + ")"); }
        List<JSONObject> lately = new ArrayList<>();
        long now = System.currentTimeMillis();
        if (!force && !key.isEmpty() && key.equals(st().optString("key")) && Math.abs(now - st().optLong("at")) < 12 * 3600000L && st().optJSONArray("lately") != null) {
            JSONArray l = st().optJSONArray("lately"); for (int i = 0; i < l.length(); i++) lately.add(l.optJSONObject(i));
            watchedNote = "history unchanged";
            return lately;
        }
        JSONArray ws = paged("/sync/watched/shows?extended=progress");
        Set<String> eps = new HashSet<>();
        int caught = 0;
        long twoMonths = now - 60L * 86400000L;
        for (int i = 0; i < ws.length(); i++) {
            JSONObject x = ws.optJSONObject(i);
            if (x == null) continue;
            JSONObject sh = x.optJSONObject("show");
            String imdb = imdbOf(sh);
            if (imdb.isEmpty()) continue;
            // (shows you've watched lately: their next episodes)
            try { long lw = iso.parse(x.optString("last_watched_at")).getTime(); if (lw > twoMonths) lately.add(new JSONObject().put("imdb", imdb).put("at", lw).put("name", sh.optString("title"))); } catch (Exception ignored) { }
            JSONArray ss = x.optJSONArray("seasons");
            if (ss == null) continue;
            int n = 0;
            for (int k = 0; k < ss.length(); k++) {
                JSONObject se = ss.optJSONObject(k); JSONArray es = se == null ? null : se.optJSONArray("episodes");
                if (es != null) for (int j = 0; j < es.length(); j++) {
                    JSONObject e = es.optJSONObject(j);
                    if (e == null || (e.has("completed") && !e.optBoolean("completed")) || (e.has("plays") && e.optInt("plays") < 1)) continue;
                    if (eps.add(imdb + ":" + se.optInt("number") + ":" + e.optInt("number")) && se.optInt("number") > 0) n++;
                }
            }
            int aired = sh.optInt("aired_episodes");
            if (aired > 0 && n >= aired) { eps.add(imdb); caught++; }          // (every episode out so far: the show counts as finished)
        }
        JSONArray wm = paged("/sync/watched/movies");
        Set<String> movies = new HashSet<>();
        for (int i = 0; i < wm.length(); i++) { String im = wm.optJSONObject(i) == null ? "" : imdbOf(wm.optJSONObject(i).optJSONObject("movie")); if (!im.isEmpty()) movies.add(im); }
        // (gone: what Trakt had last time and hasn't now. An answer with shows but no episodes at all is taken as "it didn't say")
        boolean noEps = eps.isEmpty() && ws.length() > 0;
        Set<String> gone = lost(stSet("movies"), movies), all = new HashSet<>(movies);
        if (!noEps) gone.addAll(lost(stSet("eps"), eps));
        all.addAll(eps);
        gone.removeAll(all);
        boolean ch = Progress.mergeWatched(act, all, gone);
        synchronized (this) {
            st().put("movies", new JSONArray(movies)).put("key", key).put("at", now).put("lately", new JSONArray(lately));
            if (!noEps) st().put("eps", new JSONArray(eps));
        }
        stSave();
        watchedNote = "watched: " + movies.size() + " movies, " + (eps.size() - caught) + " episodes of " + ws.length() + " shows (" + caught + " finished)" + (ch ? ", ticks changed" : "") + (noEps ? ", Trakt gave no episodes" : "");
        return lately;
    }

    /** in the old set and not the new one; none when most of a long list went at once (a fault there, not you) */
    private static Set<String> lost(Set<String> old, Set<String> nu) {
        Set<String> g = new HashSet<>(old); g.removeAll(nu);
        if (g.size() > 30 && g.size() > old.size() / 2) { Diag.ev("trakt: " + g.size() + " of " + old.size() + " watched titles missing at once: ticks left as they are"); g.clear(); }
        return g;
    }

    // ---- ratings
    private void ratingsSync(String rk) throws Exception {
        JSONArray a = paged("/sync/ratings");
        JSONObject r = new JSONObject();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            String ty = x == null ? "" : x.optString("type");
            if (!ty.equals("movie") && !ty.equals("show")) continue;
            String im = imdbOf(x.optJSONObject(ty));
            if (!im.isEmpty()) r.put((ty.equals("show") ? "series:" : "movie:") + im, x.optInt("rating"));
        }
        synchronized (this) { st().put("rated", r).put("ratedKey", rk); }
        stSave();
    }
    /** your rating of a title (1–10), 0 when you haven't given one */
    synchronized int rating(String type, String imdb) { JSONObject r = st().optJSONObject("rated"); return r == null ? 0 : r.optInt(type + ":" + imdb); }
    /** rates a movie or a show on Trakt (0: takes your rating away) */
    void rate(final String type, final String imdb, final int n) {
        if (!connected() || !imdb.startsWith("tt")) return;
        synchronized (this) {
            try {
                JSONObject r = st().optJSONObject("rated"); if (r == null) { r = new JSONObject(); st().put("rated", r); }
                if (n > 0) r.put(type + ":" + imdb, n); else r.remove(type + ":" + imdb);
            } catch (Exception ignored) { }
        }
        io.execute(new Runnable() { @Override public void run() {
            stSave();
            postOrKeep("/sync/ratings" + (n > 0 ? "" : "/remove"), "{\"" + (type.equals("series") ? "shows" : "movies") + "\":[{" + (n > 0 ? "\"rating\":" + n + "," : "") + "\"ids\":{\"imdb\":\"" + imdb + "\"}}]}");
        } });
    }

    // ---- My List and the watchlist
    /* They are kept the same both ways. What's on one and wasn't on both last time is new: it goes on the other. What was
       on both and is on one only was taken off: it comes off the other. Trakt takes a title off its watchlist by itself
       once you watch it (a show at its first episode): one you've started stays on My List. */
    private static final int LIST_MAX = 200;
    private final Map<String, Long> recentAdd = new java.util.concurrent.ConcurrentHashMap<>(), recentDel = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean writing;            // (this sync's own change to My List)
    private boolean fullSaid;
    private final Runnable listLater = new Runnable() { @Override public void run() {
        if (connected()) io.execute(new Runnable() { @Override public void run() { try { listSync(); } catch (Exception e) { Diag.ev("trakt: My List and the watchlist weren't matched (" + e.getMessage() + ")"); } } });
    } };
    // (kept in a field: Android holds these listeners only weakly)
    private final SharedPreferences.OnSharedPreferenceChangeListener listWatch = new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences sp, String k) {
            if (!"ui.mylist".equals(k) || !connected() || writing) return;
            main.removeCallbacks(listLater); main.postDelayed(listLater, 6000);       // (a moment, for several in a row)
        }
    };
    private static String listKey(JSONObject o) { String id = o == null ? "" : o.optString("id"); return id.matches("tt\\d+") ? ("series".equals(o.optString("type")) ? "series:" : "movie:") + id : ""; }
    private JSONArray myList() { try { return new JSONArray(prefs.getString("ui.mylist", "[]")); } catch (Exception e) { return new JSONArray(); } }
    private boolean started(String key) {
        String id = key.substring(key.indexOf(':') + 1);
        if (Progress.watched(act, id)) return true;
        if (key.startsWith("movie:")) return Progress.get(act, id) != null;
        if (Progress.lastEpisode(act, id) != null) return true;
        for (String e : stSet("eps")) if (e.startsWith(id + ":")) return true;
        return false;
    }
    private void listSync() throws Exception {
        if (!connected()) return;
        JSONArray w = paged("/sync/watchlist?extended=full");
        final Map<String, JSONObject> there = new java.util.LinkedHashMap<>();
        final Map<String, String> when = new java.util.HashMap<>();
        for (int i = 0; i < w.length(); i++) {
            JSONObject x = w.optJSONObject(i);
            String ty = x == null ? "" : x.optString("type");
            if (!ty.equals("movie") && !ty.equals("show")) continue;
            String im = imdbOf(x.optJSONObject(ty));
            if (im.isEmpty()) continue;
            String k = (ty.equals("show") ? "series:" : "movie:") + im;
            there.put(k, x.optJSONObject(ty)); when.put(k, x.optString("listed_at"));
        }
        // (a change just sent may take a few minutes to show in Trakt's answer: what was sent is what counts)
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : recentDel.entrySet()) if (now - e.getValue() < 6 * 60000L) there.remove(e.getKey()); else recentDel.remove(e.getKey());
        for (Map.Entry<String, Long> e : recentAdd.entrySet()) if (now - e.getValue() >= 6 * 60000L) recentAdd.remove(e.getKey());

        Set<String> both = stSet("list"), sent = stSet("sent"), here = stSet("here"), over = stSet("over"), mine = new HashSet<>();
        JSONArray ml = myList();
        for (int i = 0; i < ml.length(); i++) { String k = listKey(ml.optJSONObject(i)); if (!k.isEmpty()) mine.add(k); }
        boolean full = ml.length() >= LIST_MAX;

        List<String> toHere = new ArrayList<>(), offThere = new ArrayList<>(), toThere = new ArrayList<>();
        Set<String> offHere = new HashSet<>();
        for (String k : there.keySet()) {
            if (mine.contains(k)) continue;
            if (over.contains(k)) { if (!full) toHere.add(k); }
            else if (!both.contains(k) && !sent.contains(k)) toHere.add(k);
            else if (full) over.add(k);                    // (My List was full and dropped its oldest: not something you took off)
            else offThere.add(k);
        }
        if (offThere.size() > 10 && offThere.size() > both.size() / 2) { Diag.ev("trakt: " + offThere.size() + " titles missing from My List at once: put back, not taken off the watchlist"); toHere.addAll(offThere); offThere.clear(); }
        for (String k : mine) {
            if (there.containsKey(k)) { here.remove(k); continue; }
            if (here.contains(k)) continue;
            if (both.contains(k)) { if (started(k)) here.add(k); else offHere.add(k); }
            else if (!recentAdd.containsKey(k)) toThere.add(k);
        }
        if (offHere.size() > 10 && offHere.size() > both.size() / 2) { Diag.ev("trakt: " + offHere.size() + " titles gone from the watchlist at once: kept on My List"); here.addAll(offHere); offHere.clear(); }

        // off the watchlist, and onto it
        if (!offThere.isEmpty()) {
            post(API + "/sync/watchlist/remove", listBody(offThere), true);
            for (String k : offThere) { recentDel.put(k, now); recentAdd.remove(k); there.remove(k); }
        }
        if (!toThere.isEmpty()) try {
            JSONObject r = new JSONObject(post(API + "/sync/watchlist", listBody(toThere), true)), nf = r.optJSONObject("not_found");
            for (String k : toThere) { recentAdd.put(k, now); recentDel.remove(k); if (!sent.add(k)) { here.add(k); sent.remove(k); } }     // (sent before and still not there: only here, then)
            if (nf != null) for (String ty : new String[] { "movies", "shows" }) {
                JSONArray a = nf.optJSONArray(ty);
                if (a != null) for (int i = 0; i < a.length(); i++) { String im = imdbOf(a.optJSONObject(i)); if (!im.isEmpty()) { String k = (ty.equals("shows") ? "series:" : "movie:") + im; here.add(k); sent.remove(k); } }
            }
        } catch (Exception e) {
            if (!"Trakt 420".equals(e.getMessage())) throw e;
            Diag.ev("trakt: the watchlist is full (" + there.size() + ")");
            if (!fullSaid) { fullSaid = true; main.post(new Runnable() { @Override public void run() { NativeHome h = act.nativeHome(); if (h != null) h.toast("Your Trakt watchlist is full, so new ones stay on My List only"); } }); }
        }

        // onto My List (newest first), and off it
        Collections.sort(toHere, new Comparator<String>() { @Override public int compare(String a, String b) { return String.valueOf(when.get(b)).compareTo(String.valueOf(when.get(a))); } });
        final List<JSONObject> add = new ArrayList<>();
        int room = LIST_MAX - (ml.length() - offHere.size());
        for (String k : toHere) {
            if (add.size() >= room) { over.add(k); continue; }
            String ty = k.substring(0, k.indexOf(':'));
            JSONObject m = there.get(k) == null ? null : Feeds.traktMeta(there.get(k), ty);
            if (m != null) { add.add(NativeVod.slim(m, ty)); over.remove(k); }
        }
        if (!add.isEmpty() || !offHere.isEmpty()) {
            final Set<String> off = offHere;
            final boolean first = both.isEmpty();
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            // (on the screen's thread, where My List is changed by hand too: neither can write over the other)
            main.post(new Runnable() { @Override public void run() {
                try {
                    JSONArray cur = myList(), out = new JSONArray();
                    Set<String> have = new HashSet<>();
                    for (int i = 0; i < cur.length(); i++) have.add(listKey(cur.optJSONObject(i)));
                    if (!first) for (JSONObject o : add) if (have.add(listKey(o))) out.put(o);
                    for (int i = 0; i < cur.length(); i++) if (!off.contains(listKey(cur.optJSONObject(i)))) out.put(cur.optJSONObject(i));
                    if (first) for (JSONObject o : add) if (have.add(listKey(o))) out.put(o);       // (the first time: yours stay in front)
                    writing = true;
                    try { prefs.edit().putString("ui.mylist", out.toString()).apply(); } finally { writing = false; }
                    NativeHome h = act.nativeHome();
                    if (h != null) h.listChanged();
                } catch (Exception ignored) { }
                finally { done.countDown(); }
            } });
            done.await(5, java.util.concurrent.TimeUnit.SECONDS);
        }

        // what's on both now
        both.clear();
        mine.removeAll(offHere); for (JSONObject o : add) mine.add(listKey(o));
        for (String k : mine) if (there.containsKey(k)) { both.add(k); sent.remove(k); }
        sent.retainAll(mine); here.retainAll(mine); over.retainAll(there.keySet());
        synchronized (this) { st().put("list", new JSONArray(both)).put("sent", new JSONArray(sent)).put("here", new JSONArray(here)).put("over", new JSONArray(over)); }
        stSave();
        if (!add.isEmpty() || !offHere.isEmpty() || !toThere.isEmpty() || !offThere.isEmpty())
            Diag.ev("trakt: My List and the watchlist matched (" + add.size() + " added here, " + offHere.size() + " taken off here, " + toThere.size() + " sent, " + offThere.size() + " taken off there)");
    }
    private static String listBody(List<String> keys) throws Exception {
        JSONArray m = new JSONArray(), s = new JSONArray();
        for (String k : keys) (k.startsWith("series:") ? s : m).put(new JSONObject().put("ids", new JSONObject().put("imdb", k.substring(k.indexOf(':') + 1))));
        return new JSONObject().put("movies", m).put("shows", s).toString();
    }

    // ---- changes that couldn't be sent: kept, and sent at the next sync
    private static boolean unsent(Exception e) { String m = String.valueOf(e.getMessage()); return !m.startsWith("Trakt 4") || m.startsWith("Trakt 401") || m.startsWith("Trakt 429"); }
    private void postOrKeep(String path, String body) {
        try { post(API + path, body, true); }
        catch (Exception e) { Diag.ev("trakt: " + path + " failed " + e.getMessage() + (unsent(e) ? ", kept for later" : "")); if (unsent(e)) keep(path, body); }
    }
    private void keep(String path, String body) {
        synchronized (recentAdd) {
            try {
                JSONArray a = new JSONArray(prefs.getString(P + "pend", "[]"));
                if (a.length() < 100) prefs.edit().putString(P + "pend", a.put(new JSONObject().put("p", path).put("b", body)).toString()).apply();
            } catch (Exception ignored) { }
        }
    }
    private void flushPending() {
        JSONArray a;
        synchronized (recentAdd) {
            try { a = new JSONArray(prefs.getString(P + "pend", "[]")); } catch (Exception e) { return; }
            if (a.length() == 0) return;
            prefs.edit().remove(P + "pend").apply();
        }
        Diag.ev("trakt: sending " + a.length() + " change(s) kept from before");
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) postOrKeep(o.optString("p"), o.optString("b")); }
    }

    /** a title's poster and name for Continue watching (from Cinemeta, remembered) */
    private final java.util.Map<String, JSONObject> titles = new java.util.HashMap<>();
    private JSONObject title(String type, String imdb, String name) {
        JSONObject t = titles.get(imdb);
        if (t != null) return t;
        try {
            t = new JSONObject().put("id", imdb).put("type", type).put("name", name);
            JSONObject m = new JSONObject(Addons.get("https://v3-cinemeta.strem.io/meta/" + type + "/" + imdb + ".json")).optJSONObject("meta");
            if (m != null) {
                JSONObject s = NativeVod.slim(m, type);
                s.put("id", imdb); s.put("type", type);
                t = s;
            }
        } catch (Exception ignored) { }
        titles.put(imdb, t);
        return t;
    }

    // ================================================================== bits

    private HttpURLConnection open(String url, String method, boolean auth) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(12000); c.setReadTimeout(20000);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("trakt-api-version", "2");
        c.setRequestProperty("trakt-api-key", prefs.getString(P + "id", ""));
        c.setRequestProperty("User-Agent", "TopShelf/1.0");
        if (auth) c.setRequestProperty("Authorization", "Bearer " + token());
        return c;
    }
    private String get(String url) throws Exception { return get(url, null); }
    /** pages[0]: how many pages Trakt says there are (0: it doesn't say) */
    private String get(String url, int[] pages) throws Exception {
        HttpURLConnection c = open(url, "GET", true);
        int code = c.getResponseCode();
        if (pages != null) try { pages[0] = Integer.parseInt(c.getHeaderField("X-Pagination-Page-Count").trim()); } catch (Exception ignored) { }
        String s = code < 400 ? slurp(c.getInputStream()) : "";
        c.disconnect();
        if (code == 401) { prefs.edit().putLong(P + "exp", 0).apply(); throw new Exception("Trakt 401"); }
        if (code >= 400) throw new Exception("Trakt " + code);
        return s;
    }
    private String post(String url, String json, boolean auth) throws Exception {
        HttpURLConnection c = open(url, "POST", auth);
        c.setDoOutput(true);
        try (OutputStream o = c.getOutputStream()) { o.write(json.getBytes("UTF-8")); }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String s = in == null ? "" : slurp(in);
        c.disconnect();
        if (code >= 400 && code != 409) throw new Exception("Trakt " + code);       // (409: already scrobbled — fine)
        return s.isEmpty() ? "{}" : s;
    }
    private static String slurp(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }
}
