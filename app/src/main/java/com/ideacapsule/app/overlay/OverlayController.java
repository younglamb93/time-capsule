package com.ideacapsule.app.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatDelegate;

import com.ideacapsule.app.R;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.speech.SpeechActivity;
import com.ideacapsule.app.util.Preferences;

import java.util.Collections;

// The selected side is a physical screen edge, including in RTL locales.
@SuppressLint("RtlHardcoded")
public final class OverlayController {
    private static final int WINDOW_TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
    private static final long HANDLE_HIDE_DELAY = 3000L;
    private static final int SAFE_INSETS = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
    private static final int PANEL_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
    private final Context context;
    private final Context windowContext;
    private final WindowManager windows;
    private final SharedPreferences preferences;
    private final CapsuleRepository repository;
    private final Runnable onWindowFailure;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = this::preferenceChanged;
    private FrameLayout handle;
    private WindowManager.LayoutParams handleParams;
    private WindowManager.LayoutParams panelParams;
    private OverlayPanel panel;
    private boolean left;
    private boolean dragging;
    private boolean pressed;
    private boolean destroyed;
    private boolean handleHidden;
    private float downX;
    private float downY;
    private float dragOffsetY;
    private final Runnable startDrag = () -> {
        if (!pressed || handle == null) return;
        dragging = true;
        handle.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    };
    private final Runnable hideHandleTask;

    public OverlayController(Context context, CapsuleRepository repository, Runnable onWindowFailure) {
        this.context = context;
        this.repository = repository;
        this.onWindowFailure = onWindowFailure;
        Display display = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        windowContext = context.createDisplayContext(display).createWindowContext(WINDOW_TYPE, null);
        windows = windowContext.getSystemService(WindowManager.class);
        preferences = Preferences.get(context);
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        hideHandleTask = () -> {
            if (destroyed || handle == null || panel != null || pressed || dragging) return;
            if (!preferences.getBoolean(Preferences.AUTO_HIDE_HANDLE, true)) return;
            handleHidden = true;
            handle.animate().cancel();
            handle.animate().alpha(0f).setDuration(200).start();
        };
    }

    // WindowManager supplies the parent. onHandleTouch routes taps through performClick().
    @SuppressLint({"InflateParams", "ClickableViewAccessibility"})
    public void showHandle() {
        if (destroyed || panel != null) return;
        if (!showsHandle()) {
            main.removeCallbacks(hideHandleTask);
            if (handle != null) {
                detach(handle);
                handle = null;
                handleParams = null;
            }
            return;
        }
        if (!Settings.canDrawOverlays(context)) {
            onWindowFailure.run();
            return;
        }
        if (handle == null) {
            handle = (FrameLayout) LayoutInflater.from(themedContext()).inflate(R.layout.overlay_handle, null);
            handle.setOnClickListener(view -> showPanel(false));
            handle.setOnTouchListener(this::onHandleTouch);
            handle.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                    view.setSystemGestureExclusionRects(Collections.singletonList(
                            new Rect(0, 0, view.getWidth(), view.getHeight()))));
            handleParams = params(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            configureHandle();
            attach(handle, handleParams);
        } else {
            configureHandle();
            update(handle, handleParams);
            handle.setVisibility(View.VISIBLE);
        }
        handleHidden = false;
        handle.animate().cancel();
        handle.setAlpha(1f);
        scheduleHandleHide();
    }

    public void showPanel(boolean editor) {
        if (destroyed) return;
        if (panel != null) {
            if (editor) panel.openEditor(null);
            return;
        }
        if (!Settings.canDrawOverlays(context)) {
            onWindowFailure.run();
            return;
        }
        main.removeCallbacks(hideHandleTask);
        panel = new OverlayPanel(themedContext(), repository, preferences, this);
        panelParams = params(PANEL_FLAGS | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        configurePanel(false, false);
        if (!attach(panel.frame(), panelParams)) return;
        if (handle != null) handle.setVisibility(View.INVISIBLE);
        panel.start(editor);
        panel.frame().setAlpha(0f);
        panel.frame().setTranslationX(left ? -dp(8) : dp(8));
        panel.frame().animate().alpha(1f).translationX(0f).setDuration(140).start();
    }

    public void closePanel() {
        if (panel == null) return;
        OverlayPanel previous = panel;
        panel = null;
        previous.close();
        detach(previous.frame());
        panelParams = null;
        showHandle();
    }

    public void togglePanel() {
        if (destroyed) return;
        if (panel != null) closePanel();
        else showPanel(false);
    }

    private boolean showsHandle() {
        return !"tile".equals(preferences.getString(Preferences.TRIGGER_MODE, "handle"));
    }

    public void refresh() {
        if (panel != null) {
            configurePanel(panel.isEditing(), panel.wantsKeyboard());
            update(panel.frame(), panelParams);
            panel.refresh();
        } else {
            showHandle();
        }
    }

    public void configurationChanged() {
        if (panel == null) {
            showHandle();
            return;
        }
        configurePanel(panel.isEditing(), panel.wantsKeyboard());
        update(panel.frame(), panelParams);
    }

    void setEditing(boolean editing, boolean showKeyboard) {
        if (panel == null) return;
        configurePanel(editing, showKeyboard);
        update(panel.frame(), panelParams);
    }

    void launchMain() {
        closePanel();
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch != null) context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    public void launchVoice() {
        closePanel();
        try {
            SpeechActivity.open(context);
        } catch (RuntimeException failure) {
            Toast.makeText(context, R.string.overlay_cannot_voice, Toast.LENGTH_SHORT).show();
        }
    }

    public void destroy() {
        destroyed = true;
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        main.removeCallbacksAndMessages(null);
        closePanel();
        detach(handle);
        handle = null;
    }

    int dp(float size) {
        return Math.round(size * windowContext.getResources().getDisplayMetrics().density);
    }

    private Context themedContext() {
        ContextThemeWrapper themed = new ContextThemeWrapper(windowContext, R.style.Theme_IdeaCapsule);
        int mode = preferences.getInt(Preferences.THEME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        if (mode == AppCompatDelegate.MODE_NIGHT_YES || mode == AppCompatDelegate.MODE_NIGHT_NO) {
            Configuration override = new Configuration();
            override.uiMode = mode == AppCompatDelegate.MODE_NIGHT_YES
                    ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
            themed.applyOverrideConfiguration(override);
        }
        return themed;
    }

    private void preferenceChanged(SharedPreferences ignored, String key) {
        if (Preferences.SIDE.equals(key) || Preferences.POSITION.equals(key)
                || Preferences.HANDLE_COLOR.equals(key) || Preferences.HANDLE_ALPHA.equals(key)
                || Preferences.HANDLE_WIDTH.equals(key) || Preferences.HANDLE_HEIGHT.equals(key)
                || Preferences.TRIGGER_MODE.equals(key) || Preferences.AUTO_HIDE_HANDLE.equals(key)) {
            configurationChanged();
        }
    }

    private WindowManager.LayoutParams params(int flags) {
        WindowManager.LayoutParams result = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WINDOW_TYPE, flags, PixelFormat.TRANSLUCENT);
        result.setTitle(context.getText(R.string.overlay_handle));
        result.setFitInsetsTypes(SAFE_INSETS);
        return result;
    }

    private Rect safeBounds() {
        WindowMetrics metrics = windows.getCurrentWindowMetrics();
        Rect bounds = new Rect(metrics.getBounds());
        Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(SAFE_INSETS);
        bounds.set(bounds.left + insets.left, bounds.top + insets.top,
                bounds.right - insets.right, bounds.bottom - insets.bottom);
        return bounds;
    }

    private void configureHandle() {
        Rect safe = safeBounds();
        left = "left".equals(preferences.getString(Preferences.SIDE, "right"));
        int width = dp(Math.max(8, Math.min(34, preferences.getInt(Preferences.HANDLE_WIDTH, 12))));
        int height = dp(Math.max(48, Math.min(148, preferences.getInt(Preferences.HANDLE_HEIGHT, 84))));
        int color = preferences.getInt(Preferences.HANDLE_COLOR, 0xFF137D68);
        int alpha = Math.max(15, Math.min(100, preferences.getInt(Preferences.HANDLE_ALPHA, 80)));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(Color.argb(Math.round(Color.alpha(color) * alpha / 100f), Color.red(color),
                Color.green(color), Color.blue(color)));
        fill.setCornerRadius(dp(8));
        View bar = handle.findViewById(R.id.overlay_handle_fill);
        bar.setBackground(fill);
        FrameLayout.LayoutParams fillSize = (FrameLayout.LayoutParams) bar.getLayoutParams();
        fillSize.width = width;
        fillSize.gravity = Gravity.CENTER_VERTICAL | (left ? Gravity.LEFT : Gravity.RIGHT);
        bar.setLayoutParams(fillSize);

        handleParams.width = Math.max(dp(24), width);
        handleParams.height = Math.min(Math.max(dp(48), safe.height() - dp(8)), height);
        handleParams.gravity = Gravity.TOP | (left ? Gravity.LEFT : Gravity.RIGHT);
        handleParams.x = dp(4);
        float position = Math.max(0f, Math.min(1f, preferences.getFloat(Preferences.POSITION, .43f)));
        handleParams.y = dp(4) + Math.round(Math.max(0, safe.height() - handleParams.height - dp(8)) * position);
    }

    private void configurePanel(boolean editing, boolean showKeyboard) {
        Rect safe = safeBounds();
        left = "left".equals(preferences.getString(Preferences.SIDE, "right"));
        panelParams.width = Math.max(1, editing ? Math.min(dp(390), safe.width() - dp(18))
                : Math.min(dp(340), Math.round(safe.width() * .86f)));
        panelParams.gravity = Gravity.TOP | (left ? Gravity.LEFT : Gravity.RIGHT);
        panelParams.x = dp(5);
        panelParams.y = dp(5);
        panelParams.flags = PANEL_FLAGS;
        if (!editing) panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        panelParams.setFitInsetsTypes(editing ? SAFE_INSETS | WindowInsets.Type.ime() : SAFE_INSETS);
        panelParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | (showKeyboard ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        : WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED);
        int maxHeight = Math.max(dp(130), safe.height() - dp(12));
        panel.setGeometry(left, maxHeight);
    }

    private boolean onHandleTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                dragging = false;
                revealHandle();
                downX = event.getRawX();
                downY = event.getRawY();
                int[] location = new int[2];
                view.getLocationOnScreen(location);
                dragOffsetY = downY - location[1];
                main.postDelayed(startDrag, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (dragging) moveHandle(event.getRawX(), event.getRawY());
                else if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) main.removeCallbacks(startDrag);
                return true;
            case MotionEvent.ACTION_UP:
                main.removeCallbacks(startDrag);
                pressed = false;
                if (dragging) {
                    snapHandle(event.getRawX());
                    dragging = false;
                } else {
                    float horizontal = event.getRawX() - downX;
                    float vertical = event.getRawY() - downY;
                    boolean tapped = Math.hypot(horizontal, vertical) < dp(13);
                    boolean swipedInward = (left ? horizontal : -horizontal) > dp(18)
                            && Math.abs(horizontal) > Math.abs(vertical);
                    if (tapped || swipedInward) view.performClick();
                }
                scheduleHandleHide();
                return true;
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(startDrag);
                pressed = false;
                dragging = false;
                configureHandle();
                update(handle, handleParams);
                scheduleHandleHide();
                return true;
            default:
                return false;
        }
    }

    private void revealHandle() {
        main.removeCallbacks(hideHandleTask);
        if (handle == null || !handleHidden) return;
        handleHidden = false;
        handle.animate().cancel();
        handle.animate().alpha(1f).setDuration(120).start();
    }

    private void scheduleHandleHide() {
        main.removeCallbacks(hideHandleTask);
        if (!preferences.getBoolean(Preferences.AUTO_HIDE_HANDLE, true)) return;
        main.postDelayed(hideHandleTask, HANDLE_HIDE_DELAY);
    }

    private void moveHandle(float rawX, float rawY) {
        Rect safe = safeBounds();
        handleParams.gravity = Gravity.TOP | Gravity.LEFT;
        handleParams.x = Math.round(Math.max(dp(4), Math.min(safe.width() - handleParams.width - dp(4),
                rawX - safe.left - handleParams.width / 2f)));
        handleParams.y = Math.round(Math.max(dp(4), Math.min(safe.height() - handleParams.height - dp(4),
                rawY - safe.top - dragOffsetY)));
        update(handle, handleParams);
    }

    private void snapHandle(float rawX) {
        Rect safe = safeBounds();
        int travel = Math.max(1, safe.height() - handleParams.height - dp(8));
        float position = (handleParams.y - dp(4)) / (float) travel;
        preferences.edit().putString(Preferences.SIDE, rawX < safe.centerX() ? "left" : "right")
                .putFloat(Preferences.POSITION, Math.max(0f, Math.min(1f, position))).apply();
        configureHandle();
        update(handle, handleParams);
    }

    private boolean attach(View view, WindowManager.LayoutParams layout) {
        try {
            windows.addView(view, layout);
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException failure) {
            Log.w("CapsuleOverlay", "Could not attach overlay window", failure);
            onWindowFailure.run();
            return false;
        }
    }

    private void update(View view, WindowManager.LayoutParams layout) {
        if (view.getParent() == null) return;
        try {
            windows.updateViewLayout(view, layout);
        } catch (IllegalArgumentException | SecurityException failure) {
            Log.w("CapsuleOverlay", "Could not update overlay window", failure);
            onWindowFailure.run();
        }
    }

    private void detach(View view) {
        if (view == null || view.getParent() == null) return;
        view.animate().cancel();
        try {
            windows.removeViewImmediate(view);
        } catch (IllegalArgumentException ignored) {
            // WindowManager can remove a window itself after revocation or a display change.
        }
    }
}
