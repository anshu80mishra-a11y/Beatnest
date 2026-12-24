package com.beatnest.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

public class PlaybackService extends Service {

    public static final String ACTION_START = "com.beatnest.app.action.START";
    public static final String ACTION_STOP = "com.beatnest.app.action.STOP";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_ARTIST = "artist";
    public static final String EXTRA_ART_URL = "art_url";

    private static final String CHANNEL_ID = "beatnest_playback";
    private static final int NOTIF_ID = 1001;

    private static volatile boolean serviceRunning = false;
    private PowerManager.WakeLock wakeLock;
    private String lastTitle = "BEATNEST";
    private String lastArtist = "Playing music";
    private String lastArtUrl = "";

    public static void refreshFromState(Context ctx) {
        if (!serviceRunning) return;
        BeatnestStateStore.WidgetState s = BeatnestStateStore.load(ctx);
        if (!s.playing) return;
        Intent i = new Intent(ctx, PlaybackService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_TITLE, s.title);
        i.putExtra(EXTRA_ARTIST, s.artist);
        i.putExtra(EXTRA_ART_URL, s.artUrl);
        try {
            ctx.startService(i);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopPlaybackForeground();
            return START_NOT_STICKY;
        }

        String title = intent != null ? intent.getStringExtra(EXTRA_TITLE) : null;
        String artist = intent != null ? intent.getStringExtra(EXTRA_ARTIST) : null;
        String artUrl = intent != null ? intent.getStringExtra(EXTRA_ART_URL) : null;
        if (title != null && !title.trim().isEmpty()) {
            lastTitle = title.trim();
        } else {
            lastTitle = "BEATNEST";
        }
        if (artist != null && !artist.trim().isEmpty()) {
            lastArtist = artist.trim();
        } else {
            lastArtist = "Playing music";
        }
        if (artUrl != null) {
            lastArtUrl = artUrl.trim();
        }

        serviceRunning = true;
        acquireWakeLock();
        Notification notification = buildNotification(lastTitle, lastArtist, lastArtUrl);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, notification);
            }
        } catch (Throwable ignored) {
        }
        return START_NOT_STICKY;
    }

    private Notification buildNotification(String title, String artist, String artUrl) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openIntent.putExtra(MainActivity.EXTRA_OPEN_TARGET, "np");
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 10, openIntent, piFlags);

        PendingIntent prevPi = actionPendingIntent(BeatnestActionReceiver.ACTION_PREV, 11);
        PendingIntent togglePi = actionPendingIntent(BeatnestActionReceiver.ACTION_TOGGLE_PLAY, 12);
        PendingIntent nextPi = actionPendingIntent(BeatnestActionReceiver.ACTION_NEXT, 13);

        Bitmap largeArt = WidgetArtCache.getNotificationArt(this, artUrl);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_music)
                .setContentTitle(title)
                .setContentText(artist)
                .setSubText("ColorOS Glass")
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(contentIntent)
                .addAction(R.drawable.ic_w_prev, "Previous", prevPi)
                .addAction(R.drawable.ic_w_pause, "Pause", togglePi)
                .addAction(R.drawable.ic_w_next, "Next", nextPi);

        if (largeArt != null) {
            b.setLargeIcon(largeArt);
        }
        return b.build();
    }

    private PendingIntent actionPendingIntent(String action, int reqCode) {
        Intent i = new Intent(this, BeatnestActionReceiver.class);
        i.setAction(action);
        i.setData(Uri.parse("beatnest://notif/" + action));
        return PendingIntent.getBroadcast(
                this,
                reqCode,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Music Playback",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Keeps BEATNEST music playing in the background");
            channel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Beatnest::PlaybackWakeLock");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire(4 * 60 * 60 * 1000L);
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private void stopPlaybackForeground() {
        serviceRunning = false;
        releaseWakeLock();
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
        }
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        stopPlaybackForeground();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        serviceRunning = false;
        releaseWakeLock();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
