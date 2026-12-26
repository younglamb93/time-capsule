package com.ideacapsule.app.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.ideacapsule.app.data.entity.Category;

import java.util.List;

@Dao
public interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY sort_order ASC, created_at ASC, id ASC")
    List<Category> list();

    @Query("SELECT * FROM category WHERE id = :id")
    Category get(String id);

    @Query("SELECT coalesce(max(sort_order), 0) FROM category")
    long highestSortOrder();

    @Insert
    void insert(Category category);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertIfMissing(Category category);

    @Update
    void update(Category category);

    @Query("DELETE FROM category WHERE id = :id")
    void delete(String id);
}
