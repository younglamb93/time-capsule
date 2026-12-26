package com.ideacapsule.app.service;

import android.app.AlarmManager;
import android.app.AppOpsManager;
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
import android.content.res.Configuration;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.R;
import com.ideacapsule.app.overlay.OverlayController;
import com.ideacapsule.app.receiver.OverlayRestartReceiver;
import com.ideacapsule.app.util.Preferences;

public final class OverlayService extends Service {
    public static final String ACTION_SHOW = "com.ideacapsule.app.overlay.SHOW";
    public static final String ACTION_NEW = "com.ideacapsule.app.overlay.NEW";
    public static final String ACTION_VOICE = "com.ideacapsule.app.overlay.VOICE";
    public static final String ACTION_REFRESH = "com.ideacapsule.app.overlay.REFRESH";
    public static final String ACTION_TOGGLE = "com.ideacapsule.app.overlay.TOGGLE";
    private static final String ACTION_STOP = "com.ideacapsule.app.overlay.STOP";
    private static final String CHANNEL_ID = "capsule_overlay";
    private static final int NOTIFICATION_ID = 101;
    private static volatile OverlayService running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private OverlayController overlay;
    private AppOpsManager appOps;
    private boolean foreground;
    private boolean watchingOverlayPermission;
    private boolean watchingScreen;
    private final AppOpsManager.OnOpChangedListener permissionWatcher = (operation, packageName) ->
            main.post(() -> {
                if (overlay != null && !Settings.canDrawOverlays(this)) stopSelf();
            });
    private final BroadcastReceiver screenWatcher = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (overlay != null) overlay.closePanel();
        }
    };

    public static boolean start(Context context, String action) {
        if (!Settings.canDrawOverlays(context)) return false;
        OverlayService current = running;
        if (current != null) {
            current.main.post(() -> current.perform(action));
            return true;
        }
        try {
            ContextCompat.startForegroundService(context,
                    new Intent(context, OverlayService.class).setAction(action));
            return true;
        } catch (IllegalStateException | SecurityException failure) {
            Log.w("CapsuleOverlay", "Foreground start rejected", failure);
            return false;
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, OverlayService.class));
    }

    public static boolean isRunning() {
        return running != null;
    }

    public static void refreshIfRunning(Context context) {
        OverlayService current = running;
        if (current != null) current.main.post(() -> current.perform(ACTION_REFRESH));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (!foreground) {
                int type = Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
                startForeground(NOTIFICATION_ID, buildNotification(), type);
                foreground = true;
            }
        } catch (RuntimeException failure) {
            Log.w("CapsuleOverlay", "Foreground promotion rejected", failure);
            Toast.makeText(this, R.string.overlay_start_failed, Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }

        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            Preferences.get(this).edit().putBoolean(Preferences.OVERLAY_ENABLED, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Settings.canDrawOverlays(this)
                || (intent == null && !Preferences.get(this).getBoolean(Preferences.OVERLAY_ENABLED, false))) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (overlay == null) {
            try {
                overlay = new OverlayController(this, IdeaCapsuleApp.repository(this), this::windowFailed);
                registerWatchers();
                running = this;
                overlay.showHandle();
            } catch (RuntimeException failure) {
                Log.w("CapsuleOverlay", "Unable to attach overlay", failure);
                windowFailed();
                return START_NOT_STICKY;
            }
        }
        perform(action);
        return START_STICKY;
    }

    private void windowFailed() {
        Log.w("CapsuleOverlay", "Could not display overlay handle");
        Toast.makeText(this, R.string.overlay_start_failed, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void perform(String action) {
        if (overlay == null) return;
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
        } else if (ACTION_NEW.equals(action)) {
            overlay.showPanel(true);
        } else if (ACTION_SHOW.equals(action)) {
            overlay.showPanel(false);
        } else if (ACTION_TOGGLE.equals(action)) {
            overlay.togglePanel();
        } else if (ACTION_VOICE.equals(action)) {
            overlay.launchVoice();
        } else {
            overlay.refresh();
        }
    }

    private void registerWatchers() {
        appOps = getSystemService(AppOpsManager.class);
        try {
            appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, getPackageName(), permissionWatcher);
            watchingOverlayPermission = true;
        } catch (SecurityException failure) {
            Log.w("CapsuleOverlay", "Overlay permission watcher denied", failure);
        }
        ContextCompat.registerReceiver(this, screenWatcher, new IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        watchingScreen = true;
    }

    private Notification buildNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, getText(R.string.overlay_channel),
                NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent open = launch == null ? null : PendingIntent.getActivity(this, 0, launch, flags);
        PendingIntent add = PendingIntent.getForegroundService(this, 1,
                new Intent(this, OverlayService.class).setAction(ACTION_NEW), flags);
        PendingIntent stop = PendingIntent.getForegroundService(this, 2,
                new Intent(this, OverlayService.class).setAction(ACTION_STOP), flags);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_capsule)
                .setContentTitle(getText(R.string.overlay_notification))
                .setContentText(getText(R.string.overlay_notification_body))
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, getText(R.string.overlay_new), add).build())
                .addAction(new Notification.Action.Builder(null, getText(R.string.overlay_turn_off), stop).build());
        if (open != null) builder.setContentIntent(open);
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        scheduleRestart();
    }

    /** Best effort after the task is swept away: try to bring the service back shortly. */
    private void scheduleRestart() {
        if (!Preferences.get(this).getBoolean(Preferences.OVERLAY_ENABLED, false)
                || !Settings.canDrawOverlays(this)) return;
        AlarmManager alarms = getSystemService(AlarmManager.class);
        if (alarms == null) return;
        Intent restart = new Intent(this, OverlayRestartReceiver.class)
                .setAction(OverlayRestartReceiver.ACTION_RESTART);
        PendingIntent pending = PendingIntent.getBroadcast(this, 3, restart,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 1500, pending);
        Log.i("CapsuleOverlay", "Task removed; scheduled overlay restart check");
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlay != null) overlay.configurationChanged();
    }

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        main.removeCallbacksAndMessages(null);
        if (watchingOverlayPermission) appOps.stopWatchingMode(permissionWatcher);
        if (watchingScreen) unregisterReceiver(screenWatcher);
        if (overlay != null) overlay.destroy();
        overlay = null;
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
