package com.ideacapsule.app.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

import com.ideacapsule.app.service.OverlayService;
import com.ideacapsule.app.util.Preferences;

/** Restarts the overlay service when the system removed the task but the user still wants the handle. */
public final class OverlayRestartReceiver extends BroadcastReceiver {
    public static final String ACTION_RESTART = "com.ideacapsule.app.action.RESTART_OVERLAY";

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        if (!Preferences.get(app).getBoolean(Preferences.OVERLAY_ENABLED, false)
                || !Settings.canDrawOverlays(app)) return;
        boolean started = OverlayService.start(app, null);
        Log.i("CapsuleOverlay", "Overlay restart check finished, started=" + started);
    }
}
