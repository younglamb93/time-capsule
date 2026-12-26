package com.ideacapsule.app.permission;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import com.ideacapsule.app.R;
import com.ideacapsule.app.accessibility.VolumeKeyService;
import com.ideacapsule.app.reminder.ReminderScheduler;
import com.ideacapsule.app.ui.Insets;
import com.ideacapsule.app.util.Preferences;

public final class AccessSettingsActivity extends AppCompatActivity {
    private SharedPreferences preferences;
    private LinearLayout content;
    private ActivityResultLauncher<String> request;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = Preferences.get(this);
        request = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> refresh());
        ScrollView page = new ScrollView(this);
        page.setBackgroundColor(getColor(R.color.capsule_background));
        page.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(24));
        page.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(page);
        Insets.apply(page);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        if (content == null) return;
        content.removeAllViews();
        MaterialButton back = new MaterialButton(this);
        back.setText("返回");
        back.setOnClickListener(view -> finish());
        content.addView(back, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        heading("权限与 ColorOS", 25);
        description("按需开启。悬浮窗、麦克风或无障碍权限关闭时，仍可在主界面记录。");

        row("显示在其他应用上层", Settings.canDrawOverlays(this), "用于侧边手柄和浮动记录面板。",
                () -> openOverlayPermission(this));
        NotificationManager notifications = getSystemService(NotificationManager.class);
        row("通知", notifications != null && notifications.areNotificationsEnabled(),
                "用于提醒及悬浮服务状态。", this::notifications);
        row("麦克风", checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                "仅在启动语音输入或录音时使用。", () -> permission(Manifest.permission.RECORD_AUDIO, false));
        row("精确提醒", ReminderScheduler.canScheduleExact(this),
                "关闭时使用系统非精确提醒，可能延迟。", this::exact);
        row("无障碍快捷键服务", keysGranted(),
                "仅用于识别系统转发的音量键，不读取界面内容。",
                () -> launch(this, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        PowerManager power = getSystemService(PowerManager.class);
        row("电池优化豁免", power != null && power.isIgnoringBatteryOptimizations(getPackageName()),
                "可在系统电池设置中查看。ColorOS 后台策略仍需单独配置。",
                () -> launch(this, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));

        heading("按键与开机", 20);
        toggle("允许开机恢复悬浮手柄", Preferences.AUTO_BOOT, false);
        toggle("启用音量键快捷操作", Preferences.KEYS_ENABLED, false);
        description("短按保持系统音量调节，长按和双击也可能调整音量。仅处理系统实际转发的音量键。");
        key("音量加长按", Preferences.KEY_UP_LONG, VolumeKeyService.ACTION_SHOW);
        key("音量减长按", Preferences.KEY_DOWN_LONG, VolumeKeyService.ACTION_VOICE);
        key("音量加双击", Preferences.KEY_UP_DOUBLE, VolumeKeyService.ACTION_NEW);
        key("音量减双击", Preferences.KEY_DOWN_DOUBLE, VolumeKeyService.ACTION_NEW);

        heading("ColorOS 手动配置", 20);
        description("在系统设置搜索「自启动」「后台耗电管理」，允许时间胶囊自启动和后台活动。"
                + "在最近任务中找到时间胶囊，打开卡片菜单并锁定。各版本入口名称可能不同，应用无法读取这些开关。");
        MaterialButton details = new MaterialButton(this);
        details.setText("打开应用详情");
        details.setOnClickListener(view -> appDetails(this));
        content.addView(details);
    }

    private void row(String title, boolean granted, String info, Runnable open) {
        MaterialButton button = new MaterialButton(this);
        button.setText(getString(R.string.main_label_value, title, getString(
                granted ? R.string.main_permitted : R.string.main_not_permitted)));
        button.setOnClickListener(view -> open.run());
        content.addView(button);
        description(info);
    }

    private void toggle(String label, String key, boolean initial) {
        MaterialSwitch button = new MaterialSwitch(this);
        button.setText(label);
        button.setMinHeight(dp(48));
        button.setChecked(preferences.getBoolean(key, initial));
        button.setOnCheckedChangeListener((view, checked) -> preferences.edit().putBoolean(key, checked).apply());
        content.addView(button);
    }

    private void key(String gesture, String key, String initial) {
        String[] actions = {VolumeKeyService.ACTION_OFF, VolumeKeyService.ACTION_SHOW,
                VolumeKeyService.ACTION_NEW, VolumeKeyService.ACTION_VOICE};
        String[] labels = {"关闭", "展开面板", "新建文字胶囊", "打开语音记录"};
        MaterialButton button = new MaterialButton(this);
        String active = preferences.getString(key, initial);
        int selected = 0;
        for (int index = 0; index < actions.length; index++) {
            if (actions[index].equals(active)) selected = index;
        }
        button.setText(getString(R.string.main_label_value, gesture, labels[selected]));
        int checked = selected;
        button.setOnClickListener(view -> new MaterialAlertDialogBuilder(this)
                .setTitle(gesture)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    preferences.edit().putString(key, actions[which]).apply();
                    dialog.dismiss();
                    refresh();
                }).setNegativeButton("取消", null).show());
        content.addView(button);
    }

    private boolean keysGranted() {
        AccessibilityManager manager = getSystemService(AccessibilityManager.class);
        if (manager == null) return false;
        ComponentName expected = new ComponentName(this, VolumeKeyService.class);
        for (AccessibilityServiceInfo service : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (expected.equals(ComponentName.unflattenFromString(service.getId()))) return true;
        }
        return false;
    }

    private void permission(String name, boolean notification) {
        if (checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) {
            if (notification) openNotificationSettings();
            else appDetails(this);
            return;
        }
        String askedKey = "asked_" + name;
        if (preferences.getBoolean(askedKey, false) && !shouldShowRequestPermissionRationale(name)) {
            if (notification) openNotificationSettings();
            else appDetails(this);
        } else {
            preferences.edit().putBoolean(askedKey, true).apply();
            request.launch(name);
        }
    }

    private void notifications() {
        if (Build.VERSION.SDK_INT >= 33) permission(Manifest.permission.POST_NOTIFICATIONS, true);
        else openNotificationSettings();
    }

    private void openNotificationSettings() {
        launch(this, new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private void exact() {
        openExactAlarmSettings(this);
    }

    public static void openExactAlarmSettings(Context context) {
        if (Build.VERSION.SDK_INT >= 31) {
            launch(context, new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, appUri(context)));
        } else {
            Toast.makeText(context, "系统已允许精确提醒", Toast.LENGTH_SHORT).show();
        }
    }

    private void heading(String text, int size) {
        TextView label = new TextView(this);
        label.setPadding(0, dp(14), 0, dp(6));
        label.setText(text);
        label.setTextColor(getColor(R.color.capsule_text));
        label.setTextSize(size);
        label.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        label.setAccessibilityHeading(true);
        content.addView(label);
    }

    private void description(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(getColor(R.color.capsule_muted));
        label.setTextSize(14);
        label.setPadding(0, dp(3), 0, dp(9));
        content.addView(label);
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    public static void openOverlayPermission(Context context) {
        launch(context, new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, appUri(context)));
    }

    private static void appDetails(Context context) {
        launch(context, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri(context)));
    }

    private static Uri appUri(Context context) {
        return Uri.fromParts("package", context.getPackageName(), null);
    }

    private static void launch(Context context, Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException failure) {
            Toast.makeText(context, "系统未提供此入口，请从系统设置中查找", Toast.LENGTH_LONG).show();
        }
    }
}
