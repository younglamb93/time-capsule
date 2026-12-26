package com.ideacapsule.app.ui;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.InputType;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import com.ideacapsule.app.backup.BackupManager;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Category;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.util.Preferences;

import java.util.Locale;

final class ManagementActions {
    private static final int[] THEME_MODES = {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
    };
    private final MainActivity activity;
    private final CapsuleRepository repository;
    private final SharedPreferences preferences;
    private final ActivityResultLauncher<String> json;
    private final ActivityResultLauncher<String> markdown;
    private final ActivityResultLauncher<String[]> restore;

    ManagementActions(MainActivity activity, CapsuleRepository repository) {
        this.activity = activity;
        this.repository = repository;
        preferences = Preferences.get(activity);
        json = activity.registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
            if (uri == null) return;
            activity.work(() -> {
                BackupManager.exportJson(activity.getApplicationContext(), uri, repository);
                return "JSON 备份已导出";
            }, activity::toast);
        });
        markdown = activity.registerForActivityResult(new ActivityResultContracts.CreateDocument("text/markdown"), uri -> {
            if (uri == null) return;
            activity.work(() -> {
                BackupManager.exportMarkdown(activity.getApplicationContext(), uri, repository);
                return "Markdown 已导出";
            }, activity::toast);
        });
        restore = activity.registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri == null) return;
            new MaterialAlertDialogBuilder(activity).setTitle("合并备份")
                    .setMessage("导入备份中的新胶囊。相同 ID 的胶囊会保留设备上的现有版本。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("导入", (dialog, which) -> activity.work(
                            () -> BackupManager.importJson(activity.getApplicationContext(), uri, repository),
                            result -> activity.toast("新增 " + result.inserted + " 条，跳过 " + result.duplicates + " 条重复记录")))
                    .show();
        });
    }

    void backup() {
        new MaterialAlertDialogBuilder(activity)
                .setTitle("备份与恢复")
                .setItems(new String[]{"导出 JSON 完整备份", "导出 Markdown 文本", "从 JSON 备份恢复"}, (dialog, which) -> {
                    switch (which) {
                        case 0 -> json.launch("IdeaCapsule-" + java.time.LocalDate.now() + ".json");
                        case 1 -> markdown.launch("IdeaCapsule-" + java.time.LocalDate.now() + ".md");
                        case 2 -> restore.launch(new String[]{"application/json", "text/plain", "application/octet-stream"});
                        default -> throw new IllegalArgumentException();
                    }
                }).show();
    }

    void categories() {
        activity.work(repository::categories, categories -> {
            LinearLayout body = CapsuleDialogs.body(activity);
            for (Category category : categories) {
                MaterialButton item = new MaterialButton(activity);
                item.setText(category.name);
                item.setIconTint(android.content.res.ColorStateList.valueOf(category.color));
                item.setIconResource(com.ideacapsule.app.R.drawable.ic_capsule);
                body.addView(item);
            }
            AlertDialog dialog = new MaterialAlertDialogBuilder(activity).setTitle("分类管理")
                    .setView(CapsuleDialogs.scroll(activity, body))
                    .setPositiveButton("新建分类", (ignored, which) -> editCategory(null))
                    .setNegativeButton("关闭", null).create();
            for (int index = 0; index < categories.size(); index++) {
                Category category = categories.get(index);
                body.getChildAt(index).setOnClickListener(view -> {
                    dialog.dismiss();
                    editCategory(category);
                });
            }
            dialog.show();
        });
    }

    private void editCategory(Category previous) {
        LinearLayout body = CapsuleDialogs.body(activity);
        TextInputEditText name = CapsuleDialogs.addEdit(body, "名称", InputType.TYPE_CLASS_TEXT, 1);
        TextInputEditText color = CapsuleDialogs.addEdit(body, "颜色（#RRGGBB）", InputType.TYPE_CLASS_TEXT, 1);
        color.setText(hex(previous == null ? Preferences.DEFAULT_HANDLE_COLOR : previous.color));
        if (previous != null) name.setText(previous.name);
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(previous == null ? "新建分类" : "编辑分类")
                .setView(body)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        if (previous != null && !Category.DEFAULT_ID.equals(previous.id)) {
            dialog.setButton(AlertDialog.BUTTON_NEUTRAL, "删除分类",
                    (ignored, which) -> confirmRemoveCategory(previous, dialog));
        }
        dialog.setOnShowListener(opened -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String label = String.valueOf(name.getText()).trim();
            if (label.isEmpty() || label.length() > 32) {
                name.setError("请输入 1 至 32 个字符");
                return;
            }
            Integer chosenColor = readColor(color);
            if (chosenColor == null) return;
            Category category = new Category();
            if (previous != null) category.id = previous.id;
            category.name = label;
            category.color = chosenColor;
            view.setEnabled(false);
            activity.work(() -> {
                try {
                    repository.saveCategory(category);
                    return true;
                } catch (RuntimeException failure) {
                    return false;
                }
            }, saved -> {
                if (saved) {
                    dialog.dismiss();
                    categories();
                } else {
                    view.setEnabled(true);
                    name.setError("无法保存分类，请检查名称是否已存在");
                }
            });
        }));
        dialog.show();
    }

    private void confirmRemoveCategory(Category category, AlertDialog editor) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle("删除分类")
                .setMessage("删除「" + category.name + "」后，归属于它的胶囊会保留并变为未分类。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (ignored, which) -> activity.work(
                        () -> repository.removeCategory(category.id),
                        removed -> {
                            if (!removed) {
                                activity.toast("无法删除这个分类");
                                return;
                            }
                            editor.dismiss();
                            activity.toast("已删除分类");
                            categories();
                        }))
                .show();
    }

    void appearance() {
        LinearLayout body = CapsuleDialogs.body(activity);
        int[] chosenTheme = {preferences.getInt(Preferences.THEME, THEME_MODES[0])};
        MaterialButton theme = new MaterialButton(activity);
        theme.setText(themeLabel(chosenTheme[0]));
        body.addView(theme);
        theme.setOnClickListener(view -> new MaterialAlertDialogBuilder(activity).setTitle("应用外观")
                .setItems(new String[]{"跟随系统", "浅色", "深色"}, (dialog, which) -> {
                    chosenTheme[0] = THEME_MODES[which];
                    theme.setText(themeLabel(chosenTheme[0]));
                }).show());
        MaterialButton trigger = new MaterialButton(activity);
        String[] triggerLabels = {"侧边栏", "下拉控制中心按钮"};
        String[] triggerValues = {"handle", "tile"};
        int[] chosenTrigger = {"tile".equals(preferences.getString(Preferences.TRIGGER_MODE, "handle")) ? 1 : 0};
        trigger.setText(activity.getString(R.string.main_label_value, "呼出方式", triggerLabels[chosenTrigger[0]]));
        body.addView(trigger);
        trigger.setOnClickListener(view -> new MaterialAlertDialogBuilder(activity).setTitle("呼出方式")
                .setSingleChoiceItems(new String[]{"侧边栏（长按手柄可拖动位置）", "下拉控制中心按钮"},
                        chosenTrigger[0], (dialog, which) -> {
                            chosenTrigger[0] = which;
                            trigger.setText(activity.getString(R.string.main_label_value, "呼出方式", triggerLabels[which]));
                            dialog.dismiss();
                        }).setNegativeButton("取消", null).show());
        MaterialSwitch keepOpen = new MaterialSwitch(activity);
        keepOpen.setText("保存后继续写（不关闭面板）");
        keepOpen.setMinHeight(CapsuleDialogs.dp(activity, 48));
        keepOpen.setChecked(preferences.getBoolean(Preferences.KEEP_OPEN_AFTER_SAVE, false));
        body.addView(keepOpen);
        MaterialSwitch autoHide = new MaterialSwitch(activity);
        autoHide.setText("侧边手柄不用时自动隐藏");
        autoHide.setMinHeight(CapsuleDialogs.dp(activity, 48));
        autoHide.setChecked(preferences.getBoolean(Preferences.AUTO_HIDE_HANDLE, true));
        body.addView(autoHide);
        MaterialSwitch left = new MaterialSwitch(activity);
        left.setText("手柄显示在左侧");
        left.setMinHeight(CapsuleDialogs.dp(activity, 48));
        left.setChecked("left".equals(preferences.getString(Preferences.SIDE, "right")));
        body.addView(left);
        TextInputEditText color = CapsuleDialogs.addEdit(body, "手柄颜色（#RRGGBB）", InputType.TYPE_CLASS_TEXT, 1);
        color.setText(hex(preferences.getInt(Preferences.HANDLE_COLOR, Preferences.DEFAULT_HANDLE_COLOR)));
        SeekBar alpha = slider(body, "不透明度", 25, 100, preferences.getInt(Preferences.HANDLE_ALPHA, 80), "%");
        SeekBar width = slider(body, "宽度", 8, 28, preferences.getInt(Preferences.HANDLE_WIDTH, 12), " dp");
        SeekBar height = slider(body, "高度", 52, 148, preferences.getInt(Preferences.HANDLE_HEIGHT, 84), " dp");
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity).setTitle("悬浮手柄与外观")
                .setView(CapsuleDialogs.scroll(activity, body))
                .setNegativeButton("取消", null).setPositiveButton("应用", null).create();
        dialog.setOnShowListener(opened -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Integer chosenColor = readColor(color);
            if (chosenColor == null) return;
            preferences.edit()
                    .putString(Preferences.SIDE, left.isChecked() ? "left" : "right")
                    .putInt(Preferences.HANDLE_COLOR, chosenColor)
                    .putInt(Preferences.HANDLE_ALPHA, alpha.getProgress())
                    .putInt(Preferences.HANDLE_WIDTH, width.getProgress())
                    .putInt(Preferences.HANDLE_HEIGHT, height.getProgress())
                    .putInt(Preferences.THEME, chosenTheme[0])
                    .putString(Preferences.TRIGGER_MODE, triggerValues[chosenTrigger[0]])
                    .putBoolean(Preferences.KEEP_OPEN_AFTER_SAVE, keepOpen.isChecked())
                    .putBoolean(Preferences.AUTO_HIDE_HANDLE, autoHide.isChecked())
                    .apply();
            dialog.dismiss();
            AppCompatDelegate.setDefaultNightMode(chosenTheme[0]);
        }));
        dialog.show();
    }

    private SeekBar slider(LinearLayout body, String label, int minimum, int maximum, int value, String unit) {
        TextView text = new TextView(activity);
        body.addView(text);
        SeekBar slider = new SeekBar(activity);
        slider.setMax(maximum);
        slider.setMin(minimum);
        slider.setProgress(value);
        slider.setMinHeight(CapsuleDialogs.dp(activity, 42));
        slider.setContentDescription(label);
        text.setText(activity.getString(R.string.main_slider_value, label, slider.getProgress(), unit));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                text.setText(activity.getString(R.string.main_slider_value, label, progress, unit));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        body.addView(slider);
        return slider;
    }

    private static String themeLabel(int value) {
        return switch (value) {
            case AppCompatDelegate.MODE_NIGHT_YES -> "外观 · 深色";
            case AppCompatDelegate.MODE_NIGHT_NO -> "外观 · 浅色";
            default -> "外观 · 跟随系统";
        };
    }

    private static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0x00FFFFFF);
    }

    private static Integer readColor(TextInputEditText field) {
        String value = String.valueOf(field.getText()).trim();
        if (value.matches("#[0-9a-fA-F]{6}")) return Color.parseColor(value);
        field.setError("请输入 #RRGGBB，例如 #137D68");
        return null;
    }
}
