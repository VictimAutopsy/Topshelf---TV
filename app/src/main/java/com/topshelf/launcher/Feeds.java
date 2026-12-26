package com.topshelf.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rows for Movies & TV Shows from sources that stay current, answered in Cinemeta's own shape
 * ({"metas": [...]}) so the rows read them like any catalog:
 *  - "trakt:/movies/trending…" — Trakt's lists (trending is what people are watching right now; also
 *    popular, most anticipated, this weekend's box office, most watched this week). Needs only the
 *    Trakt app ID already set up for Trakt.
 *  - "tmdb:/movie/now_playing…" — TMDB's lists (in theaters, coming soon, airing today, on the air,
 *    and what's on each streaming service). Only with a TMDB key (Settings).
 * Each title keeps its IMDb id, so posters, details, trailers and streams work as for Cinemeta's.
 */
final class Feeds {
    private Feeds() { }

    /** how long a row's copy is good for: trending moves quickly, the rest less so */
    static long ttl(String url) {
        if (url.startsWith("ai:")) return 20 * 60000L;       // (the assistant keeps its own copy: asked again soon, answered at once)
        if (url.contains("/trending") || url.contains("airing_today")) return 3600000L;
        if (url.startsWith("trakt:") || url.startsWith("tmdb:")) return 6 * 3600000L;
        return 6 * 3600000L;
    }

    /** the list, as Cinemeta would give it; null if it couldn't be had */
    static String fetch(NativeHome h, String url, String type) throws Exception {
        if (url.startsWith("trakt:")) return trakt(h, url.substring(6), type);
        if (url.startsWith("tmdb:")) return tmdb(h, url.substring(5), type);
        if (url.startsWith("ai:")) return Assistant.tonight(h, type);
        byte[] d = HomeImages.http(url, null);
        if (d == null) return null;
        String body = new String(d, StandardCharsets.UTF_8);
        if (url.startsWith(NativeVod.CINEMETA) && url.endsWith(".json")) body = morePages(url, body);
        return body;
    }
    /* Cinemeta answers a page at a time (genre rows came back with a few dozen): the next pages are asked for
       ("…/genre=Action&skip=50.json") until the row has about 100 or there's no more (1.0.584, Chad: rows too short). */
    private static String morePages(String url, String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONArray all = o.optJSONArray("metas");
            if (all == null || all.length() < 10) return body;
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (int i = 0; i < all.length(); i++) { JSONObject m = all.optJSONObject(i); if (m != null) ids.add(m.optString("id")); }
            for (int pg = 0; pg < 3 && all.length() < 100; pg++) {
                String u = skipUrl(url, all.length());
                byte[] d = HomeImages.http(u, null);
                JSONArray more = d == null ? null : new JSONObject(new String(d, StandardCharsets.UTF_8)).optJSONArray("metas");
                int added = 0;
                if (more != null) for (int i = 0; i < more.length(); i++) { JSONObject m = more.optJSONObject(i); if (m != null && ids.add(m.optString("id"))) { all.put(m); added++; } }
                if (added == 0) break;
            }
            return o.toString();
        } catch (Throwable e) { return body; }
    }

    // ================================================================== Trakt

    static boolean traktOn(NativeHome h) { return h.act.trakt != null && h.act.trakt.hasApp(); }
    private static final Pattern YT = Pattern.compile("(?:v=|youtu\\.be/|/embed/)([A-Za-z0-9_-]{11})");

    private static String trakt(NativeHome h, String path, String type) throws Exception {
        Trakt t = h.act.trakt;
        String body = t == null ? null : t.pub(path + (path.contains("?") ? "&" : "?") + "extended=full");
        if (body == null) return null;
        JSONArray a = new JSONArray(body), metas = new JSONArray();
        String key = type.equals("series") ? "show" : "movie";
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null) continue;
            JSONObject o = traktMeta(x.optJSONObject(key) != null ? x.optJSONObject(key) : x, type);     // (popular lists come bare, the rest wrapped)
            if (o != null) metas.put(o);
        }
        return new JSONObject().put("metas", metas).toString();
    }
    /** one of Trakt's titles (with its full details) as Cinemeta would list it; null without an IMDb id */
    static JSONObject traktMeta(JSONObject m, String type) throws Exception {
            JSONObject ids = m.optJSONObject("ids");
            String im = ids == null ? "" : ids.optString("imdb");
            if (!im.startsWith("tt")) return null;
            JSONObject o = new JSONObject();
            o.put("id", im).put("type", type).put("name", m.optString("title"));
            o.put("poster", "https://images.metahub.space/poster/medium/" + im + "/img");
            o.put("background", "https://images.metahub.space/background/medium/" + im + "/img");
            o.put("logo", "https://images.metahub.space/logo/medium/" + im + "/img");
            if (m.optInt("year") > 0) o.put("releaseInfo", String.valueOf(m.optInt("year")));
            if (m.optDouble("rating", 0) > 0) o.put("imdbRating", String.format(Locale.US, "%.1f", m.optDouble("rating")));
            if (m.optInt("runtime") > 0) o.put("runtime", m.optInt("runtime") + " min");
            if (ids.optInt("tmdb") > 0) o.put("moviedb_id", String.valueOf(ids.optInt("tmdb")));
            o.put("description", m.optString("overview"));
            JSONArray gs = m.optJSONArray("genres"), g = new JSONArray();
            if (gs != null) for (int k = 0; k < gs.length(); k++) g.put(cap(gs.optString(k)));
            o.put("genres", g);
            Matcher ym = YT.matcher(m.optString("trailer"));
            if (ym.find()) o.put("trailers", new JSONArray().put(new JSONObject().put("source", ym.group(1)).put("type", "Trailer")));
            return o;
    }
    private static String cap(String s) {
        if (s.isEmpty()) return s;
        if (s.equals("science-fiction")) return "Sci-Fi";
        String[] w = s.split("-"); StringBuilder b = new StringBuilder();
        for (String x : w) { if (x.isEmpty()) continue; if (b.length() > 0) b.append(' '); b.append(Character.toUpperCase(x.charAt(0))).append(x.substring(1)); }
        return b.toString();
    }

    // ================================================================== TMDB

    static String tmdbKey(NativeHome h) { return h.S.optString("tmdbKey", "").trim(); }
    static boolean tmdbOn(NativeHome h) { return !tmdbKey(h).isEmpty(); }

    private static String tmdbGet(String key, String path) throws Exception {
        boolean bearer = key.startsWith("eyJ");      // (a "read access token" instead of an API key)
        String u = "https://api.themoviedb.org/3" + path + (bearer ? "" : (path.contains("?") ? "&" : "?") + "api_key=" + key);
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/json");
        if (bearer) c.setRequestProperty("Authorization", "Bearer " + key);
        try {
            if (c.getResponseCode() >= 400) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }
    /** a TMDB answer as it comes (null without a key, or on an error) */
    static String tmdbRaw(NativeHome h, String path) { String k = tmdbKey(h); if (k.isEmpty()) return null; try { return tmdbGet(k, path); } catch (Exception e) { return null; } }
    private static final Map<String, String> IMDB = new HashMap<>();      // "movie:123" → "tt…" (kept while TopShelf runs)
    private static final String[][] GENRES = {
        { "28", "Action" }, { "12", "Adventure" }, { "16", "Animation" }, { "35", "Comedy" }, { "80", "Crime" }, { "99", "Documentary" }, { "18", "Drama" },
        { "10751", "Family" }, { "14", "Fantasy" }, { "36", "History" }, { "27", "Horror" }, { "10402", "Music" }, { "9648", "Mystery" }, { "10749", "Romance" },
        { "878", "Sci-Fi" }, { "53", "Thriller" }, { "10752", "War" }, { "37", "Western" }, { "10759", "Action" }, { "10762", "Kids" }, { "10765", "Sci-Fi" },
        { "10764", "Reality" }, { "10766", "Soap" }, { "10767", "Talk" }, { "10768", "War" } };
    private static String genre(int id) { for (String[] g : GENRES) if (g[0].equals(String.valueOf(id))) return g[1]; return null; }

    /** how many TMDB pages (20 each) a row asks for: services and lists had a single page, and after the titles
        without an IMDb id were left out some rows had a dozen (1.0.584, Chad: "I barely get any results") */
    private static final int TMDB_PAGES = 4, TMDB_MAX = 80;

    private static String tmdb(NativeHome h, String path, String type) throws Exception { return tmdbRange(h, path, type, 1, TMDB_PAGES, null); }

    /* ---- "View all" (1.0.586): the next batch of a row, past what the row itself asked for. cursor: a TMDB or Trakt
       page number, or how many a catalog has given so far (Cinemeta's and addons' "skip"). Answers {body, next cursor
       ("-1": no more)}, or null when this row can't go further. */
    static boolean canPage(String url) { return url != null && !url.startsWith("ai:"); }
    static int startCursor(String url, int have) {
        if (url.startsWith("tmdb:")) return TMDB_PAGES + 1;
        if (url.startsWith("trakt:")) return 2;
        return have;
    }
    static String[] more(NativeHome h, String url, String type, int cursor) throws Exception {
        if (url.startsWith("tmdb:")) {
            int[] tot = new int[1];
            String b = tmdbRange(h, url.substring(5), type, cursor, cursor + 2, tot);
            if (b == null) return null;
            int next = cursor + 3;
            return new String[] { b, next > Math.min(tot[0], 500) ? "-1" : String.valueOf(next) };
        }
        if (url.startsWith("trakt:")) {
            String p = url.substring(6);
            String b = trakt(h, p + (p.contains("?") ? "&" : "?") + "page=" + cursor, type);
            return b == null ? null : new String[] { b, String.valueOf(cursor + 1) };
        }
        if (url.startsWith("ai:") || !url.endsWith(".json")) return null;
        byte[] d = HomeImages.http(skipUrl(url, cursor), null);
        if (d == null) return null;
        String body = new String(d, StandardCharsets.UTF_8);
        JSONArray a = new JSONObject(body).optJSONArray("metas");
        int n = a == null ? 0 : a.length();
        return new String[] { body, n == 0 ? "-1" : String.valueOf(cursor + n) };
    }
    /** a catalog's link asking for what comes after the first n ("…/top/skip=100.json", "…/genre=Action&skip=50.json") */
    private static String skipUrl(String url, int n) {
        String base = url.substring(0, url.length() - 5);
        return base + (base.lastIndexOf('/') < base.lastIndexOf('=') ? "&" : "/") + "skip=" + n + ".json";
    }

    /** TMDB pages from..to of a list, as one row (total[0]: how many pages TMDB has) */
    private static String tmdbRange(NativeHome h, String path, String type, final int from, int to, int[] total) throws Exception {
        final String key = tmdbKey(h);
        if (key.isEmpty()) return null;
        // a service named in the path ({svc3}): its numbers as TMDB has them now
        java.util.regex.Matcher sm = java.util.regex.Pattern.compile("\\{svc(\\d+)\\}").matcher(path);
        if (sm.find()) path = path.substring(0, sm.start()) + java.net.URLEncoder.encode(serviceIds(h, Integer.parseInt(sm.group(1))), "UTF-8") + path.substring(sm.end());
        // the pages, side by side
        final String[] pages = new String[Math.max(1, to - from + 1)];
        final String p0 = path;
        String first = tmdbGet(key, path + (path.contains("?") ? "&" : "?") + "page=" + from);
        if (first == null) return null;
        pages[0] = first;
        int all = Math.max(1, new JSONObject(first).optInt("total_pages", 1));
        if (total != null) total[0] = all;
        int last = Math.min(Math.min(to, all), 500);
        java.util.concurrent.ExecutorService ex = POOL;
        {
            List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
            for (int pg = from + 1; pg <= last; pg++) {
                final int n = pg;
                fs.add(ex.submit(new Runnable() { @Override public void run() {
                    try { pages[n - from] = tmdbGet(key, p0 + (p0.contains("?") ? "&" : "?") + "page=" + n); } catch (Throwable ignored) { }
                } }));
            }
            for (java.util.concurrent.Future<?> f : fs) try { f.get(); } catch (Throwable ignored) { }
            final String kind = type.equals("series") ? "tv" : "movie";
            List<JSONObject> rs = new ArrayList<>();
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (String pb : pages) {
                if (pb == null) continue;
                JSONArray a = new JSONObject(pb).optJSONArray("results");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject x = a.optJSONObject(i);
                    if (x != null && !x.optString("poster_path").isEmpty() && seen.add(x.optInt("id"))) rs.add(x);
                }
            }
            // the IMDb ids (what addons and the rest of TopShelf go by): one question per title, six at a time, remembered on disk
            loadImdb(h);
            fs.clear();
            for (final JSONObject x : rs) {
                final String ck = kind + ":" + x.optInt("id");
                synchronized (IMDB) { if (IMDB.containsKey(ck)) continue; }
                fs.add(ex.submit(new Runnable() { @Override public void run() {
                    String im;
                    try { String e = tmdbGet(key, "/" + ck.replace(':', '/') + "/external_ids"); im = e == null ? null : new JSONObject(e).optString("imdb_id"); } catch (Throwable t) { im = null; }
                    if (im != null) synchronized (IMDB) { IMDB.put(ck, im); imdbDirty = true; }
                } }));
            }
            for (java.util.concurrent.Future<?> f : fs) try { f.get(); } catch (Throwable ignored) { }
            saveImdb(h);
            JSONArray metas = new JSONArray();
            for (JSONObject x : rs) {
                if (metas.length() >= TMDB_MAX) break;
                int id = x.optInt("id");
                String im;
                synchronized (IMDB) { im = IMDB.get(kind + ":" + id); }
                if (im == null || !im.startsWith("tt")) continue;
                JSONObject o = new JSONObject();
                o.put("id", im).put("type", type).put("name", x.optString(kind.equals("tv") ? "name" : "title"));
                o.put("poster", "https://image.tmdb.org/t/p/w500" + x.optString("poster_path"));
                if (!x.optString("backdrop_path").isEmpty()) o.put("background", "https://image.tmdb.org/t/p/original" + x.optString("backdrop_path"));
                o.put("logo", "https://images.metahub.space/logo/medium/" + im + "/img");
                String date = x.optString(kind.equals("tv") ? "first_air_date" : "release_date");
                if (date.length() >= 4) o.put("releaseInfo", date.substring(0, 4));
                if (x.optDouble("vote_average", 0) > 0) o.put("imdbRating", String.format(Locale.US, "%.1f", x.optDouble("vote_average")));
                o.put("moviedb_id", String.valueOf(id));
                o.put("description", x.optString("overview"));
                JSONArray gi = x.optJSONArray("genre_ids"), g = new JSONArray();
                if (gi != null) for (int k = 0; k < gi.length(); k++) { String n = genre(gi.optInt(k)); if (n != null) g.put(n); }
                o.put("genres", g);
                metas.put(o);
            }
            return new JSONObject().put("metas", metas).toString();
        }
    }
    /** one small pool for every row's TMDB questions (eight services' rows load at once: TMDB answers about 40 a second) */
    private static final java.util.concurrent.ExecutorService POOL = java.util.concurrent.Executors.newFixedThreadPool(6, new java.util.concurrent.ThreadFactory() {
        @Override public Thread newThread(Runnable r) { Thread t = new Thread(r, "tmdb"); t.setDaemon(true); return t; } });
    // the TMDB → IMDb ids found, kept between starts (a row of 80 would otherwise ask 80 questions each time)
    private static volatile boolean imdbLoaded, imdbDirty;
    private static java.io.File imdbFile(NativeHome h) { return new java.io.File(h.act.getFilesDir(), "tmdb-imdb.json"); }
    private static void loadImdb(NativeHome h) {
        if (imdbLoaded) return;
        synchronized (IMDB) {
            if (imdbLoaded) return;
            imdbLoaded = true;
            try {
                java.io.File f = imdbFile(h);
                if (!f.exists()) return;
                byte[] b = new byte[(int) f.length()];
                java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f));
                try { in.readFully(b); } finally { in.close(); }
                JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8));
                for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); IMDB.put(k, o.optString(k)); }
            } catch (Throwable ignored) { }
        }
    }
    private static void saveImdb(NativeHome h) {
        String out;
        synchronized (IMDB) {
            if (!imdbDirty) return;
            imdbDirty = false;
            if (IMDB.size() > 20000) IMDB.clear();       // (kept from growing without end)
            out = new JSONObject(IMDB).toString();
        }
        try {
            java.io.File f = imdbFile(h), t = new java.io.File(f.getPath() + ".tmp");
            java.io.FileOutputStream o = new java.io.FileOutputStream(t);
            try { o.write(out.getBytes(StandardCharsets.UTF_8)); } finally { o.close(); }
            t.renameTo(f);
        } catch (Throwable ignored) { }
    }

    /* The streaming services, found by name in TMDB's list of services (their numbers change: Paramount+ is
       now "Paramount Plus Premium" and "Paramount Plus Essential", HBO Max became Max…). Every matching
       service counts for the row (TMDB takes "a|b" as either); the logo is the best-known one's. */
    static final String[][] SERVICES = {
        { "Netflix", "8", "netflix" }, { "Max", "1899", "max", "hbomax" }, { "Disney+", "337", "disneyplus" },
        { "Prime Video", "9", "amazonprimevideo", "primevideo" }, { "Apple TV+", "350", "appletvplus", "appletv" }, { "Hulu", "15", "hulu" },
        { "Paramount+", "531", "paramountplus" }, { "Peacock", "386", "peacock" } };
    private static volatile List<Object[]> provs;          // {id, normalised name, logo, display priority}
    private static String norm(String s) { return s.toLowerCase(Locale.US).replace("+", "plus").replaceAll("[^a-z0-9]", ""); }
    private static List<Object[]> providers(NativeHome h) {
        List<Object[]> l = provs;
        if (l != null) return l;
        String key = tmdbKey(h);
        if (key.isEmpty()) return new ArrayList<>();
        l = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (String kind : new String[] { "movie", "tv" }) {
            try {
                String b = tmdbGet(key, "/watch/providers/" + kind + "?watch_region=US");
                JSONArray rs = b == null ? null : new JSONObject(b).optJSONArray("results");
                if (rs != null) for (int i = 0; i < rs.length(); i++) {
                    JSONObject x = rs.optJSONObject(i);
                    if (x == null || !seen.add(x.optInt("provider_id"))) continue;
                    JSONObject dp = x.optJSONObject("display_priorities");
                    int pr = dp != null && dp.has("US") ? dp.optInt("US") : x.optInt("display_priority", 999);
                    l.add(new Object[] { x.optInt("provider_id"), norm(x.optString("provider_name")), x.optString("logo_path"), pr });
                }
            } catch (Throwable ignored) { }
        }
        if (!l.isEmpty()) provs = l;
        return l;
    }
    /** TMDB's services that are this one (by its place in SERVICES), best known first */
    private static List<Object[]> matches(NativeHome h, int idx) {
        List<Object[]> out = new ArrayList<>();
        if (idx < 0 || idx >= SERVICES.length) return out;
        for (Object[] p : providers(h)) {
            String n = (String) p[1];
            if (n.contains("channel") || n.contains("store")) continue;            // (the same service sold through Amazon, Roku…)
            for (int k = 2; k < SERVICES[idx].length; k++) if (n.equals(SERVICES[idx][k]) || n.startsWith(SERVICES[idx][k])) { out.add(p); break; }
        }
        // the number we know first (its logo is the service's own), then the rest, best known first
        final int def = Integer.parseInt(SERVICES[idx][1]);
        java.util.Collections.sort(out, new java.util.Comparator<Object[]>() { @Override public int compare(Object[] a, Object[] b) {
            if ((Integer) a[0] == def) return -1; if ((Integer) b[0] == def) return 1;
            return (Integer) a[3] - (Integer) b[3];
        } });
        return out;
    }
    static String serviceIds(NativeHome h, int idx) {
        StringBuilder b = new StringBuilder();
        for (Object[] p : matches(h, idx)) { if (b.length() > 0) b.append('|'); b.append(p[0]); }
        return b.length() > 0 ? b.toString() : SERVICES[idx][1];
    }
    /** a service's logo (TMDB's own picture of it); null without a key */
    static String providerLogo(NativeHome h, String idx) {
        int i; try { i = Integer.parseInt(idx); } catch (Exception e) { return null; }
        for (Object[] p : matches(h, i)) if (!((String) p[2]).isEmpty()) return "https://image.tmdb.org/t/p/w500" + p[2];
        return null;
    }
}
