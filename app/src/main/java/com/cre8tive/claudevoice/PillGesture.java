package com.cre8tive.claudevoice;

/** What a finger that is holding the mic means: straight up locks hands-free, away in any other direction discards. */
final class PillGesture {
    static final int NONE = 0, LOCK = 1, DISCARD = 2;
    static final int LOCK_DP = 72, DISCARD_DP = 96;

    private PillGesture() {}

    /**
     * @param dx,dy  distance from where the finger went down (dy is negative going up)
     * @param armed  the finger is already far enough away to discard, so going up must not turn that into a lock
     * @param startY how far down the screen the finger started: near the top there is less room to slide up
     */
    static int of(float dx, float dy, float density, boolean armed, float startY) {
        float lockAt = Math.min(LOCK_DP * density, startY * 0.6f);
        if (!armed && -dy >= lockAt && -dy > 1.5f * Math.abs(dx)) return LOCK;
        return Math.hypot(dx, dy) > DISCARD_DP * density ? DISCARD : NONE;
    }
}
