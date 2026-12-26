package com.ideacapsule.app.ui;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.data.repository.CapsuleRepository.Filter;
import com.ideacapsule.app.permission.AccessSettingsActivity;
import com.ideacapsule.app.reminder.ReminderScheduler;
import com.ideacapsule.app.service.OverlayService;
import com.ideacapsule.app.speech.SpeechActivity;
import com.ideacapsule.app.util.Preferences;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class MainActivity extends AppCompatActivity {
    private static final Filter[] FILTERS = {
            Filter.ACTIVE, Filter.TODO, Filter.COMPLETED, Filter.ARCHIVED, Filter.TRASH
    };
    private static final String[] FILTER_NAMES = {"全部记录", "待办", "已完成", "归档", "回收站"};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::reload;
    private CapsuleRepository repository;
    private SharedPreferences preferences;
    private CapsuleListAdapter adapter;
    private CapsuleDialogs dialogs;
    private ManagementActions management;
    private MaterialButton overlay;
    private MaterialButton clearTrash;
    private View empty;
    private TextView emptyTitle;
    private TextView emptySubtitle;
    private Filter filter = Filter.ACTIVE;
    private String search = "";
    private int revision;
    private boolean resumed;
    private final SharedPreferences.OnSharedPreferenceChangeListener overlayListener =
            (settings, key) -> {
                if (Preferences.OVERLAY_ENABLED.equals(key)) main.postDelayed(this::updateOverlayLabel, 350);
            };

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_main);
        Insets.apply(findViewById(R.id.main_root));
        repository = IdeaCapsuleApp.repository(this);
        preferences = Preferences.get(this);
        dialogs = new CapsuleDialogs(this, repository);
        management = new ManagementActions(this, repository);
        if (savedState != null) {
            filter = Filter.values()[savedState.getInt("filter", Filter.ACTIVE.ordinal())];
            search = savedState.getString("search", "");
        }
        overlay = findViewById(R.id.main_overlay);
        clearTrash = findViewById(R.id.main_clear_trash);
        clearTrash.setOnClickListener(view -> confirmClearTrash());
        empty = findViewById(R.id.main_empty);
        emptyTitle = findViewById(R.id.main_empty_title);
        emptySubtitle = findViewById(R.id.main_empty_subtitle);
        adapter = new CapsuleListAdapter(dialogs::detail, dialogs::actions);
        RecyclerView list = findViewById(R.id.main_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        configureFilters();
        TextView searchInput = findViewById(R.id.main_search);
        searchInput.setText(search);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                search = text.toString();
                main.removeCallbacks(refresh);
                main.postDelayed(refresh, 180);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        findViewById(R.id.main_settings).setOnClickListener(view -> menu());
        findViewById(R.id.main_add).setOnClickListener(view -> dialogs.edit(null));
        findViewById(R.id.main_voice).setOnClickListener(view -> SpeechActivity.open(this));
        overlay.setOnClickListener(view -> toggleOverlay());
        preferences.registerOnSharedPreferenceChangeListener(overlayListener);
        if (savedState == null) openReminder(getIntent());
    }

    private void configureFilters() {
        ChipGroup tabs = findViewById(R.id.main_filters);
        Map<Integer, Filter> chips = new HashMap<>();
        for (int index = 0; index < FILTERS.length; index++) {
            Chip chip = new Chip(this);
            chip.setId(View.generateViewId());
            chip.setText(FILTER_NAMES[index]);
            chip.setCheckable(true);
            tabs.addView(chip);
            chips.put(chip.getId(), FILTERS[index]);
            if (filter == FILTERS[index]) tabs.check(chip.getId());
        }
        tabs.setOnCheckedStateChangeListener((group, checked) -> {
            if (checked.isEmpty()) return;
            filter = chips.get(checked.get(0));
            reload();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        repository.addListener(refresh);
        reload();
        ReminderScheduler.reschedule(this);
        if (preferences.getBoolean(Preferences.OVERLAY_ENABLED, false)
                && Settings.canDrawOverlays(this) && !OverlayService.isRunning()) {
            OverlayService.start(this, null);
            refreshOverlayLabelSoon();
        }
        updateOverlayLabel();
    }

    @Override
    protected void onPause() {
        resumed = false;
        repository.removeListener(refresh);
        main.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        preferences.unregisterOnSharedPreferenceChangeListener(overlayListener);
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putInt("filter", filter.ordinal());
        out.putString("search", search);
        super.onSaveInstanceState(out);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openReminder(intent);
    }

    private void reload() {
        int ticket = ++revision;
        Filter currentFilter = filter;
        String currentSearch = search;
        work(() -> {
            var categories = repository.categories();
            var records = repository.list(currentFilter, currentSearch, 0);
            return (Runnable) () -> {
                if (revision != ticket || !resumed) return;
                adapter.show(records, categories);
                empty.setVisibility(records.isEmpty() ? View.VISIBLE : View.GONE);
                clearTrash.setVisibility(currentFilter == Filter.TRASH && !records.isEmpty()
                        ? View.VISIBLE : View.GONE);
                if (!currentSearch.trim().isEmpty()) {
                    emptyTitle.setText("未找到匹配的胶囊");
                    emptySubtitle.setText("试试其他关键词，或切换列表。");
                } else {
                    emptyTitle.setText(R.string.main_empty_title);
                    emptySubtitle.setText(currentFilter == Filter.ACTIVE
                            ? getString(R.string.main_empty_subtitle) : "符合当前状态的胶囊会出现在这里。");
                }
            };
        }, Runnable::run);
    }

    private void confirmClearTrash() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("清空回收站")
                .setMessage("将彻底删除回收站中的全部胶囊及附件，无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> work(repository::purgeTrash, count -> {
                    if (count > 0) toast("已清空回收站，删除 " + count + " 条");
                }))
                .show();
    }

    private void toggleOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            preferences.edit().putBoolean(Preferences.OVERLAY_ENABLED, true).apply();
            new MaterialAlertDialogBuilder(this)
                    .setTitle("开启悬浮手柄")
                    .setMessage("允许随手胶囊显示在其他应用上层，即可在当前应用中展开记录面板。")
                    .setNegativeButton("取消", (dialog, which) ->
                            preferences.edit().putBoolean(Preferences.OVERLAY_ENABLED, false).apply())
                    .setOnCancelListener(dialog ->
                            preferences.edit().putBoolean(Preferences.OVERLAY_ENABLED, false).apply())
                    .setPositiveButton("前往设置", (dialog, which) -> AccessSettingsActivity.openOverlayPermission(this))
                    .show();
            return;
        }
        if (OverlayService.isRunning()) {
            preferences.edit().putBoolean(Preferences.OVERLAY_ENABLED, false).apply();
            OverlayService.stop(this);
        } else {
            preferences.edit().putBoolean(Preferences.OVERLAY_ENABLED, true).apply();
            if (!OverlayService.start(this, null)) toast("暂时无法启动悬浮手柄，请检查权限");
        }
        refreshOverlayLabelSoon();
    }

    private void refreshOverlayLabelSoon() {
        main.postDelayed(this::updateOverlayLabel, 400);
        main.postDelayed(this::updateOverlayLabel, 1500);
    }

    private void updateOverlayLabel() {
        if (isDestroyed()) return;
        overlay.setText(OverlayService.isRunning() ? "悬浮手柄已开启 · 点击关闭" : getString(R.string.main_overlay_off));
    }

    /** Shows a Snackbar with an undo action; used for moving a capsule to the trash. */
    void undoable(String message, String actionLabel, Runnable undo) {
        Snackbar bar = Snackbar.make(findViewById(R.id.main_root), message, Snackbar.LENGTH_LONG);
        bar.setAction(actionLabel, view -> undo.run());
        bar.show();
    }

    private void menu() {
        String[] items = {"权限与 ColorOS", "悬浮手柄与外观", "分类管理", "备份与恢复"};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.main_settings).setItems(items, (dialog, which) -> {
            switch (which) {
                case 0 -> startActivity(new Intent(this, AccessSettingsActivity.class));
                case 1 -> management.appearance();
                case 2 -> management.categories();
                case 3 -> management.backup();
                default -> throw new IllegalArgumentException();
            }
        }).show();
    }

    private void openReminder(Intent intent) {
        String id = intent.getStringExtra(ReminderScheduler.EXTRA_CAPSULE_ID);
        if (id != null) work(() -> repository.get(id), capsule -> {
            if (capsule != null) dialogs.detail(capsule);
            else toast("这条胶囊已不可用");
        });
    }

    <T> void work(Callable<T> task, Consumer<T> complete) {
        repository.executor().execute(() -> {
            try {
                T result = task.call();
                main.post(() -> {
                    if (!isFinishing() && !isDestroyed()) complete.accept(result);
                });
            } catch (Exception failure) {
                android.util.Log.w("IdeaCapsule", "Local operation failed", failure);
                main.post(() -> {
                    if (!isFinishing() && !isDestroyed()) toast("操作未完成，请检查文件、权限或记录状态后重试");
                });
            }
        });
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
