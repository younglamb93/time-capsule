package com.ideacapsule.app.data.repository;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.ideacapsule.app.data.IdeaDatabase;
import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;
import com.ideacapsule.app.data.entity.Reminder;
import com.ideacapsule.app.sharing.AttachmentFiles;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** The application's single local database gateway. Call storage methods on {@link #executor()}. */
public final class CapsuleRepository {
    private static final String LOG_TAG = "CapsuleRepository";
    private static final Set<String> BUILT_INS = Set.of(
            Category.DEFAULT_ID, "work", "life", "idea", "todo", "important");

    // Matches the filter predicates in CapsuleDao.
    public enum Filter {
        ACTIVE(0), TODO(1), COMPLETED(2), ARCHIVED(3), TRASH(4), ALL(5);

        private final int value;

        Filter(int value) {
            this.value = value;
        }
    }

    public enum Action {
        TOGGLE_PIN, TOGGLE_COMPLETE, TOGGLE_URGENT, ARCHIVE, UNARCHIVE, DELETE, RESTORE, TOGGLE_TODO
    }

    public static final class BackupSnapshot {
        public final List<Category> categories;
        public final List<Capsule> capsules;
        public final List<Attachment> attachments;
        public final List<Reminder> reminders;

        private BackupSnapshot(List<Category> categories, List<Capsule> capsules,
                List<Attachment> attachments, List<Reminder> reminders) {
            this.categories = categories;
            this.capsules = capsules;
            this.attachments = attachments;
            this.reminders = reminders;
        }
    }

    private final Context appContext;
    private final IdeaDatabase db;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Runnable> listeners = new CopyOnWriteArraySet<>();
    private final AtomicBoolean dispatchQueued = new AtomicBoolean();
    private volatile Consumer<String> reminderSync;

    public CapsuleRepository(Context context) {
        appContext = context.getApplicationContext();
        db = IdeaDatabase.create(context);
    }

    public ExecutorService executor() {
        return executor;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    /** Runs after commit on the caller's storage executor thread. */
    public void setReminderSync(Consumer<String> sync) {
        reminderSync = sync;
    }

    public List<Capsule> list(Filter filter, String search, int limit) {
        return db.capsules().list(filter.value, search == null ? "" : search.trim(),
                limit <= 0 ? -1 : limit);
    }

    public Capsule get(String id) {
        return db.capsules().get(id);
    }

    public Capsule save(Capsule capsule) {
        return saveWithAttachments(capsule, List.of());
    }

    public Capsule saveWithAttachments(Capsule edited, List<Attachment> attachments) {
        Capsule saved = db.runInTransaction(() -> {
            long now = System.currentTimeMillis();
            Capsule current = missing(edited.id) ? null : get(edited.id);
            Capsule record = current == null ? edited : current;
            if (current != null && current.deleted) {
                throw new IllegalStateException("Restore the capsule before editing");
            }
            if (current == null) {
                record.id = missing(record.id) ? newId() : record.id;
                record.createdAt = now;
                long highestOrder = db.capsules().highestSortOrder();
                long nextOrder = highestOrder == Long.MAX_VALUE ? highestOrder : highestOrder + 1;
                record.sortOrder = Math.max(now, nextOrder);
                record.deleted = false;
                record.deletedAt = null;
            }
            record.content = edited.content == null ? "" : edited.content;
            record.title = edited.title == null ? "" : edited.title;
            record.type = edited.type == Capsule.TYPE_TODO ? Capsule.TYPE_TODO : Capsule.TYPE_NOTE;
            if (record.type == Capsule.TYPE_NOTE) {
                record.completed = false;
                record.urgent = false;
            }
            record.categoryId = resolveCategory(edited.categoryId);
            record.color = edited.color;
            record.reminderTime = validTime(edited.reminderTime) ? edited.reminderTime : null;
            record.updatedAt = current == null ? now : nextUpdateTime(record.updatedAt, now);
            if (current == null) {
                db.capsules().insert(record);
            } else {
                db.capsules().update(record);
            }

            for (Attachment attachment : attachments) {
                attachment.id = missing(attachment.id) ? newId() : attachment.id;
                attachment.capsuleId = record.id;
                attachment.createdAt = now;
                insertAttachment(attachment);
            }
            reconcileReminder(record, now);
            return record;
        });
        changed();
        syncReminder(saved.id);
        return saved;
    }

    public void updateState(String id, Action action) {
        boolean updated = db.runInTransaction(() -> {
            Capsule capsule = get(id);
            if (capsule == null || (capsule.deleted && action != Action.RESTORE)) {
                return false;
            }
            long now = System.currentTimeMillis();
            switch (action) {
                case TOGGLE_PIN -> capsule.pinned = !capsule.pinned;
                case TOGGLE_COMPLETE -> {
                    capsule.type = Capsule.TYPE_TODO;
                    capsule.completed = !capsule.completed;
                }
                case TOGGLE_URGENT -> {
                    capsule.type = Capsule.TYPE_TODO;
                    capsule.urgent = !capsule.urgent;
                }
                case ARCHIVE -> capsule.archived = true;
                case UNARCHIVE -> capsule.archived = false;
                case DELETE -> {
                    capsule.deleted = true;
                    capsule.deletedAt = now;
                }
                case RESTORE -> {
                    capsule.deleted = false;
                    capsule.deletedAt = null;
                }
                case TOGGLE_TODO -> {
                    if (capsule.type == Capsule.TYPE_TODO) {
                        capsule.type = Capsule.TYPE_NOTE;
                        capsule.completed = false;
                        capsule.urgent = false;
                    } else {
                        capsule.type = Capsule.TYPE_TODO;
                    }
                }
            }
            capsule.updatedAt = nextUpdateTime(capsule.updatedAt, now);
            db.capsules().update(capsule);
            reconcileReminder(capsule, now);
            return true;
        });
        if (updated) {
            changed();
            syncReminder(id);
        }
    }

    /**
     * Reorders the visible IDs within their pin groups. Hidden rows keep their positions,
     * so moving items in a limited or filtered list leaves the remainder in the same order.
     */
    public void reorder(List<String> ids) {
        if (ids.size() < 2) {
            return;
        }
        boolean reordered = db.runInTransaction(() -> {
            List<Capsule> before = list(Filter.ACTIVE, "", 0);
            Map<String, Capsule> active = new HashMap<>();
            for (Capsule capsule : before) {
                active.put(capsule.id, capsule);
            }
            List<Capsule> pinned = new ArrayList<>();
            List<Capsule> unpinned = new ArrayList<>();
            Set<String> selected = new HashSet<>();
            for (String id : ids) {
                Capsule capsule = active.get(id);
                if (capsule != null && selected.add(id)) {
                    (capsule.pinned ? pinned : unpinned).add(capsule);
                }
            }
            Iterator<Capsule> pinnedOrder = pinned.iterator();
            Iterator<Capsule> unpinnedOrder = unpinned.iterator();
            List<Capsule> after = new ArrayList<>(before.size());
            for (Capsule capsule : before) {
                after.add(selected.contains(capsule.id)
                        ? (capsule.pinned ? pinnedOrder : unpinnedOrder).next() : capsule);
            }
            if (before.equals(after)) {
                return false;
            }
            boolean hasTies = false;
            for (int index = 1; index < before.size(); index++) {
                Capsule previous = before.get(index - 1);
                Capsule next = before.get(index);
                if (previous.pinned == next.pinned && previous.sortOrder == next.sortOrder) {
                    hasTies = true;
                    break;
                }
            }
            long rank = Math.max(System.currentTimeMillis(), after.size());
            for (int index = 0; index < after.size(); index++) {
                Capsule capsule = after.get(index);
                long order = hasTies ? rank - index : before.get(index).sortOrder;
                if (capsule.sortOrder != order) {
                    db.capsules().setOrder(capsule.id, order);
                }
            }
            return true;
        });
        if (reordered) {
            changed();
        }
    }

    public List<Category> categories() {
        return db.categories().list();
    }

    public Category saveCategory(Category edited) {
        Category saved = db.runInTransaction(() -> {
            String name = edited.name == null ? "" : edited.name.trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Category name is required");
            }
            long now = System.currentTimeMillis();
            Category current = missing(edited.id) ? null : db.categories().get(edited.id);
            if (current == null) {
                edited.id = missing(edited.id) ? newId() : edited.id;
                edited.name = name;
                edited.createdAt = now;
                edited.updatedAt = now;
                long highestOrder = db.categories().highestSortOrder();
                edited.sortOrder = highestOrder == Long.MAX_VALUE ? highestOrder : highestOrder + 1;
                db.categories().insert(edited);
                return edited;
            }
            current.name = name;
            current.color = edited.color;
            current.updatedAt = nextUpdateTime(current.updatedAt, now);
            db.categories().update(current);
            return current;
        });
        changed();
        return saved;
    }

    public boolean removeCategory(String id) {
        if (id == null || Category.DEFAULT_ID.equals(id)) {
            return false;
        }
        db.categories().delete(id);
        changed();
        return true;
    }

    /** Permanently removes a capsule that is already in the trash, including its attachment files. */
    public boolean purge(String id) {
        List<Attachment> removed = db.runInTransaction(() -> {
            Capsule capsule = get(id);
            if (capsule == null || !capsule.deleted) {
                return null;
            }
            List<Attachment> attachments = db.attachments().forCapsule(id);
            db.capsules().delete(id);
            return attachments;
        });
        if (removed == null) {
            return false;
        }
        deleteFiles(removed);
        changed();
        syncReminder(id);
        return true;
    }

    /** Permanently removes every capsule in the trash and returns how many were deleted. */
    public int purgeTrash() {
        Purged purged = db.runInTransaction(() -> {
            List<Capsule> trashed = list(Filter.TRASH, "", 0);
            if (trashed.isEmpty()) {
                return new Purged(0, List.of());
            }
            List<Attachment> files = new ArrayList<>();
            for (Capsule capsule : trashed) {
                files.addAll(db.attachments().forCapsule(capsule.id));
                db.capsules().delete(capsule.id);
            }
            return new Purged(trashed.size(), files);
        });
        if (purged.count() == 0) {
            return 0;
        }
        deleteFiles(purged.files());
        changed();
        return purged.count();
    }

    private void deleteFiles(List<Attachment> attachments) {
        for (Attachment attachment : attachments) {
            AttachmentFiles.delete(appContext, attachment);
        }
    }

    private record Purged(int count, List<Attachment> files) { }

    public List<Attachment> attachments(String capsuleId) {
        return db.attachments().forCapsule(capsuleId);
    }

    public Attachment getAttachment(String id) {
        return db.attachments().get(id);
    }

    public List<Attachment> allAttachments() {
        return db.attachments().list();
    }

    public List<Reminder> allReminders() {
        return db.reminders().list();
    }

    public BackupSnapshot backupSnapshot() {
        return db.runInTransaction(() -> new BackupSnapshot(categories(),
                list(Filter.ALL, "", 0), allAttachments(), allReminders()));
    }

    /** Merges an already validated backup. A duplicate capsule keeps its existing child rows. */
    public int importData(List<Category> categories, List<Capsule> capsules,
            List<Attachment> attachments, List<Reminder> reminders) {
        Map<String, Capsule> imported = db.runInTransaction(() -> {
            for (Category category : categories) {
                Category current = db.categories().get(category.id);
                if (current == null) {
                    db.categories().insertIfMissing(category);
                } else if (BUILT_INS.contains(category.id)
                        && current.createdAt == current.updatedAt
                        && (!current.name.equals(category.name) || current.color != category.color)) {
                    current.name = category.name;
                    current.color = category.color;
                    current.updatedAt = nextUpdateTime(current.updatedAt, category.updatedAt);
                    db.categories().update(current);
                }
            }
            long now = System.currentTimeMillis();
            Map<String, Capsule> newCapsules = new HashMap<>();
            for (Capsule capsule : capsules) {
                capsule.categoryId = resolveCategory(capsule.categoryId);
                if (db.capsules().insertIfMissing(capsule) != -1) {
                    newCapsules.put(capsule.id, capsule);
                }
            }
            for (Attachment attachment : attachments) {
                if (newCapsules.containsKey(attachment.capsuleId)) {
                    insertAttachment(attachment);
                }
            }
            for (Reminder reminder : reminders) {
                Capsule capsule = newCapsules.get(reminder.capsuleId);
                if (capsule != null && capsule.reminderTime != null
                        && capsule.reminderTime == reminder.reminderTime) {
                    db.reminders().insert(reminder);
                }
            }
            for (Capsule capsule : newCapsules.values()) {
                reconcileReminder(capsule, now);
            }
            return newCapsules;
        });
        changed();
        // A refresh reads the earliest deadline across the entire database.
        for (Capsule capsule : imported.values()) {
            if (capsule.reminderTime != null) {
                syncReminder(capsule.id);
                break;
            }
        }
        return imported.size();
    }

    public List<Reminder> pendingReminders() {
        return db.reminders().pending();
    }

    public Reminder nextPendingReminder() {
        return db.reminders().nextPending();
    }

    public List<Reminder> dueReminders(long now) {
        return db.reminders().due(now);
    }

    public Reminder pendingReminder(String capsuleId) {
        Reminder reminder = db.reminders().forCapsule(capsuleId);
        return reminder != null && reminder.status == Reminder.STATUS_PENDING ? reminder : null;
    }

    /** Consumes a particular occurrence only if it is still active and due. */
    public Reminder claimReminder(String capsuleId, long expectedTime, long now) {
        Reminder claimed = db.runInTransaction(() -> {
            Reminder reminder = pendingReminder(capsuleId);
            Capsule capsule = get(capsuleId);
            if (reminder == null || capsule == null || !eligible(capsule)
                    || reminder.reminderTime != expectedTime || capsule.reminderTime != expectedTime
                    || expectedTime > now) {
                return null;
            }
            reminder.status = Reminder.STATUS_DELIVERED;
            reminder.updatedAt = now;
            db.reminders().update(reminder);
            return reminder;
        });
        if (claimed != null) {
            changed();
        }
        return claimed;
    }

    private void reconcileReminder(Capsule capsule, long now) {
        Reminder reminder = db.reminders().forCapsule(capsule.id);
        if (!validTime(capsule.reminderTime)) {
            if (reminder != null) {
                db.reminders().deleteForCapsule(capsule.id);
            }
            return;
        }
        boolean create = reminder == null;
        if (create) {
            reminder = new Reminder();
            reminder.id = newId();
            reminder.capsuleId = capsule.id;
            reminder.createdAt = now;
        }
        boolean timeChanged = create || reminder.reminderTime != capsule.reminderTime;
        int status = reminderStatus(capsule, reminder.status, timeChanged, now);
        if (!timeChanged && status == reminder.status) {
            return;
        }
        reminder.reminderTime = capsule.reminderTime;
        reminder.status = status;
        reminder.updatedAt = now;
        if (create) {
            db.reminders().insert(reminder);
        } else {
            db.reminders().update(reminder);
        }
    }

    static int reminderStatus(Capsule capsule, int currentStatus, boolean timeChanged, long now) {
        if (timeChanged) {
            return eligible(capsule) && capsule.reminderTime > now
                    ? Reminder.STATUS_PENDING : Reminder.STATUS_CANCELED;
        }
        if (currentStatus == Reminder.STATUS_DELIVERED) {
            return currentStatus;
        }
        if (!eligible(capsule)) {
            return Reminder.STATUS_CANCELED;
        }
        if (currentStatus == Reminder.STATUS_CANCELED && capsule.reminderTime > now) {
            return Reminder.STATUS_PENDING;
        }
        return currentStatus;
    }

    private void insertAttachment(Attachment attachment) {
        if (missing(attachment.fileName) || missing(attachment.filePath) || attachment.fileSize < 0) {
            throw new IllegalArgumentException("Invalid attachment metadata");
        }
        db.attachments().insert(attachment);
    }

    private String resolveCategory(String id) {
        String candidate = missing(id) ? Category.DEFAULT_ID : id;
        return db.categories().get(candidate) == null ? null : candidate;
    }

    private static boolean eligible(Capsule capsule) {
        return !capsule.deleted && !capsule.archived && !capsule.completed
                && validTime(capsule.reminderTime);
    }

    private static boolean validTime(Long time) {
        return time != null && time > 0;
    }

    private static boolean missing(String value) {
        return value == null || value.isEmpty();
    }

    private static long nextUpdateTime(long previous, long now) {
        return previous == Long.MAX_VALUE ? previous : Math.max(previous + 1, now);
    }

    private static String newId() {
        return UUID.randomUUID().toString();
    }

    private void changed() {
        if (dispatchQueued.compareAndSet(false, true)) {
            main.post(() -> {
                dispatchQueued.set(false);
                for (Runnable listener : listeners) {
                    listener.run();
                }
            });
        }
    }

    private void syncReminder(String id) {
        Consumer<String> sync = reminderSync;
        if (sync != null) {
            // The write is already committed. A scheduling error must not report it as failed.
            try {
                sync.accept(id);
            } catch (RuntimeException error) {
                Log.w(LOG_TAG, "Could not refresh reminder schedule", error);
            }
        }
    }
}
