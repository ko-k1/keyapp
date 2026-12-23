package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public final class KeyPlacerTest {
    private static final float EPSILON = 0.01f;

    private static KeyLayout.Input input(KeyboardMode mode, boolean split) {
        KeyLayout.Input in = new KeyLayout.Input();
        in.mode = mode;
        in.leftPx = 0;
        in.topPx = 100;
        in.widthPx = 1000;
        in.keyHeightPx = 90;
        in.pitchPx = 100;
        in.gapPx = 6;
        in.marginPx = 24;
        in.split = split;
        in.splitGapPx = 200;
        return in;
    }

    private static List<KeyLayout.Key> row(List<KeyLayout.Key> keys, float top) {
        List<KeyLayout.Key> out = new ArrayList<>();
        for (KeyLayout.Key key : keys) if (key.top == top) out.add(key);
        return out;
    }

    private static KeyLayout.Key find(List<KeyLayout.Key> keys, String value) {
        for (KeyLayout.Key key : keys) if (value.equals(key.value)) return key;
        throw new AssertionError("missing " + value);
    }

    @Test public void unsplitRowsSpanTheContentWidth() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.english(), false));
        List<KeyLayout.Key> top = row(keys, 100f);
        assertEquals(10, top.size());
        assertEquals(24f, top.get(0).left, EPSILON);
        assertEquals(976f, top.get(9).right, EPSILON);
        // Legacy math: (952 - 9 gaps) / 10 units.
        assertEquals((952f - 54f) / 10f, top.get(0).width(), EPSILON);
    }

    @Test public void splitQwertyLeavesAnEmptyCenterGap() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.english(), true));
        float halfWidth = (952f - 200f) / 2f;
        float leftEdge = 24f + halfWidth;
        float rightEdge = 976f - halfWidth;
        for (KeyLayout.Key key : keys) {
            boolean left = key.right <= leftEdge + EPSILON;
            boolean right = key.left >= rightEdge - EPSILON;
            assertTrue(key.value + " crosses the split gap", left || right);
        }
        // Nothing to hit in the gap.
        assertEquals(-1, KeyLayout.hitTest(keys, 500f, 150f, 3, 4));
    }

    @Test public void splitKeepsOneKeySizeAcrossHalvesAndRows() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.english(), true));
        float width = find(keys, "q").width();
        for (String value : new String[] {"t", "y", "p", "a", "g", "h", "l", "z", "b", "m"}) {
            assertEquals(value, width, find(keys, value).width(), EPSILON);
        }
    }

    @Test public void splitUsesNaturalStaggerInBothHalves() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.english(), true));
        float pitch = find(keys, "q").width() + 6f;
        float halfWidth = (952f - 200f) / 2f;
        float leftEdge = 24f + halfWidth;
        float rightEdge = 976f - halfWidth;
        // Home row half a key in on both sides of the gap.
        assertEquals(find(keys, "q").left + pitch / 2f, find(keys, "a").left, EPSILON);
        assertEquals(find(keys, "y").left + pitch / 2f, find(keys, "h").left, EPSILON);
        // Bottom letters start under the home row's second half like a phone QWERTY.
        assertEquals(find(keys, "h").left, find(keys, "b").left, EPSILON);
        // Wide shift/delete reach the outer edges; g, v and space fill to the gap.
        assertEquals(24f, find(keys, "#shift").left, EPSILON);
        assertEquals(976f, find(keys, "#del").right, EPSILON);
        assertEquals(976f, find(keys, "p").right, EPSILON);
        assertEquals(leftEdge, find(keys, "g").right, EPSILON);
        assertEquals(leftEdge, find(keys, "v").right, EPSILON);
        assertEquals(find(keys, "g").right - pitch / 2f, find(keys, "t").right, EPSILON);
        // The gap follows the stagger: t|y, g|h and v|b are equally far apart.
        float topGap = find(keys, "y").left - find(keys, "t").right;
        assertEquals(topGap, find(keys, "h").left - find(keys, "g").right, EPSILON);
        assertEquals(topGap, find(keys, "b").left - find(keys, "v").right, EPSILON);
        assertTrue(find(keys, "y").left >= rightEdge);
    }

    @Test public void splitDividesQwertyFiveFive() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.english(), true));
        assertTrue(find(keys, "t").right < 500f);
        assertTrue(find(keys, "y").left > 500f);
        assertTrue(find(keys, "g").right < 500f);
        assertTrue(find(keys, "h").left > 500f);
        assertTrue(find(keys, "v").right < 500f);
        assertTrue(find(keys, "b").left > 500f);
        // Each thumb gets a space bar.
        int spaces = 0;
        for (KeyLayout.Key key : keys) if (" ".equals(key.value)) spaces++;
        assertEquals(2, spaces);
    }

    @Test public void splitTwelveKeyPutsThePadUnderTheRightThumb() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.japaneseKana(), true));
        for (String kana : new String[] {"あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "わ"}) {
            assertTrue(kana + " belongs to the right pad", find(keys, kana).left > 500f);
        }
        // Normal key order is kept; only a gap opens after the first column.
        assertEquals(24f, find(keys, "#clip").left, EPSILON);
        assertEquals(24f, find(keys, "#en").left, EPSILON);
        assertEquals(24f, find(keys, "#num").left, EPSILON);
        assertTrue(find(keys, "#clip").right < 500f);
        assertTrue(find(keys, "あ").right < find(keys, "か").left);
        assertTrue(find(keys, "さ").right < find(keys, "#del").left);
        assertEquals(976f, find(keys, "#del").right, EPSILON);
        assertEquals(find(keys, "あ").width(), find(keys, "#clip").width(), EPSILON);
    }

    @Test public void splitNumberPadFollowsTheKanaPad() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.japaneseNumbers(), true));
        for (String digit : new String[] {"1", "5", "9", "0"}) {
            assertTrue(digit, find(keys, digit).left > 500f);
        }
        assertEquals(24f, find(keys, "#jp").left, EPSILON);
        assertEquals(24f, find(keys, "-").left, EPSILON);
    }

    @Test public void returnSpansTwoRowsOnTheKanaPad() {
        for (boolean split : new boolean[] {false, true}) {
            List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.japaneseKana(), split));
            KeyLayout.Key enter = find(keys, "#enter");
            assertEquals(300f, enter.top, EPSILON);
            assertEquals(300f + 90f + 100f, enter.bottom, EPSILON);
            // Bottom-right is the same key, not a dead filler.
            int hit = KeyLayout.hitTest(keys, enter.centerX(), 450f, 3, 4);
            assertEquals("#enter", keys.get(hit).value);
        }
    }

    @Test public void clipboardNeverSplits() {
        KeyboardMode clip = KeyboardMode.english().withClipboard(true);
        List<KeyLayout.Key> keys = KeyLayout.build(input(clip, true));
        KeyLayout.Key placeholder = keys.get(keys.size() - 1);
        assertEquals(24f, placeholder.left, EPSILON);
        assertEquals(976f, placeholder.right, EPSILON);
    }

    @Test public void japanesePanelHasNoDeadKeys() {
        for (boolean split : new boolean[] {false, true}) {
            for (KeyLayout.Key key : KeyLayout.build(input(KeyboardMode.japaneseKana(), split))) {
                assertFalse(key.isInert());
            }
        }
    }
}
