package com.ideacapsule.app.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import com.ideacapsule.app.data.entity.Reminder;

import java.util.List;

@Dao
public interface ReminderDao {
    @Query("SELECT * FROM reminder WHERE capsule_id = :capsuleId")
    Reminder forCapsule(String capsuleId);

    @Query("SELECT * FROM reminder WHERE status = 0 ORDER BY reminder_time, id")
    List<Reminder> pending();

    @Query("SELECT * FROM reminder WHERE status = 0 ORDER BY reminder_time, id LIMIT 1")
    Reminder nextPending();

    @Query("SELECT * FROM reminder WHERE status = 0 AND reminder_time <= :now"
            + " ORDER BY reminder_time, id")
    List<Reminder> due(long now);

    @Query("SELECT * FROM reminder ORDER BY reminder_time, id")
    List<Reminder> list();

    @Insert
    void insert(Reminder reminder);

    @Update
    void update(Reminder reminder);

    @Query("DELETE FROM reminder WHERE capsule_id = :capsuleId")
    void deleteForCapsule(String capsuleId);
}
