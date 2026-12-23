package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class KeyboardFrameTest {
    private static final int WIDTH = 400;
    private final KeyboardFrame frame = new KeyboardFrame(2f);

    private static String text(ResizeGeometry.Frame frame) {
        return frame.widthDp + "x" + frame.heightDp + " left " + frame.leftDp
                + " gap " + frame.bottomGapDp;
    }

    /** The resize screen shows its buttons above the keyboard, so there is less room. */
    @Test public void aSmallScreenShrinksOnlyWhatIsShown() {
        frame.set(WIDTH, 300, 0, 40);
        frame.setAvailable(WIDTH, 240);
        assertEquals(240, frame.heightDp());
        assertEquals(0, frame.bottomGapDp());
        assertEquals("400x300 left 0 gap 40", text(frame.wanted()));
        frame.setAvailable(WIDTH, 600);
        assertEquals(300, frame.heightDp());
        assertEquals(40, frame.bottomGapDp());
    }

    @Test public void draggingChangesOnlyTheDraggedBorder() {
        frame.set(WIDTH, 300, 0, 40);
        frame.setAvailable(WIDTH, 240);
        frame.startDrag(ResizeGeometry.RIGHT);
        frame.drag(-50, 0, WIDTH, 800);
        assertEquals("350x300 left 0 gap 40", text(frame.wanted()));
        // Back where it started: as if nothing was dragged.
        frame.drag(0, 0, WIDTH, 800);
        assertEquals("400x300 left 0 gap 40", text(frame.wanted()));
    }

    @Test public void aDraggedHeightIsWanted() {
        frame.set(WIDTH, 300, 0, 0);
        frame.setAvailable(WIDTH, 260);
        frame.startDrag(ResizeGeometry.TOP);
        frame.drag(0, 30, WIDTH, 800);
        assertEquals(230, frame.heightDp());
        assertEquals("400x230 left 0 gap 0", text(frame.wanted()));
    }

    @Test public void theHeightStaysWithinItsLimits() {
        frame.set(WIDTH, 5000, 0, 0);
        assertEquals(KeyboardGeometry.MAX_HEIGHT_DP, frame.heightDp());
        assertEquals(KeyboardGeometry.MAX_HEIGHT_DP, frame.wanted().heightDp);
    }
}
