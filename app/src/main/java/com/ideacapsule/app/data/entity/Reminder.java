package com.ideacapsule.app.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "reminder",
        foreignKeys = @ForeignKey(entity = Capsule.class, parentColumns = "id",
                childColumns = "capsule_id", onDelete = ForeignKey.CASCADE),
        indices = {
                @Index(value = "capsule_id", unique = true),
                @Index({"status", "reminder_time"})
        })
public class Reminder {
    public static final int STATUS_PENDING = 0;
    public static final int STATUS_DELIVERED = 1;
    public static final int STATUS_CANCELED = 2;
    public static final int REPEAT_NONE = 0;

    @PrimaryKey @NonNull public String id = "";
    @NonNull @ColumnInfo(name = "capsule_id") public String capsuleId = "";
    @ColumnInfo(name = "reminder_time") public long reminderTime;
    public int status = STATUS_PENDING;
    @ColumnInfo(name = "repeat_type") public int repeatType = REPEAT_NONE;
    @ColumnInfo(name = "created_at") public long createdAt;
    @ColumnInfo(name = "updated_at") public long updatedAt;
}
