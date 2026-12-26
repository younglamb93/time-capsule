package com.ideacapsule.app.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.data.repository.CapsuleRepository;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ReminderScheduler.ACTION_DUE.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        CapsuleRepository repository = IdeaCapsuleApp.repository(app);
        PendingResult result = goAsync();
        repository.executor().execute(() -> {
            try {
                ReminderScheduler.deliver(app, repository);
            } catch (RuntimeException error) {
                Log.e("CapsuleReminders", "Could not reconcile due reminders", error);
            } finally {
                result.finish();
            }
        });
    }
}
