package com.beatnest.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BeatnestStateStore {

    private static final String PREFS = "beatnest_widget_prefs";

    private static final String KEY_TRACK_ID = "track_id";
    private static final String KEY_TITLE = "title";
    private static final String KEY_ARTIST = "artist";
    private static final String KEY_ART_URL = "art_url";
    private static final String KEY_PLAYING = "playing";
    private static final String KEY_LIKED = "liked";
    private static final String KEY_OFFLINE = "offline";
    private static final String KEY_SHUFFLE = "shuffle";
    private static final String KEY_PROGRESS_MS = "progress_ms";
    private static final String KEY_DURATION_MS = "duration_ms";
    private static final String KEY_THEME = "theme";
    private static final String KEY_ACCENT = "accent";
    private static final String KEY_QUICK_JSON = "quick_json";

    private static final String KEY_PENDING_ACTION = "pending_action";
    private static final String KEY_PENDING_TRACK_ID = "pending_track_id";
    private static final String KEY_PENDING_CTX = "pending_ctx";
    private static final String KEY_PENDING_TS = "pending_ts";

    public static final class QuickTrack {
        public final String id;
        public final String title;
        public final String artist;
        public final String artUrl;
        public final String ctx;

        public QuickTrack(String id, String title, String artist, String artUrl, String ctx) {
            this.id = id;
            this.title = title;
            this.artist = artist;
            this.artUrl = artUrl;
            this.ctx = ctx;
        }
    }

    public static final class WidgetState {
        public String trackId = "st-kesariya";
        public String title = "Kesariya";
        public String artist = "Arijit Singh, Pritam";
        public String artUrl = "https://i.ytimg.com/vi/BddP6PYo2gs/hqdefault.jpg";
        public boolean playing = false;
        public boolean liked = false;
        public boolean offline = false;
        public boolean shuffle = false;
        public long progressMs = 0L;
        public long durationMs = 268000L;
        public String theme = "auto";
        public String accent = "blue";
        public List<QuickTrack> quickTracks = new ArrayList<>();
    }

    public static final class PendingCommand {
        public final String action;
        public final String trackId;
        public final String ctx;

        public PendingCommand(String action, String trackId, String ctx) {
            this.action = action;
            this.trackId = trackId;
            this.ctx = ctx;
        }
    }

    private BeatnestStateStore() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static WidgetState load(Context ctx) {
        SharedPreferences p = prefs(ctx);
        WidgetState s = new WidgetState();
        s.trackId = nonEmpty(p.getString(KEY_TRACK_ID, null), "st-kesariya");
        s.title = nonEmpty(p.getString(KEY_TITLE, null), "Kesariya");
        s.artist = nonEmpty(p.getString(KEY_ARTIST, null), "Arijit Singh, Pritam");
        s.artUrl = p.getString(KEY_ART_URL, "https://i.ytimg.com/vi/BddP6PYo2gs/hqdefault.jpg");
        s.playing = p.getBoolean(KEY_PLAYING, false);
        s.liked = p.getBoolean(KEY_LIKED, false);
        s.offline = p.getBoolean(KEY_OFFLINE, false);
        s.shuffle = p.getBoolean(KEY_SHUFFLE, false);
        s.progressMs = Math.max(0L, p.getLong(KEY_PROGRESS_MS, 0L));
        s.durationMs = Math.max(0L, p.getLong(KEY_DURATION_MS, 268000L));
        s.theme = normalizeTheme(p.getString(KEY_THEME, "auto"));
        s.accent = normalizeAccent(p.getString(KEY_ACCENT, "blue"));
        s.quickTracks = parseQuickTracks(p.getString(KEY_QUICK_JSON, ""));
        return s;
    }

    public static WidgetState saveFromJson(Context ctx, String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return load(ctx);
        }
        try {
            JSONObject j = new JSONObject(jsonStr);
            SharedPreferences.Editor e = prefs(ctx).edit();
            if (j.has("id")) e.putString(KEY_TRACK_ID, j.optString("id", ""));
            if (j.has("title")) {
                String t = j.optString("title", "");
                if (!t.trim().isEmpty()) e.putString(KEY_TITLE, t.trim());
            }
            if (j.has("artist")) {
                String a = j.optString("artist", "");
                if (!a.trim().isEmpty()) e.putString(KEY_ARTIST, a.trim());
            }
            if (j.has("artUrl")) e.putString(KEY_ART_URL, j.optString("artUrl", ""));
            if (j.has("playing")) e.putBoolean(KEY_PLAYING, j.optBoolean("playing", false));
            if (j.has("liked")) e.putBoolean(KEY_LIKED, j.optBoolean("liked", false));
            if (j.has("offline")) e.putBoolean(KEY_OFFLINE, j.optBoolean("offline", false));
            if (j.has("shuffle")) e.putBoolean(KEY_SHUFFLE, j.optBoolean("shuffle", false));
            if (j.has("progressMs")) e.putLong(KEY_PROGRESS_MS, Math.max(0L, j.optLong("progressMs", 0L)));
            if (j.has("durationMs")) e.putLong(KEY_DURATION_MS, Math.max(0L, j.optLong("durationMs", 0L)));
            if (j.has("theme")) e.putString(KEY_THEME, normalizeTheme(j.optString("theme", "auto")));
            if (j.has("accent")) e.putString(KEY_ACCENT, normalizeAccent(j.optString("accent", "blue")));
            if (j.has("quickTracks")) {
                JSONArray arr = j.optJSONArray("quickTracks");
                if (arr != null) {
                    e.putString(KEY_QUICK_JSON, arr.toString());
                }
            }
            e.apply();
        } catch (Exception ignored) {
        }
        return load(ctx);
    }

    public static void updateBasicPlayback(Context ctx, boolean playing, String title, String artist) {
        SharedPreferences.Editor e = prefs(ctx).edit();
        e.putBoolean(KEY_PLAYING, playing);
        if (title != null && !title.trim().isEmpty()) {
            e.putString(KEY_TITLE, title.trim());
        }
        if (artist != null && !artist.trim().isEmpty()) {
            e.putString(KEY_ARTIST, artist.trim());
        }
        e.apply();
    }

    public static void savePendingCommand(Context ctx, String action, String trackId, String ctxName) {
        prefs(ctx).edit()
                .putString(KEY_PENDING_ACTION, action != null ? action : "")
                .putString(KEY_PENDING_TRACK_ID, trackId != null ? trackId : "")
                .putString(KEY_PENDING_CTX, ctxName != null ? ctxName : "starter")
                .putLong(KEY_PENDING_TS, System.currentTimeMillis())
                .apply();
    }

    public static PendingCommand consumePendingCommand(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String act = p.getString(KEY_PENDING_ACTION, "");
        long ts = p.getLong(KEY_PENDING_TS, 0L);
        String tid = p.getString(KEY_PENDING_TRACK_ID, "");
        String c = p.getString(KEY_PENDING_CTX, "starter");
        if (act == null || act.isEmpty()) {
            return null;
        }
        p.edit()
                .remove(KEY_PENDING_ACTION)
                .remove(KEY_PENDING_TRACK_ID)
                .remove(KEY_PENDING_CTX)
                .remove(KEY_PENDING_TS)
                .apply();
        if (System.currentTimeMillis() - ts > 20_000L) {
            return null;
        }
        return new PendingCommand(act, tid, c);
    }

    public static boolean resolveIsLight(Context ctx, String theme) {
        if ("light".equals(theme)) {
            return true;
        }
        if ("dark".equals(theme) || "amoled".equals(theme)) {
            return false;
        }
        int nightMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightMode == Configuration.UI_MODE_NIGHT_NO;
    }

    public static String formatTime(long ms) {
        if (ms <= 0L) return "0:00";
        long sec = ms / 1000L;
        long m = sec / 60L;
        long s = sec % 60L;
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    private static List<QuickTrack> parseQuickTracks(String json) {
        List<QuickTrack> list = new ArrayList<>();
        if (json != null && !json.trim().isEmpty()) {
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length() && list.size() < 4; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "");
                    String title = o.optString("title", "");
                    if (id.isEmpty() || title.isEmpty()) continue;
                    list.add(new QuickTrack(
                            id,
                            title,
                            o.optString("artist", "BEATNEST"),
                            o.optString("artUrl", ""),
                            o.optString("ctx", "starter")
                    ));
                }
            } catch (Exception ignored) {
            }
        }
        List<QuickTrack> defaults = defaultQuickTracks();
        for (QuickTrack def : defaults) {
            if (list.size() >= 4) break;
            boolean exists = false;
            for (QuickTrack cur : list) {
                if (cur.id.equals(def.id)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                list.add(def);
            }
        }
        return list;
    }

    private static List<QuickTrack> defaultQuickTracks() {
        List<QuickTrack> out = new ArrayList<>(4);
        out.add(new QuickTrack("st-kesariya", "Kesariya", "Arijit Singh", "https://i.ytimg.com/vi/BddP6PYo2gs/hqdefault.jpg", "starter"));
        out.add(new QuickTrack("st-apnabanale", "Apna Bana Le", "Arijit Singh", "https://i.ytimg.com/vi/ElZfdU54Cp8/hqdefault.jpg", "starter"));
        out.add(new QuickTrack("st-excuses", "Excuses", "AP Dhillon", "https://i.ytimg.com/vi/vX2cDW8LUWk/hqdefault.jpg", "starter"));
        out.add(new QuickTrack("st-lover", "Lover", "Diljit Dosanjh", "https://i.ytimg.com/vi/mH_LFkWxpI0/hqdefault.jpg", "starter"));
        return out;
    }

    private static String normalizeTheme(String t) {
        if ("light".equals(t) || "dark".equals(t) || "amoled".equals(t)) return t;
        return "auto";
    }

    private static String normalizeAccent(String a) {
        if ("green".equals(a) || "violet".equals(a) || "rose".equals(a)) return a;
        return "blue";
    }

    private static String nonEmpty(String s, String fallback) {
        return (s != null && !s.trim().isEmpty()) ? s.trim() : fallback;
    }
}
