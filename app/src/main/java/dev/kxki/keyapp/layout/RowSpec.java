package dev.kxki.keyapp.layout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * One keyboard row plus how it divides in split mode.
 *
 * <p>In split mode the keys before {@link #splitAt} go to the left half and the
 * rest to the right half; each half is laid out on a shared key pitch so rows
 * stay aligned. {@link #leftOffset}/{@link #rightOffset} shift a group inside
 * its half, in key pitches, which is how a shorter half reproduces the usual
 * QWERTY stagger. Rows with {@link #NO_SPLIT} always span the full width.
 */
public final class RowSpec {
    public static final int NO_SPLIT = -1;

    public final List<KeySpec> keys;
    public final int splitAt;
    public final float leftOffset;
    public final float rightOffset;

    private RowSpec(List<KeySpec> keys, int splitAt, float leftOffset, float rightOffset) {
        this.keys = Collections.unmodifiableList(new ArrayList<>(keys));
        this.splitAt = splitAt > 0 && splitAt < keys.size() ? splitAt : NO_SPLIT;
        this.leftOffset = Math.max(0f, leftOffset);
        this.rightOffset = Math.max(0f, rightOffset);
    }

    public static RowSpec of(KeySpec... keys) {
        return new RowSpec(Arrays.asList(keys), NO_SPLIT, 0f, 0f);
    }

    public static RowSpec of(List<KeySpec> keys) {
        return new RowSpec(keys, NO_SPLIT, 0f, 0f);
    }

    public RowSpec splitAt(int index) {
        return new RowSpec(keys, index, leftOffset, rightOffset);
    }

    public RowSpec leftOffset(float pitches) {
        return new RowSpec(keys, splitAt, pitches, rightOffset);
    }

    public RowSpec rightOffset(float pitches) {
        return new RowSpec(keys, splitAt, leftOffset, pitches);
    }

    public boolean isSplittable() {
        return splitAt != NO_SPLIT;
    }

    public List<KeySpec> leftKeys() {
        return isSplittable() ? keys.subList(0, splitAt) : keys;
    }

    public List<KeySpec> rightKeys() {
        return isSplittable() ? keys.subList(splitAt, keys.size()) : Collections.emptyList();
    }

    static float weight(List<KeySpec> keys) {
        float total = 0f;
        for (KeySpec key : keys) total += key.weight;
        return total;
    }

    /** Pitches the left group needs, including its offset. */
    public float leftUnits() {
        return leftOffset + weight(leftKeys());
    }

    /** Pitches the right group needs, including its offset. */
    public float rightUnits() {
        return rightOffset + weight(rightKeys());
    }

    public float totalWeight() {
        return weight(keys);
    }
}
