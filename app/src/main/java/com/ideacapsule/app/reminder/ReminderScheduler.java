package com.ideacapsule.app.reminder;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Reminder;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.ui.MainActivity;

import java.util.concurrent.TimeUnit;

public final class ReminderScheduler {
    public static final String EXTRA_CAPSULE_ID = "com.ideacapsule.app.extra.CAPSULE_ID";
    static final String ACTION_DUE = "com.ideacapsule.app.action.REMINDER_DUE";
    private static final String ACTION_OPEN = "com.ideacapsule.app.action.OPEN_REMINDER";
    private static final String CHANNEL_ID = "capsule_reminders";
    private static final String TAG = "CapsuleReminders";
    private static final int PRIMARY_REQUEST = 0;
    private static final int BACKUP_REQUEST = 1;
    private static final int NOTIFICATION_ID = 1;
    private static final long BACKUP_DELAY = TimeUnit.MINUTES.toMillis(2);

    // Accessed exclusively by the repository's serial executor.
    private static long scheduledFor = Long.MIN_VALUE;
    private static boolean scheduledExact;

    private ReminderScheduler() {}

    public static boolean canScheduleExact(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        return alarms != null && exactPermission(alarms);
    }

    public static void reschedule(Context context) {
        Context app = context.getApplicationContext();
        CapsuleRepository repository = IdeaCapsuleApp.repository(app);
        repository.executor().execute(() -> {
            try {
                reconcile(app, repository);
            } catch (RuntimeException error) {
                Log.e(TAG, "Could not refresh reminder schedule", error);
            }
        });
    }

    /** Called after a capsule transaction on the repository's serial executor. */
    public static void sync(Context context, CapsuleRepository repository, String capsuleId) {
        Capsule capsule = repository.get(capsuleId);
        if (capsule == null || capsule.reminderTime == null || capsule.deleted || capsule.archived
                || capsule.completed || repository.pendingReminder(capsuleId) != null) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) manager.cancel(capsuleId, NOTIFICATION_ID);
        }
        reconcile(context, repository);
    }

    /** Alarms are process-external. All callbacks recheck Room before posting notifications. */
    static void deliver(Context context, CapsuleRepository repository) {
        scheduledFor = Long.MIN_VALUE;
        try {
            NotificationManager manager = notificationManager(context);
            if (manager == null) return;
            long now = System.currentTimeMillis();
            for (Reminder due : repository.dueReminders(now)) {
                if (repository.claimReminder(due.capsuleId, due.reminderTime, now) == null) continue;
                Capsule capsule = repository.get(due.capsuleId);
                if (capsule != null) postNotification(context, manager, capsule);
            }
        } finally {
            reconcile(context, repository);
        }
    }

    /** Recomputes the single next deadline. Must run on the repository executor. */
    public static void reconcile(Context context, CapsuleRepository repository) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        Reminder next = repository.nextPendingReminder();
        if (next == null || notificationManager(context) == null) {
            cancel(context, alarms, PRIMARY_REQUEST);
            cancel(context, alarms, BACKUP_REQUEST);
            scheduledFor = Long.MIN_VALUE;
            return;
        }

        boolean exact = exactPermission(alarms);
        if (scheduledFor == next.reminderTime && scheduledExact == exact) return;

        long triggerAt = Math.max(System.currentTimeMillis(), next.reminderTime);
        PendingIntent primary = alarm(context, PRIMARY_REQUEST, 0);
        if (exact) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, primary);
            } catch (SecurityException revoked) {
                exact = false;
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && exact) {
            // Android cancels exact alarms when access is revoked. An inexact alarm can still
            // recover the pending reminder without waiting for the user to reopen the app.
            long backupAt = Math.min(triggerAt, Long.MAX_VALUE - BACKUP_DELAY) + BACKUP_DELAY;
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, backupAt,
                    alarm(context, BACKUP_REQUEST, 0));
        } else {
            cancel(context, alarms, BACKUP_REQUEST);
            if (!exact) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, primary);
        }
        scheduledFor = next.reminderTime;
        scheduledExact = exact;
    }

    private static boolean exactPermission(AlarmManager alarms) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms();
    }

    private static PendingIntent alarm(Context context, int requestCode, int flags) {
        Intent intent = new Intent(context, ReminderReceiver.class).setAction(ACTION_DUE);
        return PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_IMMUTABLE | flags);
    }

    private static void cancel(Context context, AlarmManager alarms, int requestCode) {
        PendingIntent operation = alarm(context, requestCode, PendingIntent.FLAG_NO_CREATE);
        if (operation != null) {
            alarms.cancel(operation);
            operation.cancel();
        }
    }

    private static NotificationManager notificationManager(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return null;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return null;

        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        if (channel != null) return channel.getImportance() == NotificationManager.IMPORTANCE_NONE
                ? null : manager;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.capsule_reminder_channel), NotificationManager.IMPORTANCE_DEFAULT));
        return manager;
    }

    private static void postNotification(Context context, NotificationManager manager, Capsule capsule) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;

        Intent open = new Intent(context, MainActivity.class).setAction(ACTION_OPEN)
                .setData(new Uri.Builder().scheme("ideacapsule").authority("reminder")
                        .appendPath(capsule.id).build())
                .putExtra(EXTRA_CAPSULE_ID, capsule.id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        String title = textOrDefault(capsule.title, context.getString(R.string.capsule_reminder_title), 100);
        String body = textOrDefault(capsule.content, context.getString(R.string.capsule_reminder_body), 500);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_capsule)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setWhen(System.currentTimeMillis())
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(content)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build();
        try {
            manager.notify(capsule.id, NOTIFICATION_ID, notification);
        } catch (SecurityException revoked) {
            Log.w(TAG, "Notification permission changed during reminder delivery");
        }
    }

    private static String textOrDefault(String text, String fallback, int limit) {
        if (text == null || text.trim().isEmpty()) return fallback;
        int count = text.codePointCount(0, text.length());
        return count <= limit ? text : text.substring(0, text.offsetByCodePoints(0, limit)) + "…";
    }
}
