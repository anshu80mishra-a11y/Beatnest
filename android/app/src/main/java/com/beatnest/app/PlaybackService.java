package com.beatnest.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.ServiceCompat;

public class PlaybackService extends Service {

    public static final String ACTION_START = "com.beatnest.app.action.START";
    public static final String ACTION_PAUSE = "com.beatnest.app.action.PAUSE";
    public static final String ACTION_STOP = "com.beatnest.app.action.STOP";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_ARTIST = "artist";
    public static final String EXTRA_ART_URL = "art_url";
    public static final String EXTRA_POS_MS = "pos_ms";
    public static final String EXTRA_DUR_MS = "dur_ms";
    public static final String EXTRA_LOADING = "loading";

    private static final String CHANNEL_ID = "beatnest_playback";
    private static final int NOTIF_ID = 1001;

    private static volatile boolean serviceRunning = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private MediaSession mediaSession;
    private boolean noisyReceiverRegistered = false;
    private boolean pausedByAudioFocus = false;

    private boolean currentPlaying = false;
    private boolean currentLoading = false;
    private String lastTitle = "BEATNEST";
    private String lastArtist = "Ad-Free Audio";
    private String lastArtUrl = "";
    private long lastPosMs = 0L;
    private long lastDurMs = 0L;

    private final Runnable idleReleaseRunnable = () -> {
        if (!currentPlaying && !currentLoading) {
            releaseLocks();
        }
    };

    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (currentPlaying) {
                pausedByAudioFocus = (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PAUSE, null, null);
            }
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            if (pausedByAudioFocus) {
                pausedByAudioFocus = false;
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PLAY, null, null);
            }
        }
    };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent != null ? intent.getAction() : null)) {
                if (currentPlaying) {
                    MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PAUSE, null, null);
                }
            }
        }
    };

    public static void refreshFromState(Context ctx) {
        if (!serviceRunning) return;
        BeatnestStateStore.WidgetState s = BeatnestStateStore.load(ctx);
        Intent i = new Intent(ctx, PlaybackService.class);
        i.setAction(s.playing ? ACTION_START : ACTION_PAUSE);
        i.putExtra(EXTRA_TITLE, s.title);
        i.putExtra(EXTRA_ARTIST, s.artist);
        i.putExtra(EXTRA_ART_URL, s.artUrl);
        i.putExtra(EXTRA_POS_MS, s.progressMs);
        i.putExtra(EXTRA_DUR_MS, s.durationMs);
        try {
            ctx.startService(i);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        setupMediaSession();
        registerNoisyReceiver();
    }

    @SuppressWarnings("deprecation")
    private void setupMediaSession() {
        mediaSession = new MediaSession(this, "BeatnestMediaSession");
        mediaSession.setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
        );
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PLAY, null, null);
            }

            @Override
            public void onPause() {
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PAUSE, null, null);
            }

            @Override
            public void onSkipToNext() {
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_NEXT, null, null);
            }

            @Override
            public void onSkipToPrevious() {
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PREV, null, null);
            }

            @Override
            public void onSeekTo(long pos) {
                MainActivity.dispatchMediaSeek(pos);
            }

            @Override
            public void onStop() {
                MainActivity.dispatchRemoteCommand(BeatnestActionReceiver.ACTION_PAUSE, null, null);
                stopPlaybackForeground();
            }
        });
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        try {
            IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(noisyReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(noisyReceiver, f);
            }
            noisyReceiverRegistered = true;
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopPlaybackForeground();
            return START_NOT_STICKY;
        }

        if (intent != null) {
            String title = intent.getStringExtra(EXTRA_TITLE);
            String artist = intent.getStringExtra(EXTRA_ARTIST);
            String artUrl = intent.getStringExtra(EXTRA_ART_URL);
            if (title != null && !title.trim().isEmpty()) {
                lastTitle = title.trim();
            }
            if (artist != null && !artist.trim().isEmpty()) {
                lastArtist = artist.trim();
            }
            if (artUrl != null) {
                lastArtUrl = artUrl.trim();
            }
            if (intent.hasExtra(EXTRA_POS_MS)) {
                lastPosMs = Math.max(0L, intent.getLongExtra(EXTRA_POS_MS, 0L));
            }
            if (intent.hasExtra(EXTRA_DUR_MS)) {
                lastDurMs = Math.max(0L, intent.getLongExtra(EXTRA_DUR_MS, 0L));
            }
            currentLoading = intent.getBooleanExtra(EXTRA_LOADING, false);
        }

        boolean isPause = ACTION_PAUSE.equals(action);
        currentPlaying = !isPause;
        serviceRunning = true;

        mainHandler.removeCallbacks(idleReleaseRunnable);
        if (currentPlaying || currentLoading) {
            acquireLocks();
            if (currentPlaying) {
                requestFocus();
            }
        } else {
            // Keep WakeLock/WifiLock briefly so rapid next-track transitions in background never get throttled
            mainHandler.postDelayed(idleReleaseRunnable, 25_000L);
        }

        Bitmap largeArt = WidgetArtCache.getNotificationArt(this, lastArtUrl);
        updateMediaSession(currentPlaying, currentLoading, lastTitle, lastArtist, lastPosMs, lastDurMs, largeArt);
        Notification notification = buildNotification(currentPlaying, lastTitle, lastArtist, largeArt);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, notification);
            }
        } catch (Throwable t) {
            try {
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) nm.notify(NOTIF_ID, notification);
            } catch (Throwable ignored) {
            }
        }
        return START_NOT_STICKY;
    }

    private void updateMediaSession(
            boolean playing,
            boolean loading,
            String title,
            String artist,
            long posMs,
            long durMs,
            @Nullable Bitmap art
    ) {
        if (mediaSession == null) return;
        try {
            mediaSession.setActive(playing || loading || serviceRunning);

            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, "BEATNEST");
            if (durMs > 0L) {
                mb.putLong(MediaMetadata.METADATA_KEY_DURATION, durMs);
            }
            if (art != null) {
                mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
            }
            mediaSession.setMetadata(mb.build());

            long actions = PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_SEEK_TO
                    | PlaybackState.ACTION_STOP;
            int state = playing
                    ? PlaybackState.STATE_PLAYING
                    : (loading ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PAUSED);
            mediaSession.setPlaybackState(
                    new PlaybackState.Builder()
                            .setActions(actions)
                            .setState(state, posMs, playing ? 1.0f : 0.0f)
                            .build()
            );
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification(boolean playing, String title, String artist, @Nullable Bitmap largeArt) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openIntent.putExtra(MainActivity.EXTRA_OPEN_TARGET, "np");
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 10, openIntent, piFlags);

        PendingIntent prevPi = actionPendingIntent(BeatnestActionReceiver.ACTION_PREV, 11);
        PendingIntent playPausePi = actionPendingIntent(
                playing ? BeatnestActionReceiver.ACTION_PAUSE : BeatnestActionReceiver.ACTION_PLAY,
                12
        );
        PendingIntent nextPi = actionPendingIntent(BeatnestActionReceiver.ACTION_NEXT, 13);

        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);

        Notification.MediaStyle style = new Notification.MediaStyle()
                .setShowActionsInCompactView(0, 1, 2);
        if (mediaSession != null) {
            style.setMediaSession(mediaSession.getSessionToken());
        }

        b.setSmallIcon(R.drawable.ic_notif_music)
                .setContentTitle(title)
                .setContentText(artist)
                .setSubText("Ad-Free Background Player")
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(contentIntent)
                .setStyle(style)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_w_prev), "Previous", prevPi).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, playing ? R.drawable.ic_w_pause : R.drawable.ic_w_play),
                        playing ? "Pause" : "Play",
                        playPausePi).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_w_next), "Next", nextPi).build());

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
            channel.setDescription("Keeps BEATNEST music playing in background and lock screen");
            channel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void requestFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (audioFocusRequest == null) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build();
                    audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(attrs)
                            .setAcceptsDelayedFocusGain(true)
                            .setOnAudioFocusChangeListener(focusListener, mainHandler)
                            .build();
                }
                audioManager.requestAudioFocus(audioFocusRequest);
            } else {
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void abandonFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void acquireLocks() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Beatnest::PlaybackWakeLock");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire(6 * 60 * 60 * 1000L);
            }
        } catch (Exception ignored) {
        }
        try {
            if (wifiLock == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                if (wm != null) {
                    int mode = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                            ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                            : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                    wifiLock = wm.createWifiLock(mode, "Beatnest::WifiLock");
                    wifiLock.setReferenceCounted(false);
                }
            }
            if (wifiLock != null && !wifiLock.isHeld()) {
                wifiLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseLocks() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        try {
            if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private void stopPlaybackForeground() {
        serviceRunning = false;
        currentPlaying = false;
        currentLoading = false;
        mainHandler.removeCallbacks(idleReleaseRunnable);
        releaseLocks();
        abandonFocus();
        if (mediaSession != null) {
            try {
                mediaSession.setActive(false);
            } catch (Exception ignored) {
            }
        }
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
        currentPlaying = false;
        currentLoading = false;
        mainHandler.removeCallbacksAndMessages(null);
        releaseLocks();
        abandonFocus();
        if (noisyReceiverRegistered) {
            try {
                unregisterReceiver(noisyReceiver);
            } catch (Exception ignored) {
            }
            noisyReceiverRegistered = false;
        }
        if (mediaSession != null) {
            try {
                mediaSession.release();
            } catch (Exception ignored) {
            }
            mediaSession = null;
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
