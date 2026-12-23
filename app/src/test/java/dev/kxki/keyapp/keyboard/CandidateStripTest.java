package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import dev.kxki.keyapp.ime.ImeCandidate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CandidateStripTest {
    /** Suggestions that arrive while the finger is down must not change the choice. */
    @Test public void aPressedCandidateIsFoundAgainOrGone() {
        ImeCandidate pressed = new ImeCandidate(1, "hello", "", false);
        ImeCandidate moved = new ImeCandidate(0, "hello", "", false);
        ImeCandidate other = new ImeCandidate(1, "help", "", false);
        ImeCandidate twin = new ImeCandidate(1, "hello", "", true);
        assertSame(moved, CandidateStrip.find(Arrays.asList(other, moved), pressed));
        assertSame(twin, CandidateStrip.find(Arrays.asList(moved, twin), pressed));
        assertNull(CandidateStrip.find(Collections.singletonList(other), pressed));
        assertNull(CandidateStrip.find(Collections.emptyList(), pressed));
    }

    private static List<ImeCandidate> items(boolean... focused) {
        List<ImeCandidate> out = new ArrayList<>();
        for (int i = 0; i < focused.length; i++) {
            out.add(new ImeCandidate(i, "v" + i, "", focused[i]));
        }
        return out;
    }

    @Test public void sameContentIgnoresFocus() {
        // Focus is tracked separately; content equality must not reset scroll on focus moves.
        assertTrue(CandidateStrip.sameContent(items(true, false), items(false, false)));
    }

    @Test public void differentValuesAreDifferent() {
        List<ImeCandidate> a = Collections.singletonList(new ImeCandidate(1, "火", "", false));
        List<ImeCandidate> b = Collections.singletonList(new ImeCandidate(1, "蚊", "", false));
        assertFalse(CandidateStrip.sameContent(a, b));
    }

    @Test public void nullTextIsNormalized() {
        ImeCandidate candidate = new ImeCandidate(1, null, null, false);
        assertEquals("", candidate.value);
        assertEquals("", candidate.label);
    }

    @Test public void focusedIdFindsFocused() {
        assertEquals(1, CandidateStrip.focusedId(items(false, true, false)));
        assertEquals(Integer.MIN_VALUE, CandidateStrip.focusedId(items(false, false)));
    }

    @Test public void revealScrollsJustFarEnough() {
        // Viewport 150: an item at 208..308 needs its right edge in view.
        assertEquals(158f, CandidateStrip.reveal(0f, 150f, 208f, 308f, 158f), 0f);
        assertEquals(104f, CandidateStrip.reveal(158f, 150f, 104f, 204f, 158f), 0f);
    }

    @Test public void revealLeavesVisibleItemsAlone() {
        assertEquals(20f, CandidateStrip.reveal(20f, 150f, 30f, 130f, 158f), 0f);
    }

    @Test public void revealPrefersTheStartOfAnItemWiderThanTheStrip() {
        assertEquals(200f, CandidateStrip.reveal(0f, 150f, 200f, 500f, 400f), 0f);
    }

    @Test public void revealStaysInRange() {
        assertEquals(0f, CandidateStrip.reveal(40f, 150f, 0f, 60f, 0f), 0f);
    }
}
