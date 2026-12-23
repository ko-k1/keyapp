package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class KeyPressTest {
    private static KeyPress press(String value, int order) {
        KeyLayout.Key key = value == null ? null : new KeyLayout.Key(0, 0, 10, 10, value, value);
        return new KeyPress(0, order, false, key, 5, 5, 0);
    }

    private static List<String> before(KeyPress released, KeyPress... down) {
        List<String> values = new ArrayList<>();
        for (KeyPress press : KeyPress.pressedBefore(released, Arrays.asList(down))) {
            values.add(press.key.value);
        }
        return values;
    }

    @Test public void heldKeysComeInTheOrderTheyWerePressed() {
        assertEquals(Arrays.asList("t", "h"),
                before(press("e", 30), press("h", 20), press("t", 10), press(" ", 40)));
        assertEquals(Collections.singletonList("#shift"),
                before(press("a", 30), press("#shift", 10)));
    }

    @Test public void onlyFingersThatWouldStillTypeCount() {
        KeyPress consumed = press("a", 1);
        consumed.consumed = true;
        KeyPress scrolls = press("b", 2);
        scrolls.dragging = true;
        KeyPress trackpad = press(" ", 3);
        trackpad.movesCursor = true;
        KeyPress onBar = new KeyPress(0, 4, true, null, 5, 5, 0);
        assertEquals(Collections.emptyList(),
                before(press("e", 30), consumed, scrolls, trackpad, onBar, press(null, 5)));
    }

    /** Else "q" would be typed as kana, after a panel it was not pressed on. */
    @Test public void aHeldPanelKeyWaitsForItsOwnRelease() {
        assertEquals(Collections.singletonList("w"),
                before(press("q", 30), press("#jp", 10), press("w", 20)));
        assertEquals("the released key may be one",
                Collections.singletonList("w"), before(press("#sym", 30), press("w", 20)));
    }
}
