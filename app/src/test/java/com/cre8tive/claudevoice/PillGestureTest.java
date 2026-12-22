package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PillGestureTest {
    private static int of(float dx, float dy) { return PillGesture.of(dx, dy, 1f, false, 1000); }

    @Test public void smallMovesMeanNothing() {
        assertEquals(PillGesture.NONE, of(0, 0));
        assertEquals(PillGesture.NONE, of(-60, 20));
        assertEquals(PillGesture.NONE, of(5, -60));
    }

    @Test public void straightUpLocks() {
        assertEquals(PillGesture.LOCK, of(0, -72));
        assertEquals("a thumb drifts a little", PillGesture.LOCK, of(-40, -80));
    }

    @Test public void anyOtherWayDiscards() {
        assertEquals(PillGesture.DISCARD, of(-100, 0));
        assertEquals(PillGesture.DISCARD, of(100, 0));
        assertEquals(PillGesture.DISCARD, of(0, 100));
        assertEquals("up and away is not straight up", PillGesture.DISCARD, of(-90, -90));
    }

    @Test public void goingUpWhileReadyToDiscardDoesNotLock() {
        assertEquals(PillGesture.DISCARD, PillGesture.of(-60, -120, 1f, true, 1000));
        assertEquals("coming back keeps it", PillGesture.NONE, PillGesture.of(-20, -40, 1f, true, 1000));
    }

    @Test public void distancesFollowTheScreen() {
        assertEquals(PillGesture.NONE, PillGesture.of(0, -100, 3f, false, 2000));
        assertEquals(PillGesture.LOCK, PillGesture.of(0, -216, 3f, false, 2000));
    }

    @Test public void lockIsReachableNearTheTop() {
        assertEquals(PillGesture.LOCK, PillGesture.of(0, -50, 1f, false, 80));
    }
}
