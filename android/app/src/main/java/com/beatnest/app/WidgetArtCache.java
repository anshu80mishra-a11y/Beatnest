package com.beatnest.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WidgetArtCache {

    private static final int MAX_CACHE_BYTES = 6 * 1024 * 1024;
    private static final LruCache<String, Bitmap> RAW_CACHE = new LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? value.getAllocationByteCount() : 0;
        }
    };
    private static final LruCache<String, Bitmap> RENDERED_CACHE = new LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? value.getAllocationByteCount() : 0;
        }
    };
    private static final Set<String> IN_FLIGHT = new HashSet<>();
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WidgetArtCache() {
    }

    public static Bitmap getRoundedArt(Context ctx, String url, int sizePx, int radiusPx) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        String cleanUrl = url.trim();
        String cacheKey = "art:" + sizePx + ":" + radiusPx + ":" + cleanUrl;
        Bitmap cached = RENDERED_CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        Bitmap raw = RAW_CACHE.get(cleanUrl);
        if (raw != null && !raw.isRecycled()) {
            Bitmap rounded = makeRoundedCenterCrop(raw, sizePx, sizePx, radiusPx);
            RENDERED_CACHE.put(cacheKey, rounded);
            return rounded;
        }
        scheduleFetch(ctx.getApplicationContext(), cleanUrl);
        return null;
    }

    public static Bitmap getNotificationArt(Context ctx, String url) {
        return getRoundedArt(ctx, url, 192, 24);
    }

    public static Bitmap getGlassAura(Context ctx, String url, String accent, String shapeType, boolean isLight) {
        String cleanUrl = url != null ? url.trim() : "";
        String key = "aura:" + shapeType + ":" + accent + ":" + (isLight ? "L" : "D") + ":" + cleanUrl;
        Bitmap cached = RENDERED_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }

        int w;
        int h;
        float radius;
        if ("pill".equals(shapeType)) {
            w = 160;
            h = 44;
            radius = 22f;
        } else if ("tile".equals(shapeType)) {
            w = 96;
            h = 96;
            radius = 19f;
        } else {
            w = 160;
            h = 88;
            radius = 17f;
        }

        Bitmap raw = !cleanUrl.isEmpty() ? RAW_CACHE.get(cleanUrl) : null;
        if (raw == null && !cleanUrl.isEmpty()) {
            scheduleFetch(ctx.getApplicationContext(), cleanUrl);
        }

        Bitmap aura = buildGlassAuraBitmap(raw, w, h, radius, accent, isLight);
        RENDERED_CACHE.put(key, aura);
        return aura;
    }

    private static void scheduleFetch(Context appCtx, String cleanUrl) {
        synchronized (IN_FLIGHT) {
            if (!IN_FLIGHT.add(cleanUrl)) {
                return;
            }
        }
        EXECUTOR.execute(() -> {
            Bitmap bmp = null;
            HttpURLConnection conn = null;
            try {
                URL u = new URL(cleanUrl);
                conn = (HttpURLConnection) u.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(6000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "BEATNEST-Android/7.7");
                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    try (InputStream is = conn.getInputStream()) {
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int read;
                        int total = 0;
                        while ((read = is.read(buf)) != -1) {
                            total += read;
                            if (total > 2 * 1024 * 1024) break;
                            bos.write(buf, 0, read);
                        }
                        byte[] bytes = bos.toByteArray();
                        BitmapFactory.Options bounds = new BitmapFactory.Options();
                        bounds.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                        int sample = 1;
                        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
                        while (maxDim / sample > 360) {
                            sample *= 2;
                        }
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inSampleSize = sample;
                        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                        bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }

            if (bmp != null) {
                RAW_CACHE.put(cleanUrl, bmp);
                MAIN.post(() -> {
                    BeatnestWidgetManager.updateAllWidgets(appCtx);
                    PlaybackService.refreshFromState(appCtx);
                });
            }
            synchronized (IN_FLIGHT) {
                IN_FLIGHT.remove(cleanUrl);
            }
        });
    }

    private static Bitmap makeRoundedCenterCrop(Bitmap src, int outW, int outH, int radiusPx) {
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        RectF dst = new RectF(0, 0, outW, outH);
        c.drawRoundRect(dst, radiusPx, radiusPx, p);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));

        int sw = src.getWidth();
        int sh = src.getHeight();
        int crop = Math.min(sw, sh);
        int left = (sw - crop) / 2;
        int top = (sh - crop) / 2;
        Rect srcRect = new Rect(left, top, left + crop, top + crop);
        c.drawBitmap(src, srcRect, dst, p);
        return out;
    }

    private static Bitmap buildGlassAuraBitmap(Bitmap src, int outW, int outH, float radius, String accent, boolean isLight) {
        Bitmap small;
        if (src != null && !src.isRecycled()) {
            Bitmap tiny = Bitmap.createScaledBitmap(src, 36, 24, true);
            small = boxBlur(tiny, 3);
            if (tiny != small) tiny.recycle();
        } else {
            small = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(small);
            int c1 = accentPrimary(accent);
            int c2 = accentSecondary(accent);
            Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
            gp.setShader(new LinearGradient(0, 0, 48, 32, c1, c2, Shader.TileMode.CLAMP));
            sc.drawRect(0, 0, 48, 32, gp);
        }

        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        RectF dst = new RectF(0, 0, outW, outH);
        c.drawRoundRect(dst, radius, radius, p);

        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        p.setAlpha(isLight ? 155 : 220);
        c.drawBitmap(small, new Rect(0, 0, small.getWidth(), small.getHeight()), dst, p);
        if (!small.isRecycled()) small.recycle();
        return out;
    }

    private static Bitmap boxBlur(Bitmap src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] pix = new int[w * h];
        int[] tmp = new int[w * h];
        src.getPixels(pix, 0, w, 0, 0, w, h);

        int div = radius * 2 + 1;
        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < h; y++) {
                int rSum = 0, gSum = 0, bSum = 0;
                for (int i = -radius; i <= radius; i++) {
                    int x = Math.max(0, Math.min(w - 1, i));
                    int px = pix[y * w + x];
                    rSum += Color.red(px);
                    gSum += Color.green(px);
                    bSum += Color.blue(px);
                }
                for (int x = 0; x < w; x++) {
                    tmp[y * w + x] = Color.argb(255, rSum / div, gSum / div, bSum / div);
                    int nextX = Math.min(w - 1, x + radius + 1);
                    int prevX = Math.max(0, x - radius);
                    int nextPx = pix[y * w + nextX];
                    int prevPx = pix[y * w + prevX];
                    rSum += Color.red(nextPx) - Color.red(prevPx);
                    gSum += Color.green(nextPx) - Color.green(prevPx);
                    bSum += Color.blue(nextPx) - Color.blue(prevPx);
                }
            }
            for (int x = 0; x < w; x++) {
                int rSum = 0, gSum = 0, bSum = 0;
                for (int i = -radius; i <= radius; i++) {
                    int y = Math.max(0, Math.min(h - 1, i));
                    int px = tmp[y * w + x];
                    rSum += Color.red(px);
                    gSum += Color.green(px);
                    bSum += Color.blue(px);
                }
                for (int y = 0; y < h; y++) {
                    pix[y * w + x] = Color.argb(255, rSum / div, gSum / div, bSum / div);
                    int nextY = Math.min(h - 1, y + radius + 1);
                    int prevY = Math.max(0, y - radius);
                    int nextPx = tmp[nextY * w + x];
                    int prevPx = tmp[prevY * w + x];
                    rSum += Color.red(nextPx) - Color.red(prevPx);
                    gSum += Color.green(nextPx) - Color.green(prevPx);
                    bSum += Color.blue(nextPx) - Color.blue(prevPx);
                }
            }
        }

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(pix, 0, w, 0, 0, w, h);
        return out;
    }

    public static int accentPrimary(String accent) {
        if ("green".equals(accent)) return 0xFF1DB954;
        if ("violet".equals(accent)) return 0xFF8B4DFF;
        if ("rose".equals(accent)) return 0xFFFF3B7F;
        return 0xFF2E6BFF;
    }

    private static int accentSecondary(String accent) {
        if ("green".equals(accent)) return 0xFF00D2FF;
        if ("violet".equals(accent)) return 0xFF2E6BFF;
        if ("rose".equals(accent)) return 0xFF8B4DFF;
        return 0xFF8B4DFF;
    }
}
