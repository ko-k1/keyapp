package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class SpringTest {
    private final Spring spring = new Spring();

    @Test public void movesTheSameAtEveryFrameRate() {
        for (float damping : new float[] {0.6f, 0.78f, 1f}) {
            float[] seen = new float[3];
            int[] rates = {30, 60, 120};
            for (int i = 0; i < rates.length; i++) {
                spring.start(0.2f, 3f, 1f, 0.4f, damping);
                for (int frame = 0; frame < rates[i] / 10; frame++) spring.advance(1f / rates[i]);
                seen[i] = spring.value();
            }
            assertEquals(seen[0], seen[1], 1e-3f);
            assertEquals(seen[0], seen[2], 1e-3f);
        }
    }

    @Test public void startsWithTheGivenSpeed() {
        for (float damping : new float[] {0.78f, 1f}) {
            spring.start(0.5f, 4f, 0.5f, 0.4f, damping);
            spring.advance(0.001f);
            assertEquals(0.504f, spring.value(), 1e-3f);
        }
    }

    @Test public void bouncesOnlyWhenUnderdamped() {
        assertTrue(highest(0.7f) > 1.01f);
        assertTrue(highest(1f) <= 1f);
    }

    @Test public void comesToRestOnTheTarget() {
        spring.start(0f, 0f, 1f, 0.4f, 0.78f);
        assertFalse(spring.isAtRest());
        for (int i = 0; i < 120 && !spring.isAtRest(); i++) spring.advance(1f / 60);
        assertTrue(spring.isAtRest());
        assertEquals(1f, spring.value(), 0f);
    }

    @Test public void survivesALongPauseBetweenFrames() {
        spring.start(0f, 6f, 1f, 0.4f, 0.78f);
        spring.advance(3600f);
        assertEquals(1f, spring.value(), 0f);
    }

    private float highest(float damping) {
        spring.start(0f, 0f, 1f, 0.4f, damping);
        float highest = 0f;
        for (int i = 0; i < 240; i++) {
            spring.advance(1f / 120);
            highest = Math.max(highest, spring.value());
        }
        return highest;
    }
}
