package dev.kxki.keyapp.keyboard;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.List;

/**
 * Pure candidate-strip math: content equality, focus tracking and horizontal
 * scroll settlement, kept free of Android types so it is unit-testable.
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

    public static int focusedId(List<ImeCandidate> source) {
        if (source == null) return Integer.MIN_VALUE;
        for (ImeCandidate item : source) if (item.focused) return item.id;
        return Integer.MIN_VALUE;
    }

    public static int focusedIndex(List<ImeCandidate> source) {
        if (source == null) return -1;
        for (int i = 0; i < source.size(); i++) if (source.get(i).focused) return i;
        return -1;
    }

    /**
     * Settles the strip scroll so the focused chip is visible.
     *
     * @param widths chip widths in px, parallel to {@code items}
     * @param gapPx space between chips in px
     * @param availableWidthPx visible strip width in px
     * @param currentScroll current scroll in px
     * @param revealFocused whether to bring the focused chip into view
     * @return settled scroll in px, clamped to [0, maxScroll]
     */
    public static float settleScroll(List<ImeCandidate> items, float[] widths, float gapPx,
            float availableWidthPx, float currentScroll, boolean revealFocused) {
        if (items == null || items.isEmpty() || widths == null
                || widths.length < items.size() || availableWidthPx <= 0) {
            return 0f;
        }
        float maxScroll = maxScroll(widths, items.size(), gapPx, availableWidthPx);
        float settled = Math.max(0f, Math.min(currentScroll, maxScroll));
        int focused = revealFocused ? focusedIndex(items) : -1;
        if (focused >= 0) {
            float focusedLeft = 0f;
            for (int i = 0; i < focused; i++) focusedLeft += widths[i] + gapPx;
            float focusedRight = focusedLeft + widths[focused];
            if (focusedLeft < settled) settled = focusedLeft;
            else if (focusedRight > settled + availableWidthPx) {
                settled = focusedRight - availableWidthPx;
            }
        }
        return Math.max(0f, Math.min(settled, maxScroll));
    }

    public static float maxScroll(float[] widths, int count, float gapPx, float availableWidthPx) {
        if (widths == null || count <= 0 || availableWidthPx <= 0) return 0f;
        float content = -gapPx;
        for (int i = 0; i < count && i < widths.length; i++) content += widths[i] + gapPx;
        return Math.max(0f, Math.max(0f, content) - availableWidthPx);
    }
}
