package com.cre8tive.claudevoice;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PillPlaceTest {
    private static final int W = 1000, TOP = 60, NAV = 1900, DOT = 100;

    private static int[] at(boolean right, int dotY, int bottom, int w, int h) {
        return PillPlace.place(0, W, TOP, bottom, right, dotY, DOT, w, h, 16, 20);
    }

    @Test public void dotSitsAgainstItsEdge() {
        assertArrayEquals(new int[]{884, 700}, at(true, 700, NAV, DOT, DOT));
        assertArrayEquals(new int[]{16, 700}, at(false, 700, NAV, DOT, DOT));
    }

    @Test public void pillGrowsUpAndInwardsFromTheDot() {
        int[] p = at(true, 700, NAV, 500, 260);
        assertArrayEquals(new int[]{484, 540}, p);
        assertTrue("same bottom right corner as the dot", p[0] + 500 == 984 && p[1] + 260 == 800);
        assertArrayEquals(new int[]{16, 540}, at(false, 700, NAV, 500, 260));
    }

    @Test public void staysAboveTheKeyboard() {
        assertArrayEquals(new int[]{884, 1080}, at(true, 1500, 1200, DOT, DOT));
        assertArrayEquals(new int[]{484, 920}, at(true, 1500, 1200, 500, 260));
    }

    @Test public void staysBelowTheStatusBar() {
        assertArrayEquals(new int[]{484, TOP}, at(true, 80, NAV, 500, 260));
    }

    @Test public void keepsClearOfASideNavigationBar() {
        assertArrayEquals(new int[]{744, 700}, PillPlace.place(0, 860, TOP, NAV, true, 700, DOT, DOT, DOT, 16, 20));
        assertArrayEquals(new int[]{96, 700}, PillPlace.place(80, W, TOP, NAV, false, 700, DOT, DOT, DOT, 16, 20));
    }

    @Test public void snapsToTheCloserSide() {
        assertTrue(PillPlace.snapsRight(600, DOT, W));
        assertFalse(PillPlace.snapsRight(300, DOT, W));
        assertTrue("a position saved by 1.6 at the right edge", PillPlace.snapsRight(W - 116, DOT, W));
    }
}
