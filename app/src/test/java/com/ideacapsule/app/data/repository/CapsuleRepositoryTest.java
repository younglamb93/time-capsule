package com.ideacapsule.app.data.repository;

import static com.ideacapsule.app.data.entity.Reminder.STATUS_CANCELED;
import static com.ideacapsule.app.data.entity.Reminder.STATUS_DELIVERED;
import static com.ideacapsule.app.data.entity.Reminder.STATUS_PENDING;
import static org.junit.Assert.assertEquals;

import com.ideacapsule.app.data.entity.Capsule;

import org.junit.Test;

public class CapsuleRepositoryTest {
    private static final long NOW = 10_000L;

    @Test public void newFutureReminderActivatesAndNewPastReminderDoesNot() {
        Capsule record = noteWithReminder(NOW + 1_000);
        assertEquals(STATUS_PENDING, CapsuleRepository.reminderStatus(record, STATUS_PENDING, true, NOW));
        record.reminderTime = NOW - 1;
        assertEquals(STATUS_CANCELED, CapsuleRepository.reminderStatus(record, STATUS_PENDING, true, NOW));
    }

    @Test public void existingDueReminderRemainsPendingUntilClaimed() {
        Capsule record = noteWithReminder(NOW);
        assertEquals(STATUS_PENDING, CapsuleRepository.reminderStatus(record, STATUS_PENDING, false, NOW));
    }

    @Test public void completingArchivingAndDeletingSuspendReminders() {
        Capsule record = noteWithReminder(NOW + 1_000);
        record.completed = true;
        assertEquals(STATUS_CANCELED, CapsuleRepository.reminderStatus(record, STATUS_PENDING, false, NOW));
        record.completed = false;
        record.archived = true;
        assertEquals(STATUS_CANCELED, CapsuleRepository.reminderStatus(record, STATUS_PENDING, false, NOW));
        record.archived = false;
        record.deleted = true;
        assertEquals(STATUS_CANCELED, CapsuleRepository.reminderStatus(record, STATUS_PENDING, false, NOW));
    }

    @Test public void restoringReactivatesOnlyFutureCanceledReminders() {
        Capsule record = noteWithReminder(NOW + 1_000);
        assertEquals(STATUS_PENDING, CapsuleRepository.reminderStatus(record, STATUS_CANCELED, false, NOW));
        record.reminderTime = NOW;
        assertEquals(STATUS_CANCELED, CapsuleRepository.reminderStatus(record, STATUS_CANCELED, false, NOW));
    }

    @Test public void deliveredOccurrenceRemainsDeliveredUnlessRescheduled() {
        Capsule record = noteWithReminder(NOW + 1_000);
        assertEquals(STATUS_DELIVERED, CapsuleRepository.reminderStatus(record, STATUS_DELIVERED, false, NOW));
        assertEquals(STATUS_PENDING, CapsuleRepository.reminderStatus(record, STATUS_DELIVERED, true, NOW));
    }

    private static Capsule noteWithReminder(long time) {
        Capsule record = new Capsule();
        record.reminderTime = time;
        return record;
    }
}
