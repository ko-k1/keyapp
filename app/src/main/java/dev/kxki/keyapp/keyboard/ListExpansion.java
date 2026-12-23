package dev.kxki.keyapp.keyboard;

/**
 * How far the candidate list is open: 0 shows only the keys, 1 only the list.
 * It follows the finger that pulls it and springs to one of its ends when
 * released. A little more than 1 is stretch. Pure.
 */
public final class ListExpansion {
    /** How far it can be pulled past its end, against growing resistance. */
    static final float GIVE = 0.12f;
    private static final float RESISTANCE = 0.55f;
    /** Letting go counts as if the finger had moved on for this long. */
    private static final float PROJECTION_S = 0.15f;
    /** Part of the way that is enough to get to the other end. */
    private static final float ENOUGH = 0.3f;
    private static final float MAX_SPEED = 6f;
    private static final float OPEN_RESPONSE_S = 0.38f;
    private static final float OPEN_DAMPING = 0.78f;
    private static final float CLOSE_RESPONSE_S = 0.32f;

    private final Spring spring = new Spring();
    private float fraction;
    /** The end where it rests or is heading. */
    private boolean open;
    private boolean pulled;
    /** The end it would go to if released now. */
    private boolean leansOpen;
    private long lastFrameMs;

    public float fraction() { return fraction; }

    public boolean isOpen() { return open; }

    public boolean isPulled() { return pulled; }

    /** Goes to one end without a transition. */
    public void snap(boolean toOpen) {
        open = toOpen;
        leansOpen = toOpen;
        pulled = false;
        fraction = toOpen ? 1f : 0f;
        spring.rest(fraction);
    }

    /** Springs to one end, starting at {@code velocity} per second. */
    public void moveTo(boolean toOpen, float velocity, long nowMs) {
        open = toOpen;
        leansOpen = toOpen;
        pulled = false;
        lastFrameMs = nowMs;
        spring.start(fraction, KeyboardGeometry.clamp(velocity, -MAX_SPEED, MAX_SPEED),
                toOpen ? 1f : 0f, toOpen ? OPEN_RESPONSE_S : CLOSE_RESPONSE_S,
                toOpen ? OPEN_DAMPING : 1f);
    }

    /** The finger takes hold, also in the middle of a movement. */
    public void grab() {
        pulled = true;
        spring.rest(fraction);
    }

    /**
     * Follows the finger by {@code delta} of the full way.
     *
     * @param canOpen false when there is nothing to show; it only gives a little then
     * @return whether releasing it would now lead to the other end than before
     */
    public boolean pull(float delta, boolean canOpen) {
        float end = canOpen ? 1f : 0f;
        float free = Math.min(delta, Math.max(0f, end - fraction));
        fraction = Math.max(0f, fraction + free);
        float beyond = delta - free;
        if (beyond > 0f) {
            float left = 1f - Math.max(0f, fraction - end) / GIVE;
            fraction = Math.min(end + GIVE, fraction + beyond * RESISTANCE * Math.max(0f, left));
        }
        return lean(0f, canOpen);
    }

    /** Lets go; returns whether the speed changed where it was leaning. */
    public boolean release(float velocity, boolean canOpen, long nowMs) {
        boolean changed = lean(velocity, canOpen);
        moveTo(leansOpen, velocity, nowMs);
        return changed;
    }

    private boolean lean(float velocity, boolean canOpen) {
        float projected = fraction + velocity * PROJECTION_S;
        boolean next = canOpen && projected > (open ? 1f - ENOUGH : ENOUGH);
        boolean changed = next != leansOpen;
        leansOpen = next;
        return changed;
    }

    /** Moves on to the time of this frame; true while another frame is needed. */
    public boolean animate(long nowMs) {
        if (pulled || spring.isAtRest()) return false;
        spring.advance((nowMs - lastFrameMs) / 1000f);
        lastFrameMs = Math.max(lastFrameMs, nowMs);
        fraction = spring.value();
        if (!open && fraction <= 0f) snap(false); // the keys have nothing to bounce on
        return !spring.isAtRest();
    }
}
