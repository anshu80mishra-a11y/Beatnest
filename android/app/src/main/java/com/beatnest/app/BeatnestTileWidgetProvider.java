package com.beatnest.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

public class BeatnestTileWidgetProvider extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        BeatnestStateStore.WidgetState state = BeatnestStateStore.load(context);
        BeatnestWidgetManager.updateTileWidgets(context.getApplicationContext(), appWidgetManager, appWidgetIds, state);
    }
}
