package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FlickSlideTest {
    @Test public void motionFollowsNewFlickDirection() {
        assertArrayEquals(new int[] {-1, 0}, FlickSlide.motion(0, 1)); // left
        assertArrayEquals(new int[] {0, -1}, FlickSlide.motion(0, 2)); // up
        assertArrayEquals(new int[] {1, 0}, FlickSlide.motion(1, 3));  // right
        assertArrayEquals(new int[] {0, 1}, FlickSlide.motion(2, 4));  // down
    }

    @Test public void returningToCenterReversesOldDirection() {
        assertArrayEquals(new int[] {1, 0}, FlickSlide.motion(1, 0));
        assertArrayEquals(new int[] {0, -1}, FlickSlide.motion(4, 0));
    }

    @Test public void progressIsEasedAndClamped() {
        assertEquals(0f, FlickSlide.progress(-5), 0f);
        assertEquals(1f, FlickSlide.progress(FlickSlide.DURATION_MS), 0f);
        float half = FlickSlide.progress(FlickSlide.DURATION_MS / 2);
        assertTrue(half > 0.5f && half < 1f);
    }
}
