package com.ideacapsule.app.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.data.repository.CapsuleRepository.Action;
import com.ideacapsule.app.permission.AccessSettingsActivity;
import com.ideacapsule.app.reminder.ReminderScheduler;
import com.ideacapsule.app.sharing.AttachmentFiles;
import com.ideacapsule.app.util.Preferences;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

final class CapsuleDialogs {
    private final MainActivity activity;
    private final CapsuleRepository repository;

    CapsuleDialogs(MainActivity activity, CapsuleRepository repository) {
        this.activity = activity;
        this.repository = repository;
    }

    void detail(Capsule summary) {
        activity.work(() -> {
            Capsule current = repository.get(summary.id);
            List<Attachment> attachments = repository.attachments(summary.id);
            return (Runnable) () -> {
                if (current != null) showDetail(current, attachments);
            };
        }, Runnable::run);
    }

    private void showDetail(Capsule capsule, List<Attachment> attachments) {
        LinearLayout content = body(activity);
        TextView text = new TextView(activity);
        text.setText(capsule.content.trim().isEmpty() ? "无正文" : capsule.content);
        text.setTextIsSelectable(true);
        text.setTextSize(16);
        content.addView(text);
        TextView date = new TextView(activity);
        date.setText(activity.getString(R.string.main_created_at, formatTime(capsule.createdAt)));
        date.setPadding(0, dp(activity, 12), 0, 0);
        content.addView(date);
        if (capsule.reminderTime != null) {
            TextView reminder = new TextView(activity);
            reminder.setText(activity.getString(R.string.main_reminder_at, formatTime(capsule.reminderTime)));
            content.addView(reminder);
        }
        for (Attachment attachment : attachments) {
            MaterialButton button = new MaterialButton(activity);
            button.setText(activity.getString(R.string.main_open_attachment, attachment.fileName));
            button.setOnClickListener(view -> attempt(() -> AttachmentFiles.open(activity, attachment)));
            content.addView(button);
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(capsule.title.trim().isEmpty() ? "胶囊详情" : capsule.title)
                .setView(scroll(activity, content))
                .setNegativeButton("关闭", null)
                .setNeutralButton("更多操作", (dialog, which) -> actions(capsule))
                .setPositiveButton(capsule.deleted ? "恢复" : "编辑", (dialog, which) -> {
                    if (capsule.deleted) change(capsule, Action.RESTORE);
                    else edit(capsule);
                })
                .show();
    }

    void edit(Capsule current) {
        activity.work(repository::categories, all -> showEditor(current, all));
    }

    private void showEditor(Capsule current, List<Category> categories) {
        Capsule draft = new Capsule();
        if (current != null) {
            draft.id = current.id;
            draft.color = current.color;
            draft.reminderTime = current.reminderTime;
            draft.categoryId = current.categoryId;
        }
        LinearLayout body = body(activity);
        TextInputEditText title = addEdit(body, "标题（可选）", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 1);
        TextInputEditText note = addEdit(body, "正文", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 4);
        if (current != null) {
            title.setText(current.title);
            note.setText(current.content);
        }
        MaterialButton category = new MaterialButton(activity);
        body.addView(category);
        String[] categoryNames = new String[categories.size()];
        for (int index = 0; index < categories.size(); index++) {
            Category item = categories.get(index);
            categoryNames[index] = item.name;
            if (item.id.equals(draft.categoryId)) {
                category.setText(activity.getString(R.string.main_category_name, item.name));
            }
        }
        if (category.getText().length() == 0) category.setText("分类 · 普通记录");
        category.setOnClickListener(view -> new MaterialAlertDialogBuilder(activity).setTitle("选择分类")
                .setItems(categoryNames, (dialog, which) -> {
                    Category selection = categories.get(which);
                    draft.categoryId = selection.id;
                    category.setText(activity.getString(R.string.main_category_name, selection.name));
                }).show());
        MaterialSwitch todo = new MaterialSwitch(activity);
        todo.setMinHeight(dp(activity, 48));
        todo.setText("待办事项");
        todo.setChecked(current != null && current.type == Capsule.TYPE_TODO);
        body.addView(todo);

        MaterialButton reminder = new MaterialButton(activity);
        updateReminderButton(reminder, draft.reminderTime);
        reminder.setOnClickListener(view -> new MaterialAlertDialogBuilder(activity)
                .setTitle("提醒")
                .setItems(new String[]{"选择日期和时间", "清除提醒"}, (dialog, which) -> {
                    if (which == 0) pickReminder(draft, reminder);
                    else {
                        draft.reminderTime = null;
                        updateReminderButton(reminder, null);
                    }
                }).show());
        body.addView(reminder);
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(current == null ? "新建胶囊" : "编辑胶囊")
                .setView(scroll(activity, body))
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(opened -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            draft.title = title.getText() == null ? "" : title.getText().toString().trim();
            draft.content = note.getText() == null ? "" : note.getText().toString().trim();
            if (draft.title.trim().isEmpty() && draft.content.trim().isEmpty()
                    && (current == null || !current.content.trim().isEmpty() || !current.title.trim().isEmpty())) {
                note.setError("请输入文字");
                note.requestFocus();
                return;
            }
            draft.type = todo.isChecked() ? Capsule.TYPE_TODO : Capsule.TYPE_NOTE;
            view.setEnabled(false);
            activity.work(() -> {
                try {
                    repository.save(draft);
                    return true;
                } catch (RuntimeException failure) {
                    android.util.Log.w("CapsuleDialogs", "Could not save capsule", failure);
                    return false;
                }
            }, saved -> {
                if (saved) {
                    dialog.dismiss();
                    activity.toast("胶囊已保存");
                    promptExactAlarm(draft.reminderTime);
                } else {
                    view.setEnabled(true);
                    activity.toast("保存失败，请重试");
                }
            });
        }));
        note.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
    }

    private void pickReminder(Capsule draft, MaterialButton button) {
        Calendar initial = Calendar.getInstance();
        if (draft.reminderTime != null) initial.setTimeInMillis(draft.reminderTime);
        DatePickerDialog dates = new DatePickerDialog(activity, (picker, year, month, day) -> {
            TimePickerDialog times = new TimePickerDialog(activity, (clock, hour, minute) -> {
                Calendar selected = Calendar.getInstance();
                selected.clear();
                selected.set(year, month, day, hour, minute);
                if (selected.getTimeInMillis() <= System.currentTimeMillis()) {
                    activity.toast("请选择将来的提醒时间");
                    return;
                }
                draft.reminderTime = selected.getTimeInMillis();
                updateReminderButton(button, draft.reminderTime);
            }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true);
            times.show();
        }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH));
        dates.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        dates.show();
    }

    private void updateReminderButton(MaterialButton button, Long time) {
        button.setText(time == null ? "设置提醒" : activity.getString(R.string.main_label_value, "提醒", formatTime(time)));
    }

    void actions(Capsule capsule) {
        List<String> labels = new ArrayList<>();
        List<Runnable> operations = new ArrayList<>();
        if (capsule.deleted) {
            add(labels, operations, "恢复胶囊", () -> change(capsule, Action.RESTORE));
            add(labels, operations, "彻底删除", () -> confirmPurge(capsule));
        } else {
            add(labels, operations, "编辑", () -> edit(capsule));
            add(labels, operations, "复制文字", () -> copy(capsule));
            add(labels, operations, "分享", () -> activity.work(() -> repository.attachments(capsule.id),
                    attachments -> attempt(() -> AttachmentFiles.share(activity, capsule, attachments))));
            add(labels, operations, capsule.pinned ? "取消置顶" : "置顶", () -> change(capsule, Action.TOGGLE_PIN));
            add(labels, operations, capsule.type == Capsule.TYPE_TODO ? "转为普通记录" : "转为待办",
                    () -> change(capsule, Action.TOGGLE_TODO));
            if (capsule.type == Capsule.TYPE_TODO) {
                add(labels, operations, capsule.completed ? "标为待完成" : "完成待办",
                        () -> change(capsule, Action.TOGGLE_COMPLETE));
                add(labels, operations, capsule.urgent ? "取消紧急" : "标为紧急",
                        () -> change(capsule, Action.TOGGLE_URGENT));
            }
            add(labels, operations, capsule.archived ? "取消归档" : "归档",
                    () -> change(capsule, capsule.archived ? Action.UNARCHIVE : Action.ARCHIVE));
            add(labels, operations, "移至回收站", () -> change(capsule, Action.DELETE));
        }
        new MaterialAlertDialogBuilder(activity).setTitle("胶囊操作")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> operations.get(which).run()).show();
    }

    private void confirmPurge(Capsule capsule) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle("彻底删除胶囊")
                .setMessage("删除后无法恢复，胶囊中的附件也会一并删除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("彻底删除", (dialog, which) -> activity.work(
                        () -> repository.purge(capsule.id),
                        removed -> activity.toast(removed ? "已彻底删除" : "这条胶囊已不在回收站")))
                .show();
    }

    private void promptExactAlarm(Long reminderTime) {
        if (reminderTime == null || ReminderScheduler.canScheduleExact(activity)) return;
        android.content.SharedPreferences preferences = Preferences.get(activity);
        if (preferences.getBoolean(Preferences.EXACT_REMINDER_PROMPTED, false)) return;
        preferences.edit().putBoolean(Preferences.EXACT_REMINDER_PROMPTED, true).apply();
        new MaterialAlertDialogBuilder(activity)
                .setTitle("开启精确提醒")
                .setMessage("未开启精确提醒时，提醒可能延迟几分钟送达。可在系统设置中为随手胶囊开启「闹钟和提醒」。")
                .setNegativeButton("暂不开启", null)
                .setPositiveButton("去开启", (ignored, which) ->
                        AccessSettingsActivity.openExactAlarmSettings(activity))
                .show();
    }

    private void change(Capsule capsule, Action action) {
        activity.work(() -> {
            repository.updateState(capsule.id, action);
            return action;
        }, result -> {
            if (result == Action.DELETE) {
                activity.undoable("已移至回收站", "撤销", () -> undoDelete(capsule.id));
            }
            if (result == Action.RESTORE) activity.toast("胶囊已恢复");
        });
    }

    private void undoDelete(String id) {
        activity.work(() -> {
            Capsule capsule = repository.get(id);
            if (capsule == null || !capsule.deleted) return false;
            repository.updateState(id, Action.RESTORE);
            return true;
        }, restored -> activity.toast(restored ? "胶囊已恢复" : "无法恢复，胶囊可能已被彻底删除"));
    }

    private void copy(Capsule capsule) {
        ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        String text = capsule.title.trim().isEmpty() ? capsule.content
                : capsule.content.trim().isEmpty() ? capsule.title : capsule.title + "\n" + capsule.content;
        if (text.trim().isEmpty()) {
            activity.toast("这条胶囊没有可复制的文字");
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("胶囊", text));
        if (android.os.Build.VERSION.SDK_INT < 33) activity.toast("已复制");
    }

    private void attempt(ThrowingAction action) {
        try {
            action.run();
        } catch (Exception failure) {
            activity.toast("无法打开或分享此附件");
        }
    }

    private interface ThrowingAction { void run() throws Exception; }

    private static void add(List<String> labels, List<Runnable> operations, String label, Runnable operation) {
        labels.add(label);
        operations.add(operation);
    }

    static LinearLayout body(Context context) {
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(context, 22);
        body.setPadding(padding, dp(context, 12), padding, dp(context, 8));
        return body;
    }

    static ScrollView scroll(Context context, LinearLayout body) {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    static TextInputEditText addEdit(LinearLayout body, String label, int type, int lines) {
        TextInputLayout field = new TextInputLayout(body.getContext(), null,
                com.google.android.material.R.attr.textInputOutlinedStyle);
        field.setHint(label);
        TextInputEditText editor = new TextInputEditText(field.getContext());
        editor.setInputType(type);
        editor.setMinLines(lines);
        editor.setMaxLines(lines == 1 ? 1 : 10);
        if (lines > 1) editor.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        field.addView(editor);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(body.getContext(), 10);
        body.addView(field, params);
        return editor;
    }

    static int dp(Context context, int units) {
        return Math.round(units * context.getResources().getDisplayMetrics().density);
    }

    private static String formatTime(long millis) {
        return DateFormat.getDateTimeInstance().format(new Date(millis));
    }
}
