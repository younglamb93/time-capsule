package com.ideacapsule.app.overlay;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputLayout;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.data.repository.CapsuleRepository.Action;
import com.ideacapsule.app.data.repository.CapsuleRepository.Filter;
import com.ideacapsule.app.sharing.AttachmentFiles;
import com.ideacapsule.app.util.Preferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

final class OverlayPanel {
    private enum Mode { LIST, EDITOR }

    private static final String DRAFT_TITLE = "overlay_draft_title";
    private static final int RECENT_LIMIT = 40;
    private static final long DETAIL_SAVE_DELAY = 500L;
    private final Context context;
    private final CapsuleRepository repository;
    private final SharedPreferences preferences;
    private final OverlayController controller;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LayoutInflater inflater;
    private final OverlayPanelFrame frame;
    private final TextView heading;
    private final MaterialButton headerAction;
    private final FrameLayout body;
    private final Runnable dataChanged = this::refresh;
    private final Runnable draftTask = this::persistDraft;
    private Mode mode = Mode.LIST;
    private boolean closed;
    private boolean trash;
    private boolean dragActive;
    private boolean orderChanged;
    private boolean draftSaved;
    private int maxHeight;
    private int readGeneration;
    private OverlayCapsuleAdapter adapter;
    private OverlayListView items;
    private TextView empty;
    private ItemTouchHelper dragHelper;
    private Capsule detail;
    private Capsule editing;
    private EditText detailTitle;
    private EditText detailContent;
    private TextWatcher detailWatcher;
    private List<Attachment> detailAttachments = List.of();
    private final Runnable detailSaveTask = this::saveDetailEdits;
    private EditText titleInput;
    private EditText contentInput;
    private Spinner categoryInput;
    private MaterialButton editorSave;
    private List<Category> categoryChoices = List.of();
    private Map<String, Category> categories = Map.of();

    // WindowManager attaches the root with its own window layout parameters.
    @SuppressLint("InflateParams")
    OverlayPanel(Context context, CapsuleRepository repository, SharedPreferences preferences,
            OverlayController controller) {
        this.context = context;
        this.repository = repository;
        this.preferences = preferences;
        this.controller = controller;
        inflater = LayoutInflater.from(context);
        frame = (OverlayPanelFrame) inflater.inflate(R.layout.overlay_panel, null);
        heading = frame.findViewById(R.id.overlay_heading);
        body = frame.findViewById(R.id.overlay_body);
        headerAction = frame.findViewById(R.id.overlay_header_action);
        frame.findViewById(R.id.overlay_close_button).setOnClickListener(view -> controller.closePanel());
        frame.configure(controller::closePanel, this::back, this::showKeyboard);
    }

    OverlayPanelFrame frame() {
        return frame;
    }

    /** An expanded record keeps inline editors focusable so the keyboard can open when text is tapped. */
    boolean isEditing() {
        return mode == Mode.EDITOR || detail != null;
    }

    boolean wantsKeyboard() {
        return mode == Mode.EDITOR;
    }

    void setGeometry(boolean left, int maxHeight) {
        this.maxHeight = maxHeight;
        frame.setGeometry(left, maxHeight);
        if (items != null) items.setMaxHeight(listMaxHeight());
    }

    void start(boolean editor) {
        repository.addListener(dataChanged);
        if (editor) openEditor(null);
        else showList(false);
    }

    void close() {
        if (closed) return;
        persistDraft();
        flushDetailSave();
        hideKeyboard();
        closed = true;
        repository.removeListener(dataChanged);
        main.removeCallbacks(draftTask);
        clearBody();
    }

    void refresh() {
        if (closed || dragActive) return;
        // An expanded record stays live while the user types; its own actions reload it explicitly.
        if (mode == Mode.LIST && detail == null) loadList();
    }

    private void showList(boolean showTrash) {
        flushDetailSave();
        detail = null;
        detailTitle = null;
        detailContent = null;
        detailWatcher = null;
        detailAttachments = List.of();
        transition(Mode.LIST);
        trash = showTrash;
        heading.setText(trash ? R.string.overlay_trash : R.string.overlay_recent);
        headerAction.setText(trash ? R.string.overlay_back : R.string.overlay_trash);
        headerAction.setOnClickListener(view -> showList(!trash));
        View list = inflater.inflate(R.layout.overlay_list, body, false);
        body.addView(list);
        empty = list.findViewById(R.id.overlay_empty);
        empty.setOnClickListener(view -> loadList());
        items = list.findViewById(R.id.overlay_items);
        items.setMaxHeight(listMaxHeight());
        items.setLayoutManager(new LinearLayoutManager(context));
        adapter = new OverlayCapsuleAdapter(context, capsule -> expand(capsule.id), this::bindExpanded);
        items.setAdapter(adapter);
        list.findViewById(R.id.overlay_list_actions).setVisibility(trash ? View.GONE : View.VISIBLE);
        list.findViewById(R.id.overlay_new_button).setOnClickListener(view -> openEditor(null));
        list.findViewById(R.id.overlay_voice_button).setOnClickListener(view -> controller.launchVoice());
        list.findViewById(R.id.overlay_main_button).setOnClickListener(view -> controller.launchMain());
        if (!trash) enableReorder();
        loadList();
    }

    private int listMaxHeight() {
        return Math.max(controller.dp(48), maxHeight - controller.dp(trash ? 129 : 188));
    }

    private void loadList() {
        Filter filter = trash ? Filter.TRASH : Filter.ACTIVE;
        int request = ++readGeneration;
        run(() -> new ListData(repository.list(filter, "", RECENT_LIMIT), repository.categories()), result -> {
            if (closed || mode != Mode.LIST || request != readGeneration || dragActive) return;
            setCategories(result.categories);
            adapter.setItems(result.capsules, categories);
            int expanded = adapter.expandedPosition();
            if (expanded != RecyclerView.NO_POSITION) adapter.notifyItemChanged(expanded);
            items.setVisibility(result.capsules.isEmpty() ? View.GONE : View.VISIBLE);
            empty.setVisibility(result.capsules.isEmpty() ? View.VISIBLE : View.GONE);
            empty.setText(trash ? R.string.overlay_trash_empty : R.string.overlay_list_empty);
        }, () -> {
            if (!closed && mode == Mode.LIST && request == readGeneration) empty.setText(R.string.overlay_load_error);
        });
    }

    private void enableReorder() {
        dragHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder holder, int actionState) {
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) dragActive = true;
                super.onSelectedChanged(holder, actionState);
            }

            @Override
            public boolean onMove(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder source,
                    @NonNull RecyclerView.ViewHolder target) {
                boolean moved = adapter.move(source.getBindingAdapterPosition(), target.getBindingAdapterPosition());
                orderChanged |= moved;
                return moved;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
                // This gesture callback only configures vertical drag.
            }

            @Override
            public void clearView(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder holder) {
                super.clearView(view, holder);
                dragActive = false;
                if (!orderChanged || adapter == null || closed || mode != Mode.LIST) return;
                orderChanged = false;
                List<String> order = adapter.order();
                run(() -> {
                    repository.reorder(order);
                    return null;
                }, result -> refresh(), () -> {
                    if (!closed) toast(R.string.overlay_update_error);
                    refresh();
                });
            }
        });
        dragHelper.attachToRecyclerView(items);
    }

    private void expand(String id) {
        if (mode != Mode.LIST || closed) return;
        flushDetailSave();
        int request = ++readGeneration;
        run(() -> new DetailData(repository.get(id), repository.attachments(id), repository.categories()), result -> {
            if (closed || mode != Mode.LIST || request != readGeneration) return;
            if (result.capsule == null) {
                toast(R.string.overlay_note_missing);
                loadList();
                return;
            }
            setCategories(result.categories);
            detail = result.capsule;
            detailAttachments = result.attachments;
            if (dragHelper != null) dragHelper.attachToRecyclerView(null);
            if (adapter != null) adapter.setExpanded(id);
            applyEditingState();
            int position = adapter == null ? RecyclerView.NO_POSITION : adapter.expandedPosition();
            if (position != RecyclerView.NO_POSITION && items != null) {
                items.post(() -> items.smoothScrollToPosition(position));
            }
        }, () -> {
            if (!closed && request == readGeneration) toast(R.string.overlay_load_error);
        });
    }

    private void applyEditingState() {
        frame.setEditing(isEditing());
        controller.setEditing(isEditing(), wantsKeyboard());
    }

    private void bindExpanded(View view, Capsule capsule) {
        if (detailWatcher != null) {
            if (detailTitle != null) detailTitle.removeTextChangedListener(detailWatcher);
            if (detailContent != null) detailContent.removeTextChangedListener(detailWatcher);
        }
        detail = capsule;
        detailTitle = view.findViewById(R.id.overlay_detail_title);
        detailContent = view.findViewById(R.id.overlay_detail_content);
        detailTitle.setText(capsule.title);
        detailContent.setText(capsule.content);
        boolean editable = !capsule.deleted;
        detailTitle.setEnabled(editable);
        detailContent.setEnabled(editable);
        detailTitle.setFocusableInTouchMode(false);
        detailContent.setFocusableInTouchMode(false);
        View.OnClickListener focusOnTap = tapped -> {
            tapped.setFocusableInTouchMode(true);
            tapped.requestFocus();
        };
        detailTitle.setOnClickListener(focusOnTap);
        detailContent.setOnClickListener(focusOnTap);
        if (editable) {
            TextWatcher watcher = new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) { }

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                    main.removeCallbacks(detailSaveTask);
                    main.postDelayed(detailSaveTask, DETAIL_SAVE_DELAY);
                }

                @Override
                public void afterTextChanged(Editable text) { }
            };
            detailWatcher = watcher;
            detailTitle.addTextChangedListener(watcher);
            detailContent.addTextChangedListener(watcher);
        } else {
            detailWatcher = null;
        }
        TextView meta = view.findViewById(R.id.overlay_detail_meta);
        meta.setText(OverlayCapsuleAdapter.metadata(context, capsule, categories.get(capsule.categoryId)));
        LinearLayout files = view.findViewById(R.id.overlay_detail_attachments);
        for (Attachment attachment : detailAttachments) {
            if (!attachment.capsuleId.equals(capsule.id)) continue;
            MaterialButton openFile = new MaterialButton(context);
            openFile.setText(attachment.fileName);
            openFile.setAllCaps(false);
            openFile.setOnClickListener(clicked -> {
                controller.closePanel();
                AttachmentFiles.open(context, attachment);
            });
            files.addView(openFile);
        }
        ChipGroup actions = view.findViewById(R.id.overlay_detail_actions);
        showPrimaryActions(capsule, actions);
        View collapse = view.findViewById(R.id.overlay_detail_collapse);
        collapse.setOnClickListener(clicked -> collapseExpanded());
    }

    private void collapseExpanded() {
        flushDetailSave();
        clearExpandedState();
        applyEditingState();
        if (!trash && items != null && adapter != null) enableReorder();
    }

    private void collapseAfterAction() {
        main.removeCallbacks(detailSaveTask);
        clearExpandedState();
        applyEditingState();
        loadList();
        if (!trash && items != null && adapter != null) enableReorder();
    }

    private void clearExpandedState() {
        detail = null;
        detailTitle = null;
        detailContent = null;
        detailWatcher = null;
        detailAttachments = List.of();
        if (adapter != null) adapter.setExpanded(null);
    }

    private void showPrimaryActions(Capsule capsule, ChipGroup actions) {
        actions.removeAllViews();
        if (capsule.deleted) {
            addAction(actions, R.string.overlay_restore, () -> mutate(capsule, Action.RESTORE, true));
            addAction(actions, R.string.overlay_purge, () -> confirmPurge(capsule, actions));
            return;
        }
        addAction(actions, R.string.overlay_more, () -> showMoreActions(capsule, actions));
    }

    private void showMoreActions(Capsule capsule, ChipGroup actions) {
        actions.removeAllViews();
        addAction(actions, R.string.overlay_less, () -> showPrimaryActions(capsule, actions));
        if (!capsule.title.isEmpty() || !capsule.content.isEmpty()) {
            addAction(actions, R.string.overlay_copy, () -> {
                saveDetailEdits();
                copy(capsule);
            });
        }
        addAction(actions, R.string.overlay_share, () -> {
            saveDetailEdits();
            controller.closePanel();
            AttachmentFiles.share(context, capsule, detailAttachments);
        });
        addAction(actions, R.string.overlay_category, () -> showCategoryChoices(capsule, actions));
        addAction(actions, capsule.pinned ? R.string.overlay_unpin : R.string.overlay_pin,
                () -> mutate(capsule, Action.TOGGLE_PIN, false));
        if (capsule.type == Capsule.TYPE_TODO) {
            addAction(actions, capsule.completed ? R.string.overlay_undone : R.string.overlay_done,
                    () -> mutate(capsule, Action.TOGGLE_COMPLETE, false));
            addAction(actions, capsule.urgent ? R.string.overlay_unurgent : R.string.overlay_urgent,
                    () -> mutate(capsule, Action.TOGGLE_URGENT, false));
            addAction(actions, R.string.overlay_to_note, () -> mutate(capsule, Action.TOGGLE_TODO, false));
        } else {
            addAction(actions, R.string.overlay_todo, () -> mutate(capsule, Action.TOGGLE_TODO, false));
        }
        addAction(actions, capsule.archived ? R.string.overlay_unarchive : R.string.overlay_archive,
                () -> mutate(capsule, capsule.archived ? Action.UNARCHIVE : Action.ARCHIVE, true));
        addAction(actions, R.string.overlay_delete, () -> mutate(capsule, Action.DELETE, true));
    }

    private void showCategoryChoices(Capsule capsule, ChipGroup actions) {
        actions.removeAllViews();
        addAction(actions, R.string.overlay_back, () -> showMoreActions(capsule, actions));
        for (Category category : categoryChoices) {
            addAction(actions, category.name, () -> changeCategory(capsule, category.id));
        }
    }

    private void changeCategory(Capsule capsule, String categoryId) {
        saveDetailEdits();
        run(() -> {
            Capsule record = repository.get(capsule.id);
            if (record == null) return false;
            record.categoryId = categoryId;
            repository.save(record);
            return true;
        }, changed -> {
            if (!closed && changed && detail != null && detail.id.equals(capsule.id)) loadList();
        }, () -> {
            if (!closed) toast(R.string.overlay_update_error);
        });
    }

    private void flushDetailSave() {
        main.removeCallbacks(detailSaveTask);
        if (detail != null && detailTitle != null && detailContent != null) {
            saveDetailEdits();
        }
    }

    private void saveDetailEdits() {
        if (detail == null || detailTitle == null || detailContent == null || detail.deleted) return;
        String title = detailTitle.getText() == null ? "" : detailTitle.getText().toString().trim();
        String content = detailContent.getText() == null ? "" : detailContent.getText().toString().trim();
        if (title.equals(detail.title) && content.equals(detail.content)) return;
        if (title.isEmpty() && content.isEmpty() && detailAttachments.isEmpty()) return;
        detail.title = title;
        detail.content = content;
        String id = detail.id;
        run(() -> {
            Capsule record = repository.get(id);
            if (record == null || record.deleted) return null;
            record.title = title;
            record.content = content;
            repository.save(record);
            return null;
        }, ignored -> { }, () -> {
            if (!closed) toast(R.string.overlay_update_error);
        });
    }

    void openEditor(Capsule existing) {
        if (closed) return;
        if (mode == Mode.EDITOR) {
            showKeyboard();
            return;
        }
        if (detail != null) {
            flushDetailSave();
            clearExpandedState();
        }
        transition(Mode.EDITOR);
        editing = existing;
        draftSaved = false;
        heading.setText(existing == null ? R.string.overlay_new : R.string.overlay_edit);
        headerAction.setText(R.string.overlay_back);
        headerAction.setOnClickListener(view -> back());
        View editor = inflater.inflate(R.layout.overlay_editor, body, false);
        body.addView(editor);
        titleInput = editor.findViewById(R.id.overlay_title_input);
        contentInput = editor.findViewById(R.id.overlay_content_input);
        categoryInput = editor.findViewById(R.id.overlay_category_input);
        titleInput.setText(existing == null ? preferences.getString(DRAFT_TITLE, "") : existing.title);
        contentInput.setText(existing == null ? preferences.getString(Preferences.DRAFT, "") : existing.content);
        contentInput.setSelection(contentInput.length());
        populateCategories(existing == null ? Category.DEFAULT_ID : existing.categoryId);
        if (existing == null) enableDraft();
        MaterialButton save = editor.findViewById(R.id.overlay_save_button);
        editorSave = save;
        TextInputLayout contentField = editor.findViewById(R.id.overlay_content_field);
        save.setOnClickListener(view -> saveEditor(save, contentField));
        if (categoryChoices.isEmpty()) {
            Spinner current = categoryInput;
            run(repository::categories, result -> {
                if (closed || categoryInput != current) return;
                setCategories(result);
                populateCategories(existing == null ? Category.DEFAULT_ID : existing.categoryId);
            }, () -> { });
        }

        contentInput.requestFocus();
        contentInput.post(this::showKeyboard);
    }

    private void saveEditor(MaterialButton save, TextInputLayout contentField) {
        String title = titleInput.getText().toString();
        String text = contentInput.getText().toString();
        if (title.trim().isEmpty() && text.trim().isEmpty() && editing == null) {
            contentField.setError(context.getString(R.string.overlay_required));
            return;
        }
        String id = editing == null ? null : editing.id;
        String categoryId = selectedCategoryId();
        EditText pendingContent = contentInput;
        persistDraft();
        titleInput.setEnabled(false);
        contentInput.setEnabled(false);
        categoryInput.setEnabled(false);
        save.setEnabled(false);
        run(() -> {
            Capsule record = id == null ? new Capsule() : repository.get(id);
            if (record == null) throw new IllegalStateException("Capsule no longer exists");
            if (title.trim().isEmpty() && text.trim().isEmpty() && repository.attachments(record.id).isEmpty()) {
                return false;
            }
            record.title = title;
            record.content = text;
            record.categoryId = categoryId;
            repository.save(record);
            return true;
        }, saved -> {
            if (!saved) {
                if (!closed && contentInput == pendingContent) {
                    enableEditorFields(save);
                    contentField.setError(context.getString(R.string.overlay_required));
                }
                return;
            }
            if (id == null) {
                if (contentInput == pendingContent) draftSaved = true;
                clearMatchingDraft(title, text);
            }
            if (!closed && contentInput == pendingContent) {
                toast(R.string.overlay_saved);
                if (id == null && preferences.getBoolean(Preferences.KEEP_OPEN_AFTER_SAVE, false)) {
                    resetEditorForNext();
                } else {
                    controller.closePanel();
                }
            }
        }, () -> {
            if (!closed && contentInput == pendingContent) {
                enableEditorFields(save);
                toast(R.string.overlay_update_error);
            }
        });
    }

    private void resetEditorForNext() {
        draftSaved = false;
        titleInput.setText("");
        contentInput.setText("");
        titleInput.setEnabled(true);
        contentInput.setEnabled(true);
        categoryInput.setEnabled(true);
        if (editorSave != null) editorSave.setEnabled(true);
        contentInput.requestFocus();
        showKeyboard();
    }

    private void enableEditorFields(MaterialButton save) {
        titleInput.setEnabled(true);
        contentInput.setEnabled(true);
        categoryInput.setEnabled(true);
        save.setEnabled(true);
    }

    private void setCategories(List<Category> categories) {
        categoryChoices = categories;
        Map<String, Category> byId = new HashMap<>();
        for (Category category : categories) byId.put(category.id, category);
        this.categories = byId;
    }

    private void populateCategories(String selectedId) {
        List<String> labels = new ArrayList<>();
        int selected = 0;
        for (Category category : categoryChoices) {
            if (category.id.equals(selectedId)) selected = labels.size();
            labels.add(category.name);
        }
        if (labels.isEmpty()) labels.add(context.getString(R.string.overlay_no_category));
        ArrayAdapter<String> entries = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, labels);
        entries.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        categoryInput.setAdapter(entries);
        categoryInput.setSelection(selected);
    }

    private String selectedCategoryId() {
        int position = categoryInput.getSelectedItemPosition();
        return position >= 0 && position < categoryChoices.size() ? categoryChoices.get(position).id : Category.DEFAULT_ID;
    }

    private void enableDraft() {
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                main.removeCallbacks(draftTask);
                main.postDelayed(draftTask, 280);
            }

            @Override
            public void afterTextChanged(Editable text) { }
        };
        titleInput.addTextChangedListener(watcher);
        contentInput.addTextChangedListener(watcher);
    }

    private void persistDraft() {
        if (!isEditing() || editing != null || draftSaved || contentInput == null) return;
        preferences.edit().putString(DRAFT_TITLE, titleInput.getText().toString())
                .putString(Preferences.DRAFT, contentInput.getText().toString()).apply();
    }

    private void clearMatchingDraft(String title, String content) {
        if (title.equals(preferences.getString(DRAFT_TITLE, ""))
                && content.equals(preferences.getString(Preferences.DRAFT, ""))) {
            preferences.edit().remove(DRAFT_TITLE).remove(Preferences.DRAFT).apply();
        }
    }

    private void back() {
        if (mode == Mode.EDITOR) showList(trash);
        else if (detail != null) collapseExpanded();
        else if (trash) showList(false);
        else controller.closePanel();
    }

    private void transition(Mode next) {
        ++readGeneration;
        if (mode == Mode.EDITOR) {
            persistDraft();
            hideKeyboard();
        }
        mode = next;
        clearBody();
        frame.setEditing(isEditing());
        controller.setEditing(isEditing(), wantsKeyboard());
    }

    private void clearBody() {
        orderChanged = false;
        dragActive = false;
        if (dragHelper != null) dragHelper.attachToRecyclerView(null);
        dragHelper = null;
        items = null;
        adapter = null;
        titleInput = null;
        contentInput = null;
        categoryInput = null;
        editorSave = null;
        detailTitle = null;
        detailContent = null;
        detailWatcher = null;
        detailAttachments = List.of();
        editing = null;
        body.removeAllViews();
    }

    private void showKeyboard() {
        if (closed || !isEditing() || contentInput == null || !frame.hasWindowFocus()) return;
        if (!titleInput.hasFocus() && !contentInput.hasFocus()) contentInput.requestFocus();
        EditText focused = titleInput.hasFocus() ? titleInput : contentInput;
        WindowInsetsController insets = frame.getWindowInsetsController();
        if (insets != null) insets.show(WindowInsets.Type.ime());
        context.getSystemService(InputMethodManager.class).showSoftInput(focused, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideKeyboard() {
        EditText focused = contentInput != null ? contentInput : detailContent;
        if (focused != null) {
            context.getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
        WindowInsetsController insets = frame.getWindowInsetsController();
        if (insets != null) insets.hide(WindowInsets.Type.ime());
    }

    /** Confirms inside the panel: dialogs cannot attach to the overlay window context. */
    private void confirmPurge(Capsule capsule, ChipGroup actions) {
        actions.removeAllViews();
        TextView prompt = new TextView(context);
        prompt.setText(R.string.overlay_purge_message);
        actions.addView(prompt);
        addAction(actions, R.string.overlay_cancel, () -> loadList());
        addAction(actions, R.string.overlay_purge, () -> purge(capsule));
    }

    private void purge(Capsule capsule) {
        run(() -> repository.purge(capsule.id), removed -> {
            if (closed || mode != Mode.LIST || detail == null || !detail.id.equals(capsule.id)) return;
            if (removed) showList(trash);
            else loadList();
        }, () -> {
            if (!closed) toast(R.string.overlay_update_error);
        });
    }

    private void copy(Capsule capsule) {
        String text = capsule.title.isEmpty() ? capsule.content
                : capsule.content.isEmpty() ? capsule.title : capsule.title + "\n" + capsule.content;
        context.getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText(context.getText(R.string.overlay_clip_label), text));
        if (android.os.Build.VERSION.SDK_INT < 33) toast(R.string.overlay_copied);
    }

    private void addAction(ChipGroup group, int label, Runnable action) {
        addAction(group, context.getString(label), action);
    }

    private void addAction(ChipGroup group, CharSequence label, Runnable action) {
        Chip chip = new Chip(context);
        chip.setText(label);
        chip.setOnClickListener(view -> action.run());
        group.addView(chip);
    }

    private void mutate(Capsule capsule, Action action, boolean returnToList) {
        saveDetailEdits();
        run(() -> {
            repository.updateState(capsule.id, action);
            return null;
        }, ignored -> {
            if (closed || mode != Mode.LIST || detail == null || !detail.id.equals(capsule.id)) return;
            if (returnToList) collapseAfterAction();
            else loadList();
        }, () -> {
            if (!closed) toast(R.string.overlay_update_error);
        });
    }

    private <T> void run(Callable<T> work, Consumer<T> success, Runnable failure) {
        repository.executor().execute(() -> {
            try {
                T result = work.call();
                main.post(() -> success.accept(result));
            } catch (Exception error) {
                main.post(failure);
            }
        });
    }

    private void toast(int message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    private record ListData(List<Capsule> capsules, List<Category> categories) { }

    private record DetailData(Capsule capsule, List<Attachment> attachments, List<Category> categories) { }
}
