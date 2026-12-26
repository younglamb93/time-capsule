package com.ideacapsule.app.data;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.ideacapsule.app.data.dao.AttachmentDao;
import com.ideacapsule.app.data.dao.CapsuleDao;
import com.ideacapsule.app.data.dao.CategoryDao;
import com.ideacapsule.app.data.dao.ReminderDao;
import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;
import com.ideacapsule.app.data.entity.Reminder;

@Database(entities = {Capsule.class, Category.class, Attachment.class, Reminder.class},
        version = 2, exportSchema = true)
public abstract class IdeaDatabase extends RoomDatabase {
    public static final String NAME = "idea-capsule.db";

    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE capsule ADD COLUMN urgent INTEGER NOT NULL DEFAULT 0");
        }
    };

    public abstract CapsuleDao capsules();
    public abstract CategoryDao categories();
    public abstract AttachmentDao attachments();
    public abstract ReminderDao reminders();

    public static IdeaDatabase create(Context context) {
        return Room.databaseBuilder(context.getApplicationContext(), IdeaDatabase.class, NAME)
                .addMigrations(MIGRATION_1_2)
                .addCallback(new Callback() {
                    @Override public void onCreate(@NonNull SupportSQLiteDatabase db) {
                        long now = System.currentTimeMillis();
                        seed(db, Category.DEFAULT_ID, "普通记录", 0xFF547571, 0, now);
                        seed(db, "work", "工作", 0xFF456AB3, 1, now);
                        seed(db, "life", "生活", 0xFF44824E, 2, now);
                        seed(db, "idea", "灵感", 0xFF825DB9, 3, now);
                        seed(db, "todo", "待办", 0xFF9B6C31, 4, now);
                        seed(db, "important", "重要事项", 0xFFB94C56, 5, now);
                    }
                })
                .build();
    }

    private static void seed(SupportSQLiteDatabase db, String id, String name, int color,
            int order, long now) {
        db.execSQL("INSERT INTO category (id,name,color,sort_order,created_at,updated_at)"
                + " VALUES (?,?,?,?,?,?)", new Object[]{id, name, color, order, now, now});
    }
}
