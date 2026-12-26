package com.ideacapsule.app.accessibility;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;

import com.ideacapsule.app.service.OverlayService;
import com.ideacapsule.app.util.Preferences;

public final class VolumeKeyService extends AccessibilityService {
    public static final String ACTION_OFF = "off";
    public static final String ACTION_SHOW = "show";
    public static final String ACTION_NEW = "new";
    public static final String ACTION_VOICE = "voice";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final long longPressTimeout = ViewConfiguration.getLongPressTimeout();
    private final KeyTracker up = new KeyTracker(Preferences.KEY_UP_LONG, ACTION_SHOW,
            Preferences.KEY_UP_DOUBLE);
    private final KeyTracker down = new KeyTracker(Preferences.KEY_DOWN_LONG, ACTION_VOICE,
            Preferences.KEY_DOWN_DOUBLE);
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> {
                if (key == null || Preferences.KEYS_ENABLED.equals(key)
                        || Preferences.OVERLAY_ENABLED.equals(key)) refreshKeyFilter();
            };
    private SharedPreferences preferences;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        preferences = Preferences.get(this);
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        refreshKeyFilter();
        if (preferences.getBoolean(Preferences.OVERLAY_ENABLED, false)
                && Settings.canDrawOverlays(this) && !OverlayService.isRunning()) {
            OverlayService.start(this, null);
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return false;

        if (!canHandleKeys() || event.isCanceled()) {
            resetKeys();
            return false;
        }

        KeyTracker current = key == KeyEvent.KEYCODE_VOLUME_UP ? up : down;
        KeyTracker other = current == up ? down : up;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            // A volume-key combination is left entirely to Android or the device manufacturer.
            if (other.gesture.isDown()) resetKeys();
            else {
                other.gesture.clearTap();
                current.press(event.getEventTime());
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            current.release(event.getEventTime());
        }
        // Keep every down, repeat and up in the system stream so normal volume control works.
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // This service does not subscribe to window or content events.
    }

    @Override
    public void onInterrupt() {
        resetKeys();
    }

    @Override
    public void onDestroy() {
        resetKeys();
        if (preferences != null) preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        super.onDestroy();
    }

    private boolean keysEnabled() {
        return preferences != null && preferences.getBoolean(Preferences.KEYS_ENABLED, false)
                && preferences.getBoolean(Preferences.OVERLAY_ENABLED, false);
    }

    private boolean canHandleKeys() {
        if (!keysEnabled() || !Settings.canDrawOverlays(this)) return false;
        PowerManager power = getSystemService(PowerManager.class);
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && keyguard != null && !keyguard.isKeyguardLocked();
    }

    private void refreshKeyFilter() {
        resetKeys();
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        int keyFilter = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        int flags = keysEnabled() ? info.flags | keyFilter : info.flags & ~keyFilter;
        if (flags != info.flags) {
            info.flags = flags;
            setServiceInfo(info);
        }
    }

    private void resetKeys() {
        up.reset();
        down.reset();
    }

    private void dispatch(String action) {
        if (!canHandleKeys()) return;
        String overlayAction;
        switch (action) {
            case ACTION_SHOW: overlayAction = OverlayService.ACTION_SHOW; break;
            case ACTION_NEW: overlayAction = OverlayService.ACTION_NEW; break;
            case ACTION_VOICE: overlayAction = OverlayService.ACTION_VOICE; break;
            default: return;
        }
        OverlayService.start(this, overlayAction);
    }

    private final class KeyTracker {
        final VolumeKeyGesture gesture = new VolumeKeyGesture(longPressTimeout,
                ViewConfiguration.getDoubleTapTimeout());
        private final String longPreference;
        private final String longDefault;
        private final String doublePreference;
        private final Runnable hold = () -> handle(gesture.hold(SystemClock.uptimeMillis()));

        KeyTracker(String longPreference, String longDefault, String doublePreference) {
            this.longPreference = longPreference;
            this.longDefault = longDefault;
            this.doublePreference = doublePreference;
        }

        void press(long time) {
            if (gesture.isDown()) reset();
            if (gesture.press(time)) handler.postAtTime(hold, time + longPressTimeout);
        }

        void release(long time) {
            handler.removeCallbacks(hold);
            handle(gesture.release(time));
        }

        void reset() {
            handler.removeCallbacks(hold);
            gesture.reset();
        }

        private void handle(VolumeKeyGesture.Event result) {
            if (result == VolumeKeyGesture.Event.LONG_PRESS) {
                dispatch(preferences.getString(longPreference, longDefault));
            } else if (result == VolumeKeyGesture.Event.DOUBLE_TAP) {
                dispatch(preferences.getString(doublePreference, ACTION_NEW));
            }
        }
    }
}
