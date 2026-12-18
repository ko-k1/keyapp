package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.kxki.keyapp.ime.ImeCandidate;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CandidateStripTest {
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

    @Test public void settleRevealsFocusedChip() {
        List<ImeCandidate> list = items(false, false, true);
        float[] widths = {100f, 100f, 100f};
        // Available 150px: chips 0-1 visible at scroll 0; focused chip 2 must scroll in.
        float settled = CandidateStrip.settleScroll(list, widths, 4f, 150f, 0f, true);
        assertTrue(settled > 0f);
        assertTrue(settled <= CandidateStrip.maxScroll(widths, 3, 4f, 150f) + 0.001f);
    }

    @Test public void settleKeepsManualScrollWhenNotRevealing() {
        List<ImeCandidate> list = items(true, false, false);
        float[] widths = {100f, 100f, 100f};
        assertEquals(120f, CandidateStrip.settleScroll(list, widths, 4f, 150f, 120f, false), 0f);
    }

    @Test public void emptyStripHasNoScroll() {
        assertEquals(0f, CandidateStrip.maxScroll(new float[0], 0, 4f, 150f), 0f);
    }
}
