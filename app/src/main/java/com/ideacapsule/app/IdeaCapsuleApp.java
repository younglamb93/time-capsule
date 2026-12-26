package com.ideacapsule.app;

import android.app.Application;
import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;

import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.reminder.ReminderScheduler;
import com.ideacapsule.app.util.Preferences;

public final class IdeaCapsuleApp extends Application {
    private CapsuleRepository repository;

    @Override
    public void onCreate() {
        super.onCreate();
        AppCompatDelegate.setDefaultNightMode(
                Preferences.get(this).getInt(Preferences.THEME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM));
        repository = new CapsuleRepository(this);
        repository.setReminderSync(id -> ReminderScheduler.sync(this, repository, id));
    }

    public static CapsuleRepository repository(Context context) {
        return ((IdeaCapsuleApp) context.getApplicationContext()).repository;
    }
}
