package com.ideacapsule.app.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "category")
public class Category {
    public static final String DEFAULT_ID = "default";

    @PrimaryKey @NonNull public String id = "";
    @NonNull public String name = "";
    public int color;
    @ColumnInfo(name = "sort_order") public long sortOrder;
    @ColumnInfo(name = "created_at") public long createdAt;
    @ColumnInfo(name = "updated_at") public long updatedAt;
}
