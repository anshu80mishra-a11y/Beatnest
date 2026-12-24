package com.beatnest.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import java.util.List;

public final class BeatnestWidgetManager {

    private BeatnestWidgetManager() {
    }

    public static void updateAllWidgets(Context context) {
        Context appCtx = context.getApplicationContext();
        AppWidgetManager awm = AppWidgetManager.getInstance(appCtx);
        if (awm == null) return;

        BeatnestStateStore.WidgetState state = BeatnestStateStore.load(appCtx);

        int[] pillIds = awm.getAppWidgetIds(new ComponentName(appCtx, BeatnestPillWidgetProvider.class));
        if (pillIds != null && pillIds.length > 0) {
            updatePillWidgets(appCtx, awm, pillIds, state);
        }

        int[] cardIds = awm.getAppWidgetIds(new ComponentName(appCtx, BeatnestCardWidgetProvider.class));
        if (cardIds != null && cardIds.length > 0) {
            updateCardWidgets(appCtx, awm, cardIds, state);
        }

        int[] tileIds = awm.getAppWidgetIds(new ComponentName(appCtx, BeatnestTileWidgetProvider.class));
        if (tileIds != null && tileIds.length > 0) {
            updateTileWidgets(appCtx, awm, tileIds, state);
        }

        int[] hubIds = awm.getAppWidgetIds(new ComponentName(appCtx, BeatnestHubWidgetProvider.class));
        if (hubIds != null && hubIds.length > 0) {
            updateHubWidgets(appCtx, awm, hubIds, state);
        }
    }

    public static void updatePillWidgets(Context ctx, AppWidgetManager awm, int[] appWidgetIds, BeatnestStateStore.WidgetState state) {
        boolean isLight = BeatnestStateStore.resolveIsLight(ctx, state.theme);
        int textPrimary = isLight ? 0xFF121426 : 0xFFF3F5FF;
        int textMuted = isLight ? 0xFF5B607A : 0xFFB0B8D8;
        int iconTint = isLight ? 0xFF121426 : 0xFFFFFFFF;

        Bitmap aura = WidgetArtCache.getGlassAura(ctx, state.artUrl, state.accent, "pill", isLight);
        Bitmap art = WidgetArtCache.getRoundedArt(ctx, state.artUrl, 132, 34);

        for (int widgetId : appWidgetIds) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_pill);

            rv.setInt(R.id.w_container, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_glass_pill_light : R.drawable.bg_widget_glass_pill_dark);
            rv.setInt(R.id.w_dock, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_inner_dock_light : R.drawable.bg_widget_inner_dock_dark);
            if (aura != null) rv.setImageViewBitmap(R.id.w_aura_bg, aura);

            if (art != null) {
                rv.setImageViewBitmap(R.id.w_art, art);
            } else {
                rv.setImageViewResource(R.id.w_art, R.drawable.bg_widget_cover_placeholder);
            }

            rv.setTextViewText(R.id.w_title, state.title);
            rv.setTextViewText(R.id.w_artist, state.artist + (state.offline ? " · Offline" : ""));
            rv.setTextColor(R.id.w_title, textPrimary);
            rv.setTextColor(R.id.w_artist, textMuted);

            applyAccentProgress(rv, state);
            applyPlayOrb(rv, state);

            rv.setInt(R.id.w_prev, "setColorFilter", iconTint);
            rv.setInt(R.id.w_next, "setColorFilter", iconTint);

            PendingIntent openNp = buildOpenIntent(ctx, "np", 100);
            rv.setOnClickPendingIntent(R.id.w_art, openNp);
            rv.setOnClickPendingIntent(R.id.w_meta_area, openNp);
            rv.setOnClickPendingIntent(R.id.w_prev, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_PREV, null, null, 203));
            rv.setOnClickPendingIntent(R.id.w_play, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_PLAY, null, null, 201));
            rv.setOnClickPendingIntent(R.id.w_next, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_NEXT, null, null, 202));

            awm.updateAppWidget(widgetId, rv);
        }
    }

    public static void updateCardWidgets(Context ctx, AppWidgetManager awm, int[] appWidgetIds, BeatnestStateStore.WidgetState state) {
        boolean isLight = BeatnestStateStore.resolveIsLight(ctx, state.theme);
        int textPrimary = isLight ? 0xFF121426 : 0xFFF3F5FF;
        int textMuted = isLight ? 0xFF5B607A : 0xFFB0B8D8;
        int iconTint = isLight ? 0xFF121426 : 0xFFFFFFFF;
        int badgeText = isLight ? 0xFF28304D : 0xFFD6DDF8;
        int accentColor = WidgetArtCache.accentPrimary(state.accent);

        Bitmap aura = WidgetArtCache.getGlassAura(ctx, state.artUrl, state.accent, "card", isLight);
        Bitmap art = WidgetArtCache.getRoundedArt(ctx, state.artUrl, 168, 42);

        String badge = state.playing
                ? (state.offline ? "● OFFLINE PLAYING" : "● NOW PLAYING")
                : (state.offline ? "OFFLINE READY" : "BEATNEST • GLASS");

        for (int widgetId : appWidgetIds) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_spotify_card);

            rv.setInt(R.id.w_container, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_glass_light : R.drawable.bg_widget_glass_dark);
            rv.setInt(R.id.w_dock, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_inner_dock_light : R.drawable.bg_widget_inner_dock_dark);
            rv.setInt(R.id.w_like, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_inner_dock_light : R.drawable.bg_widget_inner_dock_dark);
            rv.setInt(R.id.w_badge, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_badge_light : R.drawable.bg_widget_badge_dark);

            if (aura != null) rv.setImageViewBitmap(R.id.w_aura_bg, aura);
            if (art != null) {
                rv.setImageViewBitmap(R.id.w_art, art);
            } else {
                rv.setImageViewResource(R.id.w_art, R.drawable.bg_widget_cover_placeholder);
            }

            rv.setTextViewText(R.id.w_badge, badge);
            rv.setTextColor(R.id.w_badge, state.playing ? accentColor : badgeText);
            rv.setTextViewText(R.id.w_title, state.title);
            rv.setTextViewText(R.id.w_artist, state.artist);
            rv.setTextColor(R.id.w_title, textPrimary);
            rv.setTextColor(R.id.w_artist, textMuted);

            rv.setTextViewText(R.id.w_time_cur, BeatnestStateStore.formatTime(state.progressMs));
            rv.setTextViewText(R.id.w_time_dur, BeatnestStateStore.formatTime(state.durationMs));
            rv.setTextColor(R.id.w_time_cur, textMuted);
            rv.setTextColor(R.id.w_time_dur, textMuted);

            applyAccentProgress(rv, state);
            applyPlayOrb(rv, state);

            rv.setImageViewResource(R.id.w_like, state.liked ? R.drawable.ic_w_heart_filled : R.drawable.ic_w_heart_outline);
            rv.setInt(R.id.w_like, "setColorFilter", state.liked ? 0xFFFF3B7F : iconTint);
            rv.setInt(R.id.w_shuffle, "setColorFilter", state.shuffle ? accentColor : textMuted);
            rv.setInt(R.id.w_prev, "setColorFilter", iconTint);
            rv.setInt(R.id.w_next, "setColorFilter", iconTint);
            rv.setInt(R.id.w_search, "setColorFilter", iconTint);

            PendingIntent openNp = buildOpenIntent(ctx, "np", 100);
            PendingIntent openSearch = buildOpenIntent(ctx, "search", 101);
            rv.setOnClickPendingIntent(R.id.w_art, openNp);
            rv.setOnClickPendingIntent(R.id.w_meta_area, openNp);
            rv.setOnClickPendingIntent(R.id.w_like, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_LIKE, null, null, 204));
            rv.setOnClickPendingIntent(R.id.w_shuffle, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_SHUFFLE, null, null, 205));
            rv.setOnClickPendingIntent(R.id.w_prev, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_PREV, null, null, 203));
            rv.setOnClickPendingIntent(R.id.w_play, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_PLAY, null, null, 201));
            rv.setOnClickPendingIntent(R.id.w_next, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_NEXT, null, null, 202));
            rv.setOnClickPendingIntent(R.id.w_search, openSearch);

            awm.updateAppWidget(widgetId, rv);
        }
    }

    public static void updateTileWidgets(Context ctx, AppWidgetManager awm, int[] appWidgetIds, BeatnestStateStore.WidgetState state) {
        boolean isLight = BeatnestStateStore.resolveIsLight(ctx, state.theme);
        int textPrimary = isLight ? 0xFF121426 : 0xFFF3F5FF;
        int textMuted = isLight ? 0xFF5B607A : 0xFFB0B8D8;
        int iconTint = isLight ? 0xFF121426 : 0xFFFFFFFF;

        Bitmap aura = WidgetArtCache.getGlassAura(ctx, state.artUrl, state.accent, "tile", isLight);
        Bitmap art = WidgetArtCache.getRoundedArt(ctx, state.artUrl, 132, 34);

        for (int widgetId : appWidgetIds) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_glass_tile);

            rv.setInt(R.id.w_container, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_glass_light : R.drawable.bg_widget_glass_dark);
            rv.setInt(R.id.w_dock, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_inner_dock_light : R.drawable.bg_widget_inner_dock_dark);
            rv.setInt(R.id.w_like, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_inner_dock_light : R.drawable.bg_widget_inner_dock_dark);

            if (aura != null) rv.setImageViewBitmap(R.id.w_aura_bg, aura);
            if (art != null) {
                rv.setImageViewBitmap(R.id.w_art, art);
            } else {
                rv.setImageViewResource(R.id.w_art, R.drawable.bg_widget_cover_placeholder);
            }

            rv.setTextViewText(R.id.w_title, state.title);
            rv.setTextViewText(R.id.w_artist, state.artist);
            rv.setTextColor(R.id.w_title, textPrimary);
            rv.setTextColor(R.id.w_artist, textMuted);

            applyAccentProgress(rv, state);
            applyPlayOrb(rv, state);

            rv.setImageViewResource(R.id.w_like, state.liked ? R.drawable.ic_w_heart_filled : R.drawable.ic_w_heart_outline);
            rv.setInt(R.id.w_like, "setColorFilter", state.liked ? 0xFFFF3B7F : iconTint);
            rv.setInt(R.id.w_prev, "setColorFilter", iconTint);
            rv.setInt(R.id.w_next, "setColorFilter", iconTint);

            PendingIntent openNp = buildOpenIntent(ctx, "np", 100);
            rv.setOnClickPendingIntent(R.id.w_art, openNp);
            rv.setOnClickPendingIntent(R.id.w_meta_area, openNp);
            rv.setOnClickPendingIntent(R.id.w_like, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_LIKE, null, null, 204));
            rv.setOnClickPendingIntent(R.id.w_prev, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_PREV, null, null, 203));
            rv.setOnClickPendingIntent(R.id.w_play, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_PLAY, null, null, 201));
            rv.setOnClickPendingIntent(R.id.w_next, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_NEXT, null, null, 202));

            awm.updateAppWidget(widgetId, rv);
        }
    }

    public static void updateHubWidgets(Context ctx, AppWidgetManager awm, int[] appWidgetIds, BeatnestStateStore.WidgetState state) {
        boolean isLight = BeatnestStateStore.resolveIsLight(ctx, state.theme);
        int textPrimary = isLight ? 0xFF121426 : 0xFFF3F5FF;
        int textMuted = isLight ? 0xFF5B607A : 0xFFB0B8D8;
        int iconTint = isLight ? 0xFF121426 : 0xFFFFFFFF;

        Bitmap aura = WidgetArtCache.getGlassAura(ctx, state.artUrl, state.accent, "card", isLight);
        Bitmap art = WidgetArtCache.getRoundedArt(ctx, state.artUrl, 108, 28);

        List<BeatnestStateStore.QuickTrack> slots = state.quickTracks;
        int[] slotContainers = {R.id.w_slot_0, R.id.w_slot_1, R.id.w_slot_2, R.id.w_slot_3};
        int[] slotImgs = {R.id.w_slot_0_img, R.id.w_slot_1_img, R.id.w_slot_2_img, R.id.w_slot_3_img};
        int[] slotTitles = {R.id.w_slot_0_title, R.id.w_slot_1_title, R.id.w_slot_2_title, R.id.w_slot_3_title};

        Bitmap[] slotBitmaps = new Bitmap[4];
        for (int i = 0; i < 4 && i < slots.size(); i++) {
            slotBitmaps[i] = WidgetArtCache.getRoundedArt(ctx, slots.get(i).artUrl, 108, 28);
        }

        for (int widgetId : appWidgetIds) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_hub);

            rv.setInt(R.id.w_container, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_glass_light : R.drawable.bg_widget_glass_dark);
            rv.setInt(R.id.w_dock, "setBackgroundResource",
                    isLight ? R.drawable.bg_widget_inner_dock_light : R.drawable.bg_widget_inner_dock_dark);

            if (aura != null) rv.setImageViewBitmap(R.id.w_aura_bg, aura);
            if (art != null) {
                rv.setImageViewBitmap(R.id.w_art, art);
            } else {
                rv.setImageViewResource(R.id.w_art, R.drawable.bg_widget_cover_placeholder);
            }

            rv.setTextViewText(R.id.w_title, state.title);
            rv.setTextViewText(R.id.w_artist, state.artist);
            rv.setTextColor(R.id.w_title, textPrimary);
            rv.setTextColor(R.id.w_artist, textMuted);
            rv.setTextColor(R.id.w_hub_label, textMuted);

            applyPlayOrb(rv, state);
            rv.setInt(R.id.w_next, "setColorFilter", iconTint);
            rv.setInt(R.id.w_search, "setColorFilter", iconTint);

            PendingIntent openNp = buildOpenIntent(ctx, "np", 100);
            PendingIntent openSearch = buildOpenIntent(ctx, "search", 101);
            rv.setOnClickPendingIntent(R.id.w_art, openNp);
            rv.setOnClickPendingIntent(R.id.w_meta_area, openNp);
            rv.setOnClickPendingIntent(R.id.w_play, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_TOGGLE_PLAY, null, null, 201));
            rv.setOnClickPendingIntent(R.id.w_next, buildActionIntent(ctx, BeatnestActionReceiver.ACTION_NEXT, null, null, 202));
            rv.setOnClickPendingIntent(R.id.w_search, openSearch);

            for (int i = 0; i < 4; i++) {
                rv.setInt(slotContainers[i], "setBackgroundResource",
                        isLight ? R.drawable.bg_widget_mini_tile_light : R.drawable.bg_widget_mini_tile_dark);
                if (i < slots.size()) {
                    BeatnestStateStore.QuickTrack qt = slots.get(i);
                    rv.setViewVisibility(slotContainers[i], View.VISIBLE);
                    rv.setTextViewText(slotTitles[i], qt.title);
                    rv.setTextColor(slotTitles[i], textPrimary);
                    if (slotBitmaps[i] != null) {
                        rv.setImageViewBitmap(slotImgs[i], slotBitmaps[i]);
                    } else {
                        rv.setImageViewResource(slotImgs[i], R.drawable.bg_widget_cover_placeholder);
                    }
                    rv.setOnClickPendingIntent(slotContainers[i],
                            buildActionIntent(ctx, BeatnestActionReceiver.ACTION_PLAY_TRACK, qt.id, qt.ctx, 300 + i));
                } else {
                    rv.setViewVisibility(slotContainers[i], View.INVISIBLE);
                }
            }

            awm.updateAppWidget(widgetId, rv);
        }
    }

    public static boolean canPinWidgets(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        AppWidgetManager awm = AppWidgetManager.getInstance(ctx);
        return awm != null && awm.isRequestPinAppWidgetSupported();
    }

    public static boolean pinWidget(Context ctx, String type) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        AppWidgetManager awm = AppWidgetManager.getInstance(ctx);
        if (awm == null || !awm.isRequestPinAppWidgetSupported()) return false;

        Class<?> cls;
        if ("pill".equals(type)) cls = BeatnestPillWidgetProvider.class;
        else if ("tile".equals(type)) cls = BeatnestTileWidgetProvider.class;
        else if ("hub".equals(type)) cls = BeatnestHubWidgetProvider.class;
        else cls = BeatnestCardWidgetProvider.class;

        ComponentName provider = new ComponentName(ctx, cls);
        return awm.requestPinAppWidget(provider, null, null);
    }

    private static void applyPlayOrb(RemoteViews rv, BeatnestStateStore.WidgetState state) {
        int bgRes;
        if ("green".equals(state.accent)) bgRes = R.drawable.bg_widget_play_green;
        else if ("violet".equals(state.accent)) bgRes = R.drawable.bg_widget_play_violet;
        else if ("rose".equals(state.accent)) bgRes = R.drawable.bg_widget_play_rose;
        else bgRes = R.drawable.bg_widget_play_blue;

        rv.setInt(R.id.w_play, "setBackgroundResource", bgRes);
        rv.setImageViewResource(R.id.w_play, state.playing ? R.drawable.ic_w_pause : R.drawable.ic_w_play);
        rv.setInt(R.id.w_play, "setColorFilter", 0xFFFFFFFF);
    }

    private static void applyAccentProgress(RemoteViews rv, BeatnestStateStore.WidgetState state) {
        int progress = 0;
        if (state.durationMs > 0L) {
            progress = (int) Math.max(0L, Math.min(1000L, (state.progressMs * 1000L) / state.durationMs));
        }
        String accent = state.accent;
        int activeId = "green".equals(accent) ? R.id.w_prog_green
                : "violet".equals(accent) ? R.id.w_prog_violet
                : "rose".equals(accent) ? R.id.w_prog_rose
                : R.id.w_prog_blue;

        int[] all = {R.id.w_prog_blue, R.id.w_prog_green, R.id.w_prog_violet, R.id.w_prog_rose};
        for (int id : all) {
            rv.setViewVisibility(id, id == activeId ? View.VISIBLE : View.GONE);
        }
        rv.setProgressBar(activeId, 1000, progress, false);
    }

    private static PendingIntent buildActionIntent(Context ctx, String action, String trackId, String ctxName, int requestCode) {
        Intent i = new Intent(ctx, BeatnestActionReceiver.class);
        i.setAction(action);
        i.setData(Uri.parse("beatnest://action/" + action + "/" + requestCode));
        if (trackId != null) i.putExtra(BeatnestActionReceiver.EXTRA_TRACK_ID, trackId);
        if (ctxName != null) i.putExtra(BeatnestActionReceiver.EXTRA_CTX, ctxName);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, requestCode, i, flags);
    }

    private static PendingIntent buildOpenIntent(Context ctx, String target, int requestCode) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setAction(Intent.ACTION_VIEW);
        i.setData(Uri.parse("beatnest://open/" + target));
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra(MainActivity.EXTRA_OPEN_TARGET, target);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(ctx, requestCode, i, flags);
    }
}
