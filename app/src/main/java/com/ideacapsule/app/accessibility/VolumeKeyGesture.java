package com.ideacapsule.app.accessibility;

/** Tracks the press times of one volume key independently of Android's event delivery. */
final class VolumeKeyGesture {
    enum Event { NONE, LONG_PRESS, DOUBLE_TAP }

    private final long longPressTimeout;
    private final long doubleTapTimeout;
    private long downAt = -1;
    private long firstReleaseAt = -1;
    private boolean longPressSent;

    VolumeKeyGesture(long longPressTimeout, long doubleTapTimeout) {
        this.longPressTimeout = longPressTimeout;
        this.doubleTapTimeout = doubleTapTimeout;
    }

    boolean isDown() {
        return downAt >= 0;
    }

    boolean press(long now) {
        if (isDown()) return false;
        downAt = now;
        longPressSent = false;
        return true;
    }

    Event hold(long now) {
        if (!isDown() || longPressSent || now - downAt < longPressTimeout) return Event.NONE;
        longPressSent = true;
        clearTap();
        return Event.LONG_PRESS;
    }

    Event release(long now) {
        if (!isDown()) return Event.NONE;
        Event event = hold(now);
        boolean shortPress = !longPressSent && now >= downAt;
        downAt = -1;
        if (!shortPress) return event;

        if (firstReleaseAt >= 0 && now >= firstReleaseAt
                && now - firstReleaseAt <= doubleTapTimeout) {
            clearTap();
            return Event.DOUBLE_TAP;
        }
        firstReleaseAt = now;
        return Event.NONE;
    }

    void clearTap() {
        firstReleaseAt = -1;
    }

    void reset() {
        downAt = -1;
        longPressSent = false;
        clearTap();
    }
}
