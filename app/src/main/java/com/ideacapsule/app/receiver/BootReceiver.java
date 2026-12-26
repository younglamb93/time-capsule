package com.ideacapsule.app.receiver;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.reminder.ReminderScheduler;
import com.ideacapsule.app.service.OverlayService;
import com.ideacapsule.app.util.Preferences;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        boolean restart = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if (!restart && !AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action)) {
            return;
        }

        Context app = context.getApplicationContext();
        if (restart) {
            SharedPreferences prefs = Preferences.get(app);
            if (prefs.getBoolean(Preferences.AUTO_BOOT, false)
                    && prefs.getBoolean(Preferences.OVERLAY_ENABLED, false)
                    && Settings.canDrawOverlays(app)) OverlayService.start(app, null);
        }

        CapsuleRepository repository = IdeaCapsuleApp.repository(app);
        PendingResult result = goAsync();
        repository.executor().execute(() -> {
            try {
                ReminderScheduler.reconcile(app, repository);
            } catch (RuntimeException error) {
                Log.e("CapsuleReminders", "Could not restore reminder schedule", error);
            } finally {
                result.finish();
            }
        });
    }
}
