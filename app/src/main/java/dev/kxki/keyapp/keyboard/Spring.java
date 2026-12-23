package dev.kxki.keyapp.keyboard;

/**
 * A damped spring that moves a value to its target. Solved exactly for any time
 * step, so the motion is the same at 60 and 120 Hz and after a dropped frame. Pure.
 */
public final class Spring {
    private static final float REST_DISTANCE = 0.001f;
    private static final float REST_SPEED = 0.02f;

    private float value;
    private float velocity;
    private float target;
    private float omega = 1f;
    private float damping = 1f;

    /**
     * @param velocity units per second, for example the speed the finger left with
     * @param response roughly the seconds until the target is reached
     * @param damping  1 arrives without passing the target, less bounces
     */
    public void start(float value, float velocity, float target, float response, float damping) {
        this.value = value;
        this.velocity = velocity;
        this.target = target;
        this.omega = (float) (2 * Math.PI / response);
        this.damping = Math.min(1f, damping);
    }

    /** Stays at {@code value}. */
    public void rest(float value) {
        this.value = value;
        target = value;
        velocity = 0f;
    }

    public void advance(float seconds) {
        if (isAtRest() || seconds <= 0f) return;
        double distance = value - target;
        double decay = Math.exp(-damping * omega * seconds);
        double push = velocity + damping * omega * distance;
        if (damping < 1f) {
            double frequency = omega * Math.sqrt(1 - damping * damping);
            double cos = Math.cos(frequency * seconds);
            double sin = Math.sin(frequency * seconds);
            double swing = push / frequency;
            value = (float) (target + decay * (distance * cos + swing * sin));
            velocity = (float) (decay * (velocity * cos
                    - (damping * omega * swing + frequency * distance) * sin));
        } else {
            value = (float) (target + decay * (distance + push * seconds));
            velocity = (float) (decay * (velocity - omega * push * seconds));
        }
        if (Math.abs(value - target) < REST_DISTANCE && Math.abs(velocity) < REST_SPEED) rest(target);
    }

    public float value() { return value; }

    public boolean isAtRest() { return value == target && velocity == 0f; }
}
