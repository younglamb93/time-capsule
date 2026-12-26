package com.ideacapsule.app.util;

import android.content.Context;
import android.content.SharedPreferences;

public final class Preferences {
    public static final String SIDE = "side";
    public static final String POSITION = "position";
    public static final String HANDLE_COLOR = "handle_color";
    public static final String HANDLE_ALPHA = "handle_alpha";
    public static final String HANDLE_WIDTH = "handle_width";
    public static final String HANDLE_HEIGHT = "handle_height";
    public static final String OVERLAY_ENABLED = "overlay_enabled";
    public static final String AUTO_BOOT = "auto_boot";
    public static final String TRIGGER_MODE = "trigger_mode";
    public static final String KEEP_OPEN_AFTER_SAVE = "keep_open_after_save";
    public static final String AUTO_HIDE_HANDLE = "auto_hide_handle";
    public static final String EXACT_REMINDER_PROMPTED = "exact_reminder_prompted";
    public static final String DRAFT = "overlay_draft";
    public static final String KEYS_ENABLED = "keys_enabled";
    public static final String KEY_UP_LONG = "key_up_long";
    public static final String KEY_DOWN_LONG = "key_down_long";
    public static final String KEY_UP_DOUBLE = "key_up_double";
    public static final String KEY_DOWN_DOUBLE = "key_down_double";
    public static final String THEME = "theme";
    public static final int DEFAULT_HANDLE_COLOR = 0xFF137D68;

    private Preferences() {}

    public static SharedPreferences get(Context context) {
        return context.getSharedPreferences("capsule_settings", Context.MODE_PRIVATE);
    }
}
