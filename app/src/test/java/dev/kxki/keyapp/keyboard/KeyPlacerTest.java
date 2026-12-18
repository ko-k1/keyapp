package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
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
        // The widest half (5 keys + 1 offset on row 3) fills the half exactly.
        float halfWidth = (952f - 200f) / 2f;
        assertEquals(976f, find(keys, "p").right, EPSILON);
        assertEquals(24f + halfWidth, find(keys, "t").right, EPSILON);
        // Stagger: row 2's right half starts half a pitch in.
        assertEquals(find(keys, "y").left + (width + 6f) / 2f, find(keys, "h").left, EPSILON);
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

    @Test public void splitTwelveKeyKeepsThePadTogether() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.japaneseKana(), true));
        for (String kana : new String[] {"あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "わ"}) {
            assertTrue(kana + " belongs to the left pad", find(keys, kana).right < 500f);
        }
        assertTrue(find(keys, "#del").left > 500f);
        assertTrue(find(keys, "#clip").left > 500f);
        assertTrue(find(keys, "#clip").right < find(keys, "#del").left);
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

    @Test public void inertFillersAreNotActions() {
        List<KeyLayout.Key> keys = KeyLayout.build(input(KeyboardMode.japaneseKana(), false));
        int inert = 0;
        for (KeyLayout.Key key : keys) if (key.isInert()) inert++;
        assertEquals(1, inert);
    }
}
