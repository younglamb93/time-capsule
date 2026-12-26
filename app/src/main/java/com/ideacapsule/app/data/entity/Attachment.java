package com.ideacapsule.app.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "attachment",
        foreignKeys = @ForeignKey(entity = Capsule.class, parentColumns = "id",
                childColumns = "capsule_id", onDelete = ForeignKey.CASCADE),
        indices = {
                @Index("capsule_id"),
                @Index(value = "file_path", unique = true)
        })
public class Attachment {
    @PrimaryKey @NonNull public String id = "";
    @NonNull @ColumnInfo(name = "capsule_id") public String capsuleId = "";
    @NonNull @ColumnInfo(name = "file_name") public String fileName = "";
    @NonNull @ColumnInfo(name = "file_path") public String filePath = "";
    @NonNull @ColumnInfo(name = "mime_type") public String mimeType = "application/octet-stream";
    @ColumnInfo(name = "file_size") public long fileSize;
    @ColumnInfo(name = "created_at") public long createdAt;
}
