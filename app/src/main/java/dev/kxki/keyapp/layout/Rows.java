package dev.kxki.keyapp.layout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Row-building helpers shared by the panels.
 *
 * <p>Split QWERTY-style panels use natural stagger: each half is
 * {@link #SPLIT_HALF_PITCHES} key pitches wide, the home row sits half a key
 * in, ⇧ and ⌫ are 1.5 keys wide, and the gap follows the stagger (t|y, g|h and
 * v|b are all one pitch plus the split gap apart).
 */
final class Rows {
    static final String DEFAULT_ENTER_QWERTY = "↵";
    static final String DEFAULT_ENTER_TWELVE_KEY = "return";
    static final float SPLIT_HALF_PITCHES = 5.5f;
    static final float SPLIT_WIDE_KEY = 1.5f;

    private Rows() {}

    static String enterLabel(String requested, String fallback) {
        return requested == null || requested.isEmpty() ? fallback : requested;
    }

    /**
     * Bottom row with a space bar. In split mode each thumb gets its own
     * space bar, filling its half up to the gap.
     */
    static RowSpec spaceRow(boolean split, KeySpec left1, KeySpec left2,
            KeySpec right1, KeySpec right2) {
        if (split) {
            float space = SPLIT_HALF_PITCHES - 2f;
            return RowSpec.of(left1, left2, KeySpec.key("space", " ", space),
                    KeySpec.key("space", " ", space), right1, right2).splitAt(3);
        }
        return RowSpec.of(left1, left2, KeySpec.key("space", " ", 4f), right1, right2);
    }

    /** Ten-key top row: 5|5, the right half starts half a pitch in. */
    static RowSpec splitTopRow(KeySpec[] keys) {
        return RowSpec.of(keys).splitAt(5).rightOffset(SPLIT_HALF_PITCHES - 5f);
    }

    /** Home row a-l: half a key in on the left, ending half a key short on the right. */
    static RowSpec splitHomeRow(KeySpec[] keys) {
        return RowSpec.of(keys).splitAt(5).leftOffset(0.5f).rightOffset(1f);
    }

    /** ⇧ + seven keys + ⌫, with wide ⇧/⌫ flush to the outer edges. */
    static RowSpec splitShiftRow(KeySpec shift, KeySpec[] middle, KeySpec delete) {
        List<KeySpec> keys = new ArrayList<>(middle.length + 2);
        keys.add(shift.withWeight(SPLIT_WIDE_KEY));
        keys.addAll(Arrays.asList(middle));
        keys.add(delete.withWeight(SPLIT_WIDE_KEY));
        return RowSpec.of(keys).splitAt(5).rightOffset(1f);
    }

    static List<KeySpec> concat(KeySpec[]... groups) {
        List<KeySpec> out = new ArrayList<>();
        for (KeySpec[] group : groups) out.addAll(Arrays.asList(group));
        return out;
    }

    /**
     * 12-key pad rows: column 0 and 4 are function keys, 1-3 the pad itself.
     * Split mode keeps the normal key order and opens the gap after the first
     * column: the left thumb gets clip/ABC/123, the right thumb flicks the
     * whole pad and keeps ⌫/space/return, as in one-handed portrait use.
     */
    static List<RowSpec> twelveKey(KeySpec[][] grid, boolean split) {
        List<RowSpec> rows = new ArrayList<>(grid.length);
        for (KeySpec[] row : grid) {
            RowSpec spec = RowSpec.of(row);
            rows.add(split ? spec.splitAt(1) : spec);
        }
        return rows;
    }
}
