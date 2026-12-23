package dev.kxki.keyapp.keyboard;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.animation.AnimationUtils;
import android.widget.OverScroller;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.Collections;
import java.util.List;

/**
 * State, geometry and scrolling of the bar above the keys and of the candidate
 * list that is pulled down from it. {@link CandidateBarPainter} draws it.
 *
 * <p>Japanese panels show a scrolling strip. When not everything fits, a swipe
 * down or the arrow opens a {@link CandidateList} over the keys that continues
 * where the strip ends; the IME window keeps its size, so the app below never
 * re-lays out.
 * Latin panels show up to three equal slots. The privacy lock on the left is
 * always there, so password fields visibly show private mode.
 *
 * <p>Texts are measured when candidates or the frame change, never per frame.
 */
public final class CandidateBar {
    public enum Target { NONE, PRIVACY, ADD_WORD, EXPAND, CANDIDATE }

    /** Result of a hit test; {@code candidate} is set for CANDIDATE. */
    public static final class Hit {
        public final Target target;
        public final ImeCandidate candidate;
        public final RectF rect;

        Hit(Target target, ImeCandidate candidate, RectF rect) {
            this.target = target;
            this.candidate = candidate;
            this.rect = rect;
        }
    }

    private static final Hit MISS = new Hit(Target.NONE, null, null);
    static final float PILL_INSET_DP = 5f;
    static final float PILL_RADIUS_DP = 10f;
    private static final float CHIP_MIN_DP = 44f;
    private static final float CHIP_PADDING_DP = 24f;
    private static final float CELL_PADDING_DP = 20f;
    private static final float LIST_SIDE_DP = 6f;
    /** How far the words follow a finger that pulls although nothing is hidden. */
    private static final float GIVE_DP = 6f;
    /** Words at the end of the strip that open with the list are gone this early. */
    private static final float TAIL_FADE = 0.35f;

    private final float density;
    private final OverScroller stripScroller;
    private final OverScroller listScroller;
    private final TextPaint measure = new TextPaint();

    private List<ImeCandidate> candidates = Collections.emptyList();
    private boolean available = true;
    private boolean privateMode;
    private boolean japanese;

    private final ListExpansion expansion = new ListExpansion();
    private CandidateList list = CandidateList.EMPTY;
    /** Folds away with its old words while the bar already shows new ones. */
    private CandidateList leaving;

    private boolean dirty = true;
    private boolean revealFocused;
    private float stripScroll;

    // Geometry of the last layout().
    float left;
    float right;
    private float listBottom;
    float stripLeft;
    float stripRight;
    private float stripMaxScroll;
    /** Candidates that fit the unscrolled strip; the open list shows the others. */
    private int inStrip;
    float[] textWidths = new float[0];
    /** Left edge of every candidate in the bar, without scrolling, plus the end. */
    private float[] edges = new float[1];
    private final RectF scratch = new RectF();

    public CandidateBar(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        stripScroller = new OverScroller(context);
        listScroller = new OverScroller(context);
        measure.setTextSize(dp(KeyboardTheme.CANDIDATE_TEXT_DP));
    }

    // ------------------------------------------------------------------- state

    public float barHeight() { return dp(KeyboardTheme.CANDIDATE_BAR_DP); }

    /** Replaces the candidates; an open list folds away, since the user picked or typed on. */
    public void setCandidates(List<ImeCandidate> next) {
        List<ImeCandidate> value = next == null ? Collections.emptyList() : next;
        boolean contentChanged = !CandidateStrip.sameContent(candidates, value);
        boolean focusChanged =
                CandidateStrip.focusedId(candidates) != CandidateStrip.focusedId(value);
        candidates = value;
        revealFocused |= contentChanged || focusChanged;
        if (!contentChanged) {
            if (!list.isEmpty()) list.setItems(value);
            return;
        }
        dirty = true;
        stopFling();
        stripScroll = 0f;
        // A finger that is pulling right now goes on with the new words.
        if (!expansion.isPulled() && expansion.fraction() > 0f) {
            if (leaving == null) leaving = list;
            collapse();
        }
        list = CandidateList.EMPTY;
    }

    public void setEngineState(boolean engineAvailable, boolean isPrivate) {
        if (available == engineAvailable && privateMode == isPrivate) return;
        available = engineAvailable;
        privateMode = isPrivate;
        dirty = true; // the add-word button comes and goes
    }

    /** Switches between strip and slots; candidates of the other language are gone. */
    public void setJapanese(boolean enabled) {
        if (japanese == enabled) return;
        japanese = enabled;
        setCandidates(Collections.emptyList());
        dirty = true;
    }

    public void reset() {
        setCandidates(Collections.emptyList());
        available = true;
        dirty = true;
        close();
    }

    /** At once, without a transition. */
    private void close() {
        expansion.snap(false);
        leaving = null;
    }

    /** Open, or on its way there. */
    public boolean isExpanded() { return expansion.isOpen(); }

    /** The list takes the touches that would otherwise reach the keys. */
    public boolean coversKeys() {
        return isExpanded() || (expansion.isPulled() && showsExpand());
    }

    /** How much of the list is out: 0 shows only the keys, 1 (or a bit more) only the list. */
    public float expansion() { return shownList().isEmpty() ? 0f : expansion.fraction(); }

    public boolean isPrivate() { return privateMode; }

    public boolean isJapanese() { return japanese; }

    public List<ImeCandidate> candidates() { return candidates; }

    public void collapse() {
        if (isExpanded()) moveTo(false);
    }

    /** Kana-only notice: Japanese entry without Mozc and nothing to choose. */
    public boolean showsUnavailableNotice() {
        return japanese && !available && candidates.isEmpty();
    }

    /** "+" registers a word; user words work even without Mozc. */
    public boolean showsAddWord() {
        return japanese && !candidates.isEmpty() && !privateMode;
    }

    public boolean showsExpand() { return japanese && inStrip < candidates.size(); }

    public void toggleExpanded() {
        boolean open = !isExpanded() && showsExpand();
        if (open) prepareList();
        moveTo(open);
    }

    private void moveTo(boolean open) {
        expansion.moveTo(open, 0f, now());
        skipDisabledAnimation();
    }

    /** The user can turn animations off for the whole system. */
    private void skipDisabledAnimation() {
        if (ValueAnimator.areAnimatorsEnabled()) return;
        expansion.snap(expansion.isOpen());
        leaving = null;
    }

    /** The current words, from the top or from the focused one. */
    private void prepareList() {
        leaving = null;
        if (expansion.fraction() > 0f) return;
        listScroller.forceFinished(true);
        list.scrollTo(0f);
        int focused = CandidateStrip.focusedIndex(candidates);
        if (focused >= list.first && focused < list.end()) list.reveal(focused);
    }

    private static long now() { return AnimationUtils.currentAnimationTimeMillis(); }

    // ---------------------------------------------------------------- geometry

    /**
     * Places everything for the frame [left, right] with the list area ending
     * at {@code bottom}. Does nothing when no input changed, so callers run it
     * before drawing and before hit-testing.
     */
    public void layout(float frameLeft, float frameRight, float bottom) {
        if (dirty || left != frameLeft || right != frameRight || listBottom != bottom) {
            dirty = false;
            left = frameLeft;
            right = frameRight;
            listBottom = bottom;
            place();
            revealFocused = true;
        }
        if (!revealFocused) return;
        revealFocused = false;
        if (japanese) revealFocused();
    }

    private void place() {
        int count = candidates.size();
        float button = dp(KeyboardTheme.BAR_BUTTON_DP);
        stripLeft = left + button;
        stripRight = right - (showsAddWord() ? button : dp(LIST_SIDE_DP));
        if (textWidths.length < count) textWidths = new float[count];
        if (edges.length < count + 1) edges = new float[count + 1];
        float available = Math.max(0f, stripRight - stripLeft);
        float x = 0f;
        for (int i = 0; i < count; i++) {
            textWidths[i] = measure.measureText(candidates.get(i).value);
            edges[i] = x;
            x += japanese ? Math.max(dp(CHIP_MIN_DP), textWidths[i] + dp(CHIP_PADDING_DP))
                    : available / count;
        }
        edges[count] = x;
        inStrip = count;
        stripMaxScroll = 0f;
        if (japanese && x > available) {
            stripRight -= button; // room to expand
            available = Math.max(0f, available - button);
            stripMaxScroll = x - available;
            while (inStrip > 0 && edges[inStrip] > available) inStrip--;
        }
        stripScroll = KeyboardGeometry.clamp(stripScroll, 0f, stripMaxScroll);
        if (isExpanded() && !showsExpand()) close();
        float listScroll = list.scroll();
        scratch.set(left + dp(LIST_SIDE_DP), barHeight(), right - dp(LIST_SIDE_DP), listBottom);
        list = new CandidateList(candidates, inStrip, textWidths, scratch,
                dp(KeyboardTheme.CANDIDATE_ROW_DP), dp(KeyboardTheme.CANDIDATE_COLUMN_DP),
                dp(CELL_PADDING_DP));
        list.scrollTo(listScroll);
    }

    private void revealFocused() {
        int focused = CandidateStrip.focusedIndex(candidates);
        if (focused < 0) return;
        if (!isExpanded()) {
            stripScroll = CandidateStrip.reveal(stripScroll, stripRight - stripLeft,
                    edges[focused], edges[focused + 1], stripMaxScroll);
        }
        if (focused >= inStrip) list.reveal(focused);
    }

    /** The list that is out now; may still be the one of the previous candidates. */
    CandidateList shownList() { return leaving != null ? leaving : list; }

    /** Candidates from here on move to the list while it opens. */
    int inStrip() { return inStrip; }

    /** How visible those still are in the strip. */
    float tailPresence() { return Math.max(0f, 1f - expansion() / TAIL_FADE); }

    /** How far down the list has come; its candidates are complete {@link #listFeather} above. */
    public float listEdge() { return shownList().edge(expansion.fraction()); }

    public float listFeather() { return shownList().rowHeight * 1.3f; }

    /** Vertical shift of the words when there is nothing to pull out. */
    public float give() {
        if (!shownList().isEmpty()) return 0f;
        return Math.min(1f, expansion.fraction() / ListExpansion.GIVE) * dp(GIVE_DP);
    }

    /** The strip returns to its start while the list opens, which continues it. */
    private float stripOffset() {
        return stripScroll * (1f - KeyboardGeometry.clamp(expansion(), 0f, 1f));
    }

    /** First candidate of the strip that is at least partly visible. */
    int firstVisible() {
        float offset = stripOffset();
        int index = 0;
        while (index < candidates.size() - 1 && edges[index + 1] <= offset) index++;
        return index;
    }

    /** Place of a candidate in the bar; may lie partly outside the strip. */
    void chipRect(int index, RectF out) {
        float start = stripLeft - stripOffset();
        out.set(start + edges[index], 0f, start + edges[index + 1], barHeight());
    }

    void addWordRect(RectF out) {
        float button = dp(KeyboardTheme.BAR_BUTTON_DP);
        out.set(stripRight, 0f, stripRight + button, barHeight());
    }

    void expandRect(RectF out) {
        out.set(right - dp(KeyboardTheme.BAR_BUTTON_DP), 0f, right, barHeight());
    }

    boolean canScrollLeft() { return stripOffset() > 0.5f; }

    boolean canScrollRight() { return !isExpanded() && stripOffset() < stripMaxScroll - 0.5f; }

    // ------------------------------------------------------------------- touch

    /** Whether a touch belongs to the bar or the open list instead of the keys. */
    public boolean owns(float x, float y) {
        if (x < left || x >= right) return false;
        return y < barHeight() || (isExpanded() && y < listBottom);
    }

    public Hit hit(float x, float y) {
        if (x < left || x >= right) return MISS;
        RectF rect = new RectF();
        if (y < barHeight()) {
            if (x < stripLeft) return new Hit(Target.PRIVACY, null, null);
            if (showsExpand()) {
                expandRect(rect);
                if (rect.contains(x, y)) return new Hit(Target.EXPAND, null, rect);
            }
            if (showsAddWord()) {
                addWordRect(rect);
                if (rect.contains(x, y)) return new Hit(Target.ADD_WORD, null, inset(rect));
            }
            if (x >= stripRight) return MISS;
            int end = isExpanded() ? inStrip : candidates.size();
            for (int i = 0; i < end; i++) {
                chipRect(i, rect);
                if (rect.contains(x, y)) {
                    return new Hit(Target.CANDIDATE, candidates.get(i), inset(rect));
                }
            }
            return MISS;
        }
        if (!isExpanded()) return MISS;
        int index = list.indexAt(x, y, rect);
        return index < 0 ? MISS : new Hit(Target.CANDIDATE, candidates.get(index), inset(rect));
    }

    /** The highlight inside a chip, cell or button. */
    private RectF inset(RectF rect) {
        rect.inset(dp(2), dp(PILL_INSET_DP));
        return rect;
    }

    public float pillRadius() { return dp(PILL_RADIUS_DP); }

    /** Moves the strip (touch started in the bar) or the open list with the finger. */
    public void drag(boolean inList, float dx, float dy) {
        if (inList) {
            listScroller.forceFinished(true);
            list.scrollTo(list.scroll() - dy);
        } else if (!isExpanded()) {
            stripScroller.forceFinished(true);
            stripScroll = KeyboardGeometry.clamp(stripScroll - dx, 0f, stripMaxScroll);
        }
    }

    /** Whether the open list has more than fits; a shorter one closes with a swipe up. */
    public boolean listScrolls() { return list.maxScroll > 0f; }

    /** The finger takes hold of the list to pull it out or push it back. */
    public void grabList() {
        prepareList();
        expansion.grab();
    }

    /** Moves the list with the finger; true when it now leans to the other end. */
    public boolean pullList(float dy) {
        return expansion.pull(dy / Math.max(1f, listBottom - barHeight()), showsExpand());
    }

    /** The finger left at this speed (px/s); true when that alone turned the list around. */
    public boolean releaseList(float velocityY) {
        boolean turned = expansion.release(
                velocityY / Math.max(1f, listBottom - barHeight()), showsExpand(), now());
        skipDisabledAnimation();
        return turned;
    }

    /** The touch was taken away: back to where the list was. */
    public void cancelPull() {
        if (expansion.isPulled()) moveTo(isExpanded());
    }

    /** Lets the strip or list run on after the finger left at this speed (px/s). */
    public void fling(boolean inList, float velocityX, float velocityY) {
        // At its end already: nothing to run, so the next touch is a tap.
        float listScroll = list.scroll();
        if (inList ? velocityY < 0 && listScroll >= list.maxScroll || velocityY > 0 && listScroll <= 0
                : velocityX < 0 && !canScrollRight() || velocityX > 0 && !canScrollLeft()) {
            return;
        }
        if (inList) {
            listScroller.fling(0, Math.round(listScroll), 0, Math.round(-velocityY),
                    0, 0, 0, (int) list.maxScroll);
        } else if (!isExpanded()) {
            stripScroller.fling(Math.round(stripScroll), 0, Math.round(-velocityX), 0,
                    0, (int) stripMaxScroll, 0, 0);
        }
    }

    /** Stops a running fling; true when there was one, so the touch must not also tap. */
    public boolean stopFling() {
        boolean running = !stripScroller.isFinished() || !listScroller.isFinished();
        stripScroller.forceFinished(true);
        listScroller.forceFinished(true);
        return running;
    }

    /** Advances every movement to this frame; true while another frame is needed. */
    public boolean animate() {
        boolean running = expansion.animate(now());
        if (!isExpanded() && expansion.fraction() <= 0f) leaving = null;
        if (stripScroller.computeScrollOffset()) {
            stripScroll = KeyboardGeometry.clamp(stripScroller.getCurrX(), 0f, stripMaxScroll);
            running = true;
        }
        if (listScroller.computeScrollOffset()) {
            list.scrollTo(listScroller.getCurrY());
            running = true;
        }
        return running;
    }

    float dp(float value) { return KeyboardGeometry.dpToPx(value, density); }
}
