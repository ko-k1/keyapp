package dev.kxki.keyapp.keyboard;

import android.graphics.RectF;

import dev.kxki.keyapp.kana.FlickMap;

import java.util.ArrayList;
import java.util.List;

/** One finger on the keyboard, from touch down to release. */
public final class KeyPress {
    /** What a finger that started on the bar or the open list moves. */
    public enum BarDrag { NONE, STRIP, LIST, EXPANSION }

    private static final long LONG_AGO = Long.MIN_VALUE / 2;

    public final int id;
    /** Grows with every press; two fingers may land in the same millisecond. */
    public final int order;
    /** Started on the candidate bar or list instead of the keys. */
    public final boolean onBar;
    /** Null when the finger is on no key. */
    public final KeyLayout.Key key;
    public final float downX;
    public final float downY;
    public final long downTime;
    public float x;
    public float y;
    /** Position up to which scrolling was applied. */
    public float scrolledX;
    public float scrolledY;
    public BarDrag barDrag = BarDrag.NONE;
    /** Highlighted candidate or bar button. */
    public RectF highlight;
    /** What was under the finger when it went down on the bar. */
    public CandidateBar.Hit barHit;
    /** The finger scrolls, so its release is not a tap. */
    public boolean dragging;
    /** A long press already acted; the release must not also type. */
    public boolean consumed;
    /** Clipboard entry under the finger when it went down. */
    public String clipboardText;
    /** Pending long-press action. */
    public Runnable pending;

    // Space held down: the keyboard is a trackpad.
    public boolean movesCursor;
    public float cursorX;
    public float cursorY;
    public float cursorEventX;
    public long cursorEventTime;

    // Flick feedback inside the key: center label and its four directions.
    public String[] flicks;
    public boolean flickVisible;
    public boolean flickHints;
    public int flickFrom;
    public int flickTo;
    private long flickChangeMs = LONG_AGO;

    public KeyPress(int id, int order, boolean onBar, KeyLayout.Key key, float x, float y,
            long eventTime) {
        this.id = id;
        this.order = order;
        this.onBar = onBar;
        this.key = key;
        this.downX = x;
        this.downY = y;
        this.downTime = eventTime;
        this.x = x;
        this.y = y;
        this.scrolledX = x;
        this.scrolledY = y;
        this.cursorX = x;
        this.cursorY = y;
        this.cursorEventX = x;
        this.cursorEventTime = eventTime;
    }

    /**
     * Keys in {@code down} that were pressed before {@code released}, oldest
     * first. Fast typing overlaps, and the order of the presses is the one that
     * was meant. Panel keys are left out: the released key was still pressed on
     * the panel they would leave.
     */
    public static List<KeyPress> pressedBefore(KeyPress released, List<KeyPress> down) {
        List<KeyPress> earlier = new ArrayList<>();
        for (KeyPress press : down) {
            if (press.order < released.order && press.wouldType()
                    && !KeyboardMode.isPanelKey(press.key.value)) {
                earlier.add(press);
            }
        }
        earlier.sort((a, b) -> Integer.compare(a.order, b.order));
        return earlier;
    }

    /** Whether lifting the finger now types the key under it. */
    public boolean wouldType() {
        return key != null && !onBar && !dragging && !consumed && !movesCursor;
    }

    /** Starts to move something; the way it took to notice does not count. */
    public void startBarDrag(BarDrag drag, float slop) {
        barDrag = drag;
        scrolledX = downX + KeyboardGeometry.clamp(x - downX, -slop, slop);
        scrolledY = downY + KeyboardGeometry.clamp(y - downY, -slop, slop);
    }

    /** Prepares flick feedback; the center shows what is printed on the key. */
    public void setFlicks(String[] row) {
        flicks = row.clone();
        if (!key.label.isEmpty()) flicks[0] = key.label;
    }

    public boolean showsFlick() { return flickVisible && flicks != null; }

    public float flickProgress(long nowMs) { return FlickSlide.progress(nowMs - flickChangeMs); }

    /** Starts a slide when the finger points at another character; true if it does. */
    public boolean updateFlick(float thresholdPx, long nowMs) {
        int selected = FlickMap.flickIndex(x - downX, y - downY, thresholdPx);
        if (selected >= flicks.length) selected = 0;
        if (selected == flickTo) return false;
        // Changed again mid-slide: whatever is mostly visible slides out.
        if (flickProgress(nowMs) >= 0.5f) flickFrom = flickTo;
        flickTo = selected;
        flickChangeMs = flickFrom == flickTo ? LONG_AGO : nowMs;
        return true;
    }
}
