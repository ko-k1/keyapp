package dev.kxki.keyapp.keyboard;

import dev.kxki.keyapp.layout.KeySpec;
import dev.kxki.keyapp.layout.RowSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure geometry: places declarative rows into pixel rects.
 *
 * <p>Full-width rows divide the row width by key weight, exactly like the
 * original fixed layouts. In split mode each splittable row is divided into
 * two halves separated by {@link KeyLayout.Input#splitGapPx}; both halves use
 * one shared key pitch (the widest half decides it), so keys keep the same
 * size across rows and halves and stacked rows line up.
 */
public final class KeyPlacer {
    private KeyPlacer() {}

    public static List<KeyLayout.Key> place(List<RowSpec> rows, KeyLayout.Input in) {
        List<KeyLayout.Key> keys = new ArrayList<>();
        float contentLeft = in.leftPx + in.marginPx;
        float contentWidth = Math.max(0f, in.widthPx - in.marginPx * 2);
        boolean split = in.split && anySplittable(rows);
        float halfWidth = split ? Math.max(0f, (contentWidth - in.splitGapPx) / 2f) : 0f;
        float halfUnits = split ? maxHalfUnits(rows) : 0f;
        float unit = split && halfUnits > 0
                ? Math.max(0f, (halfWidth - in.gapPx * (halfUnits - 1)) / halfUnits) : 0f;
        float rightHalfLeft = contentLeft + contentWidth - halfWidth;

        for (int row = 0; row < rows.size(); row++) {
            RowSpec spec = rows.get(row);
            float top = in.topPx + in.pitchPx * row;
            if (split && spec.isSplittable()) {
                placeGroup(keys, spec.leftKeys(),
                        contentLeft + spec.leftOffset * (unit + in.gapPx), top, unit, in);
                placeGroup(keys, spec.rightKeys(),
                        rightHalfLeft + spec.rightOffset * (unit + in.gapPx), top, unit, in);
            } else {
                placeFullRow(keys, spec.keys, contentLeft, contentWidth, top, in);
            }
        }
        return keys;
    }

    /** Original fixed-layout math: key width is weight x unit, gaps only between keys. */
    private static void placeFullRow(List<KeyLayout.Key> out, List<KeySpec> specs,
            float left, float width, float top, KeyLayout.Input in) {
        if (specs.isEmpty()) return;
        float totalWeight = 0f;
        for (KeySpec spec : specs) totalWeight += spec.weight;
        float unit = Math.max(0f, (width - in.gapPx * (specs.size() - 1)) / totalWeight);
        float x = left;
        for (KeySpec spec : specs) {
            float keyWidth = spec.weight * unit;
            emit(out, spec, x, top, x + keyWidth, in);
            x += keyWidth + in.gapPx;
        }
    }

    /** Pitch-aligned placement: a weight-w key spans w pitches minus one gap. */
    private static void placeGroup(List<KeyLayout.Key> out, List<KeySpec> specs,
            float left, float top, float unit, KeyLayout.Input in) {
        float x = left;
        for (KeySpec spec : specs) {
            float keyWidth = spec.weight * unit + (spec.weight - 1f) * in.gapPx;
            emit(out, spec, x, top, x + keyWidth, in);
            x += keyWidth + in.gapPx;
        }
    }

    private static void emit(List<KeyLayout.Key> out, KeySpec spec, float left, float top,
            float right, KeyLayout.Input in) {
        if (spec.spacer) return;
        float bottom = top + in.keyHeightPx + in.pitchPx * (spec.rowSpan - 1);
        out.add(new KeyLayout.Key(left, top, right, bottom, spec.label, spec.value));
    }

    static boolean anySplittable(List<RowSpec> rows) {
        for (RowSpec row : rows) if (row.isSplittable()) return true;
        return false;
    }

    /** Pitches one half must hold so every splittable row fits. */
    static float maxHalfUnits(List<RowSpec> rows) {
        float units = 0f;
        for (RowSpec row : rows) {
            if (!row.isSplittable()) continue;
            units = Math.max(units, Math.max(row.leftUnits(), row.rightUnits()));
        }
        return units;
    }
}
