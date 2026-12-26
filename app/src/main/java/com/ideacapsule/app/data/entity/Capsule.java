package com.ideacapsule.app.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "capsule",
        foreignKeys = @ForeignKey(entity = Category.class, parentColumns = "id",
                childColumns = "category_id", onDelete = ForeignKey.SET_NULL),
        indices = {
                @Index("category_id"),
                @Index({"deleted", "archived", "pinned", "sort_order"})
        })
public class Capsule {
    public static final int TYPE_NOTE = 0;
    public static final int TYPE_TODO = 1;

    @PrimaryKey @NonNull public String id = "";
    @NonNull public String content = "";
    @NonNull public String title = "";
    public int type = TYPE_NOTE;
    @ColumnInfo(name = "category_id") public String categoryId;
    public int color;
    public boolean pinned;
    public boolean completed;
    @ColumnInfo(defaultValue = "0") public boolean urgent;
    public boolean archived;
    public boolean deleted;
    @ColumnInfo(name = "sort_order") public long sortOrder;
    @ColumnInfo(name = "reminder_time") public Long reminderTime;
    @ColumnInfo(name = "created_at") public long createdAt;
    @ColumnInfo(name = "updated_at") public long updatedAt;
    @ColumnInfo(name = "deleted_at") public Long deletedAt;
}
