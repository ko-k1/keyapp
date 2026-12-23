package dev.kxki.keyapp.keyboard;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.List;

/**
 * Pure candidate-list helpers: content equality, focus tracking and scrolling
 * an item into view, kept free of Android types so they are unit-testable.
 */
public final class CandidateStrip {
    private CandidateStrip() {}

    /** Same ids/values/labels in order; focus is deliberately ignored. */
    public static boolean sameContent(List<ImeCandidate> first, List<ImeCandidate> second) {
        if (first == second) return true;
        if (first == null || second == null || first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            ImeCandidate a = first.get(i);
            ImeCandidate b = second.get(i);
            if (a.id != b.id || !a.value.equals(b.value) || !a.label.equals(b.label)) return false;
        }
        return true;
    }

    /**
     * The candidate that was {@code pressed}, as it is offered now: new
     * suggestions can arrive while the finger is down.
     *
     * @return null when it is gone; whatever took its place was not chosen
     */
    public static ImeCandidate find(List<ImeCandidate> source, ImeCandidate pressed) {
        ImeCandidate found = null;
        for (ImeCandidate candidate : source) {
            if (!candidate.value.equals(pressed.value)) continue;
            if (candidate.id == pressed.id) return candidate;
            if (found == null) found = candidate;
        }
        return found;
    }

    public static int focusedId(List<ImeCandidate> source) {
        int index = focusedIndex(source);
        return index < 0 ? Integer.MIN_VALUE : source.get(index).id;
    }

    public static int focusedIndex(List<ImeCandidate> source) {
        if (source == null) return -1;
        for (int i = 0; i < source.size(); i++) if (source.get(i).focused) return i;
        return -1;
    }

    /**
     * Smallest scroll change that shows the item [start, end] in a viewport.
     *
     * @return the scroll position, within [0, maxScroll]
     */
    public static float reveal(
            float scroll, float viewport, float start, float end, float maxScroll) {
        float settled = scroll;
        if (end > settled + viewport) settled = end - viewport;
        if (start < settled) settled = start;
        return KeyboardGeometry.clamp(settled, 0f, Math.max(0f, maxScroll));
    }
}
