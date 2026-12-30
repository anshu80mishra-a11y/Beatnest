package com.beatnest.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BeatnestActionReceiver extends BroadcastReceiver {

    public static final String ACTION_TOGGLE_PLAY = "com.beatnest.app.widget.ACTION_TOGGLE_PLAY";
    public static final String ACTION_PLAY = "com.beatnest.app.widget.ACTION_PLAY";
    public static final String ACTION_PAUSE = "com.beatnest.app.widget.ACTION_PAUSE";
    public static final String ACTION_STOP_PLAYBACK = "com.beatnest.app.widget.ACTION_STOP_PLAYBACK";
    public static final String ACTION_NEXT = "com.beatnest.app.widget.ACTION_NEXT";
    public static final String ACTION_PREV = "com.beatnest.app.widget.ACTION_PREV";
    public static final String ACTION_TOGGLE_LIKE = "com.beatnest.app.widget.ACTION_TOGGLE_LIKE";
    public static final String ACTION_TOGGLE_SHUFFLE = "com.beatnest.app.widget.ACTION_TOGGLE_SHUFFLE";
    public static final String ACTION_PLAY_TRACK = "com.beatnest.app.widget.ACTION_PLAY_TRACK";

    public static final String EXTRA_TRACK_ID = "track_id";
    public static final String EXTRA_CTX = "ctx";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        String trackId = intent.getStringExtra(EXTRA_TRACK_ID);
        String ctx = intent.getStringExtra(EXTRA_CTX);

        if (MainActivity.dispatchRemoteCommand(action, trackId, ctx)) {
            return;
        }

        if (ACTION_PAUSE.equals(action) || ACTION_STOP_PLAYBACK.equals(action)) {
            Intent stopIntent = new Intent(context, PlaybackService.class);
            stopIntent.setAction(PlaybackService.ACTION_STOP);
            try {
                context.startService(stopIntent);
            } catch (Exception ignored) {
            }
            return;
        }

        // MainActivity is not alive yet: queue command and bring up Beatnest player
        BeatnestStateStore.savePendingCommand(context, action, trackId, ctx);
        Intent launch = new Intent(context, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        launch.putExtra(MainActivity.EXTRA_FROM_WIDGET_CMD, true);
        if (ACTION_PLAY_TRACK.equals(action)) {
            launch.putExtra(MainActivity.EXTRA_OPEN_TARGET, "np");
        }
        try {
            context.startActivity(launch);
        } catch (Exception ignored) {
        }
    }
}
