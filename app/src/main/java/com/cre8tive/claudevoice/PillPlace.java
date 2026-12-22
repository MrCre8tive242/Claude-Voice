package com.cre8tive.claudevoice;

/**
 * Where the pill goes. It always sits against the left or right edge, grows up and inwards from the mic dot,
 * and stays between the status bar and the keyboard (or navigation bar). Pixels, no Android types.
 */
final class PillPlace {
    private PillPlace() {}

    /** A finger lifted with the pill's middle here: which edge is closer? */
    static boolean snapsRight(int x, int w, int screenW) { return x + w / 2 > screenW / 2; }

    /**
     * @param left   first usable pixel, after any cutout or side navigation bar
     * @param right  end of the usable width
     * @param top    end of the status bar
     * @param bottom top of the keyboard when it is open, otherwise top of the navigation bar
     * @param dotY   where the user keeps the top of the idle dot
     * @param edge   gap to the side of the screen
     * @param gap    gap to the keyboard
     * @return {x, y} of the pill's top left corner
     */
    static int[] place(int left, int right, int top, int bottom, boolean onRight, int dotY, int dotSize,
                       int w, int h, int edge, int gap) {
        int x = onRight ? right - edge - w : left + edge;
        int end = Math.min(dotY + dotSize, bottom - gap);   // the mic keeps its place, so the finger stays on it
        return new int[]{Math.max(left, x), Math.max(top, end - h)};
    }
}
