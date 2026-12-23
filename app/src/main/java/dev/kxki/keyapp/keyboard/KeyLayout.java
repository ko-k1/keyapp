package dev.kxki.keyapp.keyboard;

import android.graphics.RectF;

import dev.kxki.keyapp.ClipboardLogic;

import java.util.Collections;
import java.util.List;

/**
 * Hit-testable key model plus the facade that turns a mode and pixel metrics
 * into placed keys. Panels describe rows declaratively
 * ({@link dev.kxki.keyapp.layout.LayoutRegistry}); {@link KeyPlacer} owns the
 * geometry, including split mode.
 */
public final class KeyLayout {
    private KeyLayout() {}

    public static final class Key {
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;
        public final String label;
        public final String value;
        private RectF rect;

        public Key(float left, float top, float right, float bottom, String label, String value) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.label = label == null ? "" : label;
            this.value = value == null ? "" : value;
        }

        /**
         * Cached rect for drawing; callers must not mutate it. Created lazily so
         * the layout model stays usable in plain JVM tests.
         */
        public RectF rect() {
            if (rect == null) rect = new RectF(left, top, right, bottom);
            return rect;
        }

        /** Keys without a value are visual fillers: no press state, haptics or action. */
        public boolean isInert() {
            return value.isEmpty();
        }

        public float centerX() { return (left + right) / 2f; }
        public float centerY() { return (top + bottom) / 2f; }
        public float width() { return right - left; }
        public float height() { return bottom - top; }

        /** Value comparison without allocating rects (hot path: pressed-key highlight). */
        public boolean sameBounds(Key other) {
            return other != null && left == other.left && top == other.top
                    && right == other.right && bottom == other.bottom;
        }
    }

    /** All inputs {@link #build} needs; metrics are in px. */
    public static final class Input {
        public KeyboardMode mode = KeyboardMode.initial();
        public List<String> clipboardHistory = Collections.emptyList();
        public int clipboardScroll;
        public int visibleClipboardRows = ClipboardLogic.VISIBLE_ROWS;
        /** Label of the enter key; reflects the editor action (search, send...). */
        public String enterLabel = "";
        /** Kana is being composed, so space converts and return confirms. */
        public boolean composing;
        public float leftPx;
        public float topPx;
        public float widthPx;
        public float keyHeightPx;
        public float pitchPx;
        public float gapPx;
        public float marginPx;
        /** Split the panel into left/right halves (rows that support it). */
        public boolean split;
        /** Empty space between the halves in split mode. */
        public float splitGapPx;
    }

    public static List<Key> build(Input in) {
        return KeyPlacer.place(dev.kxki.keyapp.layout.LayoutRegistry.rows(in), in);
    }

    /**
     * Nearest-key hit test with slop. Returns the key index, or -1 when the
     * touch is outside the key grid or in an empty area such as the split gap.
     */
    public static int hitTest(
            List<Key> keys, float x, float y, float horizontalSlopPx, float verticalSlopPx) {
        if (keys.isEmpty()) return -1;
        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (Key key : keys) {
            left = Math.min(left, key.left);
            top = Math.min(top, key.top);
            right = Math.max(right, key.right);
            bottom = Math.max(bottom, key.bottom);
        }
        if (x < left || x >= right || y < top || y >= bottom) return -1;

        int best = -1;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < keys.size(); i++) {
            Key key = keys.get(i);
            if (x < key.left - horizontalSlopPx || x >= key.right + horizontalSlopPx
                    || y < key.top - verticalSlopPx || y >= key.bottom + verticalSlopPx) continue;
            float dx = Math.max(key.left - x, Math.max(0, x - key.right));
            float dy = Math.max(key.top - y, Math.max(0, y - key.bottom));
            float distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                best = i;
                bestDistance = distance;
            }
        }
        return best;
    }
}
