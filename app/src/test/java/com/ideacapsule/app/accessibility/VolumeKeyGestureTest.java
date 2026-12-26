package com.ideacapsule.app.accessibility;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VolumeKeyGestureTest {
    private final VolumeKeyGesture gesture = new VolumeKeyGesture(500, 300);

    @Test
    public void singlePressDoesNotDispatchAShortcut() {
        assertTrue(gesture.press(100));
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(150));
        assertFalse(gesture.isDown());
    }

    @Test
    public void twoShortPressesWithinWindowFireExactlyOneDoubleTap() {
        gesture.press(100);
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(150));
        gesture.press(280);
        assertEquals(VolumeKeyGesture.Event.DOUBLE_TAP, gesture.release(320));
        gesture.press(350);
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(400));
    }

    @Test
    public void holdEmitsOneLongPressAndDoesNotSeedDoubleTap() {
        gesture.press(100);
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.hold(599));
        assertEquals(VolumeKeyGesture.Event.LONG_PRESS, gesture.hold(600));
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.hold(700));
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(750));
        gesture.press(760);
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(790));
    }

    @Test
    public void releaseDetectsLongPressWhenTimerDidNotDispatch() {
        gesture.press(100);
        assertEquals(VolumeKeyGesture.Event.LONG_PRESS, gesture.release(650));
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.hold(700));
    }

    @Test
    public void invalidatedTapDoesNotCombineWithNextPress() {
        gesture.press(100);
        gesture.release(150);
        gesture.clearTap();
        gesture.press(200);
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(250));
        gesture.press(260);
        gesture.reset();
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(300));
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.hold(800));
    }

    @Test
    public void expiredDoubleTapWindowStartsAnotherFirstTap() {
        gesture.press(100);
        gesture.release(150);
        gesture.press(440);
        assertEquals(VolumeKeyGesture.Event.NONE, gesture.release(451));
        gesture.press(460);
        assertEquals(VolumeKeyGesture.Event.DOUBLE_TAP, gesture.release(490));
    }
}
