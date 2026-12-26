package com.ideacapsule.app.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.ideacapsule.app.data.entity.Attachment;

import java.util.List;

@Dao
public interface AttachmentDao {
    @Query("SELECT * FROM attachment WHERE id = :id")
    Attachment get(String id);

    @Query("SELECT * FROM attachment WHERE capsule_id = :capsuleId ORDER BY created_at, id")
    List<Attachment> forCapsule(String capsuleId);

    @Query("SELECT * FROM attachment ORDER BY created_at, id")
    List<Attachment> list();

    @Insert
    void insert(Attachment attachment);
}
