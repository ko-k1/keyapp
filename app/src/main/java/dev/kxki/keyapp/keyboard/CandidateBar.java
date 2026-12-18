package dev.kxki.keyapp.keyboard;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The bar above the keys plus the expanded candidate list.
 *
 * <p>The bar is always present: the privacy badge on the left works on every
 * panel (so password fields visibly show private mode), the middle shows the
 * candidate strip or the kana-only notice, and the right holds add-word and
 * expand. The expanded list overlays the key area instead of growing the IME
 * window, so the app below never re-lays out and nothing is clipped in
 * landscape.
 */
public final class CandidateBar {
    public enum Target { NONE, PRIVACY, ADD_WORD, EXPAND, CHIP, ROW }

    /** Result of a hit test; {@code candidate} is set for CHIP and ROW. */
    public static final class Hit {
        public final Target target;
        public final ImeCandidate candidate;
        public final RectF rect;
        public final float radiusPx;

        Hit(Target target, ImeCandidate candidate, RectF rect, float radiusPx) {
            this.target = target;
            this.candidate = candidate;
            this.rect = rect;
            this.radiusPx = radiusPx;
        }
    }

    private static final Hit MISS = new Hit(Target.NONE, null, null, 0f);
    private static final float CHIP_MIN_DP = 58f;
    private static final float CHIP_PADDING_DP = 24f;
    private static final float CHIP_GAP_DP = 4f;
    private static final float CHIP_INSET_DP = 4f;
    private static final float CHIP_RADIUS_DP = 8f;
    private static final float ROW_RADIUS_DP = 7f;
    private static final float ROW_SIDE_DP = 8f;
    private static final float ADD_WORD_WIDTH_DP = 28f;
    private static final float CHIP_TEXT_DP = 14f;

    private final float density;
    private List<ImeCandidate> candidates = Collections.emptyList();
    private boolean available = true;
    private boolean privateMode;
    private boolean japanese;
    private boolean expanded;
    private boolean revealFocused;
    private float stripScroll;
    private int listScroll;

    // Geometry from the last layout() call.
    private float left;
    private float right;
    private float listBottom;
    private float stripLeft;
    private float stripRight;
    private float stripMaxScroll;
    private float[] chipWidths = new float[0];
    private final List<Hit> chipHits = new ArrayList<>();
    private final List<Hit> rowHits = new ArrayList<>();
    private final RectF addWordRect = new RectF();

    public CandidateBar(float density) {
        this.density = density;
    }

    /** Height of the bar in px. */
    public float barHeight() {
        return dp(KeyboardTheme.CANDIDATE_BAR_DP);
    }

    /**
     * Replaces the candidate list. Returns true when the expanded list closed
     * (the caller must redraw the keys it was covering).
     */
    public boolean setState(List<ImeCandidate> next, boolean engineAvailable, boolean isPrivate) {
        List<ImeCandidate> copy = next == null
                ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(next));
        boolean contentChanged = !CandidateStrip.sameContent(candidates, copy);
        boolean focusChanged =
                CandidateStrip.focusedId(candidates) != CandidateStrip.focusedId(copy);
        candidates = copy;
        available = engineAvailable;
        privateMode = isPrivate;
        if (contentChanged) {
            stripScroll = 0f;
            listScroll = 0;
        }
        revealFocused = revealFocused || contentChanged || focusChanged;
        // A new list (or none) means the user picked something or kept typing:
        // the overlay must not keep hiding the keys.
        if (expanded && (contentChanged || candidates.isEmpty())) {
            expanded = false;
            return true;
        }
        return false;
    }

    public void setJapanese(boolean enabled) {
        japanese = enabled;
        if (!enabled) expanded = false;
    }

    public void reset() {
        candidates = Collections.emptyList();
        expanded = false;
        stripScroll = 0f;
        listScroll = 0;
        revealFocused = false;
        available = true;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public boolean isPrivate() {
        return privateMode;
    }

    public List<ImeCandidate> candidates() {
        return candidates;
    }

    public void collapse() {
        expanded = false;
    }

    public boolean showsStrip() {
        return japanese && !candidates.isEmpty();
    }

    /** Kana-only notice: Japanese entry without Mozc and nothing to choose. */
    public boolean showsUnavailableNotice() {
        return japanese && !available && candidates.isEmpty();
    }

    /** "+" register affordance; user words work even without Mozc. */
    public boolean showsAddWord() {
        return showsStrip() && !privateMode;
    }

    /**
     * Computes chip and row geometry for the frame [left, right] with the list
     * area ending at {@code listBottom}. Cheap; call before drawing and before
     * hit-testing so touches never use stale rects.
     */
    public void layout(float frameLeft, float frameRight, float frameListBottom, Paint paint) {
        left = frameLeft;
        right = frameRight;
        listBottom = frameListBottom;
        chipHits.clear();
        rowHits.clear();
        float bar = barHeight();
        stripLeft = left + dp(KeyboardTheme.PRIVACY_BADGE_DP);
        stripRight = right - dp(showsAddWord() ? 74 : 36);
        addWordRect.set(right - dp(70), dp(CHIP_INSET_DP),
                right - dp(70) + dp(ADD_WORD_WIDTH_DP), bar - dp(CHIP_INSET_DP));
        if (!showsStrip()) {
            stripMaxScroll = 0f;
            stripScroll = 0f;
            expanded = false;
            return;
        }

        float textSize = paint.getTextSize();
        paint.setTextSize(dp(CHIP_TEXT_DP));
        if (chipWidths.length < candidates.size()) chipWidths = new float[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            chipWidths[i] = Math.max(dp(CHIP_MIN_DP),
                    paint.measureText(candidates.get(i).value) + dp(CHIP_PADDING_DP)) - dp(CHIP_GAP_DP);
        }
        paint.setTextSize(textSize);
        float available = Math.max(0f, stripRight - stripLeft);
        stripMaxScroll = CandidateStrip.maxScroll(
                chipWidths, candidates.size(), dp(CHIP_GAP_DP), available);
        stripScroll = CandidateStrip.settleScroll(candidates, chipWidths, dp(CHIP_GAP_DP),
                available, stripScroll, revealFocused);

        float x = stripLeft - stripScroll;
        for (int i = 0; i < candidates.size(); i++) {
            RectF rect = new RectF(x, dp(CHIP_INSET_DP), x + chipWidths[i], bar - dp(CHIP_INSET_DP));
            if (rect.right > stripLeft && rect.left < stripRight) {
                chipHits.add(new Hit(Target.CHIP, candidates.get(i), rect, dp(CHIP_RADIUS_DP)));
            }
            x += chipWidths[i] + dp(CHIP_GAP_DP);
        }

        if (!expanded) {
            revealFocused = false;
            return;
        }
        int rows = visibleRows();
        int focused = CandidateStrip.focusedIndex(candidates);
        if (revealFocused && focused >= 0) {
            if (focused < listScroll) listScroll = focused;
            else if (focused >= listScroll + rows) listScroll = focused - rows + 1;
        }
        listScroll = KeyboardGeometry.clamp(listScroll, 0, maxListScroll());
        revealFocused = false;
        float rowHeight = dp(KeyboardTheme.CANDIDATE_ROW_DP);
        for (int row = 0; row < rows; row++) {
            int index = listScroll + row;
            if (index >= candidates.size()) break;
            RectF rect = new RectF(left + dp(ROW_SIDE_DP), bar + row * rowHeight + dp(2),
                    right - dp(ROW_SIDE_DP), bar + (row + 1) * rowHeight - dp(2));
            rowHits.add(new Hit(Target.ROW, candidates.get(index), rect, dp(ROW_RADIUS_DP)));
        }
    }

    private int visibleRows() {
        float rowHeight = dp(KeyboardTheme.CANDIDATE_ROW_DP);
        return Math.max(1, (int) ((listBottom - barHeight()) / rowHeight));
    }

    private int maxListScroll() {
        return Math.max(0, candidates.size() - visibleRows());
    }

    public Hit hit(float x, float y) {
        if (x < left || x >= right) return MISS;
        float bar = barHeight();
        if (y < bar) {
            if (x < stripLeft) {
                return new Hit(Target.PRIVACY, null, null, 0f);
            }
            if (showsAddWord() && addWordRect.contains(x, y)) {
                return new Hit(Target.ADD_WORD, null, new RectF(addWordRect), dp(CHIP_RADIUS_DP));
            }
            if (showsStrip() && x > right - dp(KeyboardTheme.EXPAND_BUTTON_DP)) {
                return new Hit(Target.EXPAND, null, null, 0f);
            }
            for (Hit hit : chipHits) if (hit.rect.contains(x, y)) return hit;
            return MISS;
        }
        if (expanded) {
            for (Hit hit : rowHits) if (hit.rect.contains(x, y)) return hit;
        }
        return MISS;
    }

    /** Whether a touch at y belongs to the bar/list instead of the keys. */
    public boolean owns(float x, float y) {
        if (x < left || x >= right) return false;
        return y < barHeight() || (expanded && y < listBottom);
    }

    public boolean isInStrip(float x, float y) {
        return showsStrip() && y < barHeight() && x >= stripLeft && x < stripRight;
    }

    public void toggleExpanded() {
        if (!showsStrip()) return;
        expanded = !expanded;
        if (expanded) {
            listScroll = 0;
            revealFocused = true;
        }
    }

    public void scrollStrip(float deltaPx) {
        stripScroll = KeyboardGeometry.clamp(stripScroll - deltaPx, 0f, stripMaxScroll);
    }

    public void scrollList(int rows) {
        listScroll = KeyboardGeometry.clamp(listScroll + rows, 0, maxListScroll());
    }

    public void drawBackgrounds(Canvas canvas, Paint paint) {
        if (!showsStrip()) return;
        float bar = barHeight();
        canvas.save();
        canvas.clipRect(stripLeft, 0, stripRight, bar);
        float x = stripLeft - stripScroll;
        for (int i = 0; i < candidates.size(); i++) {
            ImeCandidate candidate = candidates.get(i);
            if (x + chipWidths[i] > stripLeft && x < stripRight) {
                paint.setColor(candidate.focused
                        ? KeyboardTheme.HIGHLIGHT : KeyboardTheme.CANDIDATE_CHIP);
                canvas.drawRoundRect(x, dp(CHIP_INSET_DP), x + chipWidths[i],
                        bar - dp(CHIP_INSET_DP), dp(CHIP_RADIUS_DP), dp(CHIP_RADIUS_DP), paint);
            }
            x += chipWidths[i] + dp(CHIP_GAP_DP);
        }
        canvas.restore();
        if (showsAddWord()) {
            paint.setColor(KeyboardTheme.CANDIDATE_CHIP);
            canvas.drawRoundRect(addWordRect, dp(CHIP_RADIUS_DP), dp(CHIP_RADIUS_DP), paint);
        }
        if (!expanded) return;
        for (Hit hit : rowHits) {
            paint.setColor(hit.candidate.focused
                    ? KeyboardTheme.HIGHLIGHT : KeyboardTheme.CANDIDATE_ROW);
            canvas.drawRoundRect(hit.rect, dp(ROW_RADIUS_DP), dp(ROW_RADIUS_DP), paint);
        }
    }

    public void drawLabels(Canvas canvas, Paint paint, String unavailableNotice) {
        float bar = barHeight();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(12));
        paint.setColor(privateMode ? KeyboardTheme.PRIVATE_BADGE : KeyboardTheme.NORMAL_BADGE);
        canvas.drawText(privateMode ? "P" : "p", left + dp(KeyboardTheme.PRIVACY_BADGE_DP / 2f),
                centeredY(paint, bar / 2f), paint);

        if (showsUnavailableNotice()) {
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setColor(KeyboardTheme.WARNING_TEXT);
            paint.setTextSize(dp(13));
            canvas.drawText(unavailableNotice, stripLeft + dp(2), centeredY(paint, bar / 2f), paint);
            return;
        }
        if (!showsStrip()) return;

        canvas.save();
        canvas.clipRect(stripLeft, 0, stripRight, bar);
        paint.setTextSize(dp(CHIP_TEXT_DP));
        paint.setColor(KeyboardTheme.CANDIDATE_LABEL);
        float x = stripLeft - stripScroll;
        for (int i = 0; i < candidates.size(); i++) {
            if (x + chipWidths[i] > stripLeft && x < stripRight) {
                canvas.drawText(candidates.get(i).value, x + chipWidths[i] / 2f,
                        centeredY(paint, bar / 2f), paint);
            }
            x += chipWidths[i] + dp(CHIP_GAP_DP);
        }
        canvas.restore();

        if (showsAddWord()) {
            paint.setColor(KeyboardTheme.CANDIDATE_LABEL);
            paint.setTextSize(dp(18));
            canvas.drawText("+", addWordRect.centerX(), centeredY(paint, addWordRect.centerY()), paint);
        }
        paint.setColor(KeyboardTheme.BAR_ICON);
        paint.setTextSize(dp(18));
        canvas.drawText(expanded ? "⌃" : "⌄", right - dp(18), centeredY(paint, bar / 2f), paint);

        if (!expanded) return;
        for (Hit hit : rowHits) {
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(dp(16));
            paint.setColor(KeyboardTheme.CANDIDATE_ROW_LABEL);
            canvas.drawText(hit.candidate.value, hit.rect.left + dp(12),
                    centeredY(paint, hit.rect.centerY()), paint);
            if (!hit.candidate.label.isEmpty()) {
                paint.setTextAlign(Paint.Align.RIGHT);
                paint.setTextSize(dp(11));
                paint.setColor(KeyboardTheme.CANDIDATE_ANNOTATION);
                canvas.drawText(hit.candidate.label, hit.rect.right - dp(12),
                        centeredY(paint, hit.rect.centerY()), paint);
            }
        }
    }

    static float centeredY(Paint paint, float center) {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        return center - (metrics.ascent + metrics.descent) / 2f;
    }

    private float dp(float value) {
        return KeyboardGeometry.dpToPx(value, density);
    }
}
