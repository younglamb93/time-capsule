package com.ideacapsule.app.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.ideacapsule.app.data.entity.Capsule;

import java.util.List;

@Dao
public interface CapsuleDao {
    @Query("""
            SELECT * FROM capsule
            WHERE (
                (:filter = 0 AND deleted = 0 AND archived = 0)
                OR (:filter = 1 AND deleted = 0 AND archived = 0 AND type = 1 AND completed = 0)
                OR (:filter = 2 AND deleted = 0 AND archived = 0 AND completed = 1)
                OR (:filter = 3 AND deleted = 0 AND archived = 1)
                OR (:filter = 4 AND deleted = 1)
                OR :filter = 5
            )
            AND (:search = '' OR instr(lower(content), lower(:search)) > 0
                 OR instr(lower(title), lower(:search)) > 0)
            ORDER BY pinned DESC, sort_order DESC, created_at DESC, id ASC
            LIMIT :limit
            """)
    List<Capsule> list(int filter, String search, int limit);

    @Query("SELECT * FROM capsule WHERE id = :id")
    Capsule get(String id);

    @Query("SELECT coalesce(max(sort_order), 0) FROM capsule")
    long highestSortOrder();

    @Insert
    void insert(Capsule capsule);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertIfMissing(Capsule capsule);

    @Update
    void update(Capsule capsule);

    @Query("UPDATE capsule SET sort_order = :order WHERE id = :id")
    void setOrder(String id, long order);

    @Query("DELETE FROM capsule WHERE id = :id")
    void delete(String id);
}
