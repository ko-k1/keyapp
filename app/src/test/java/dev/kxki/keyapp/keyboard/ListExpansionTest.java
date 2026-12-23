package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ListExpansionTest {
    private final ListExpansion expansion = new ListExpansion();
    private long now = 1000;

    @Test public void followsTheFingerBothWays() {
        expansion.grab();
        expansion.pull(0.4f, true);
        assertEquals(0.4f, expansion.fraction(), 1e-6f);
        expansion.pull(-0.1f, true);
        assertEquals(0.3f, expansion.fraction(), 1e-6f);
        expansion.pull(-5f, true);
        assertEquals(0f, expansion.fraction(), 0f);
    }

    @Test public void resistsBeyondItsEnd() {
        expansion.grab();
        expansion.pull(1f, true);
        float last = 1f;
        float lastStep = 1f;
        for (int i = 0; i < 50; i++) {
            expansion.pull(0.02f, true);
            float step = expansion.fraction() - last;
            assertTrue(step >= 0f && step < 0.02f && step <= lastStep + 1e-6f);
            last = expansion.fraction();
            lastStep = step;
        }
        expansion.pull(100f, true);
        assertTrue(expansion.fraction() <= 1f + ListExpansion.GIVE);
    }

    @Test public void onlyGivesWhenThereIsNothingToOpen() {
        expansion.grab();
        for (int i = 0; i < 100; i++) assertFalse(expansion.pull(0.05f, false));
        assertTrue(expansion.fraction() > 0f);
        assertTrue(expansion.fraction() <= ListExpansion.GIVE);
        expansion.release(9f, false, now);
        assertFalse(expansion.isOpen());
        assertEquals(0f, settled(), 0f);
    }

    @Test public void distanceOrSpeedDecides() {
        assertFalse("short and slow", released(0.2f, 0f));
        assertTrue("far enough", released(0.4f, 0f));
        assertTrue("short but quick", released(0.1f, 3f));
        assertFalse("far, but thrown back", released(0.6f, -4f));
    }

    @Test public void closingNeedsAsLittleAsOpening() {
        expansion.snap(true);
        expansion.grab();
        expansion.pull(-0.2f, true);
        expansion.release(0f, true, now);
        assertTrue(expansion.isOpen());
        assertEquals(1f, settled(), 0f);

        expansion.grab();
        expansion.pull(-0.4f, true);
        expansion.release(0f, true, now);
        assertFalse(expansion.isOpen());
        assertEquals(0f, settled(), 0f);
    }

    @Test public void reportsWhenItLeansToTheOtherEnd() {
        expansion.grab();
        assertFalse(expansion.pull(0.2f, true));
        assertTrue(expansion.pull(0.2f, true));
        assertFalse(expansion.pull(0.2f, true));
        assertTrue(expansion.pull(-0.5f, true));
        assertTrue("the speed turned it", expansion.release(4f, true, now));
    }

    @Test public void canBeCaughtOnItsWay() {
        expansion.moveTo(true, 0f, now);
        now += 60;
        assertTrue(expansion.animate(now));
        float caught = expansion.fraction();
        assertTrue(caught > 0f && caught < 1f);
        expansion.grab();
        now += 500;
        assertFalse(expansion.animate(now));
        assertEquals(caught, expansion.fraction(), 0f);
    }

    @Test public void neverPassesTheKeysWhenItCloses() {
        expansion.snap(true);
        expansion.moveTo(false, -100f, now);
        while (expansion.animate(now += 8)) assertTrue(expansion.fraction() >= 0f);
        assertEquals(0f, expansion.fraction(), 0f);
    }

    @Test public void stretchStaysSmallAfterTheHardestThrow() {
        expansion.grab();
        expansion.pull(0.9f, true);
        expansion.release(1000f, true, now);
        float highest = 0f;
        while (expansion.animate(now += 8)) highest = Math.max(highest, expansion.fraction());
        assertTrue("stretch " + highest, highest > 1f && highest < 1.2f);
    }

    private boolean released(float distance, float velocity) {
        expansion.snap(false);
        expansion.grab();
        expansion.pull(distance, true);
        expansion.release(velocity, true, now);
        return expansion.isOpen();
    }

    private float settled() {
        long start = now;
        while (expansion.animate(now += 8)) assertTrue("in a second", now - start < 1000);
        return expansion.fraction();
    }
}
