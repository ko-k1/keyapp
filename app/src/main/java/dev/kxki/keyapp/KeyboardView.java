package dev.kxki.keyapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import dev.kxki.keyapp.english.EnglishTextRules;
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.kana.FlickMap;
import dev.kxki.keyapp.keyboard.CandidateBar;
import dev.kxki.keyapp.keyboard.CursorPhysics;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.keyboard.FlickSlide;
import dev.kxki.keyapp.keyboard.Haptics;
import dev.kxki.keyapp.keyboard.KeyFadeTracker;
import dev.kxki.keyapp.keyboard.KeyLayout;
import dev.kxki.keyapp.keyboard.KeyboardGeometry;
import dev.kxki.keyapp.keyboard.KeyboardMode;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.KeyboardTheme;
import dev.kxki.keyapp.keyboard.ResizeGeometry;
import dev.kxki.keyapp.keyboard.SplitMode;
import dev.kxki.keyapp.layout.ClipboardLayout;

/**
 * Draws the keyboard and turns touches into {@link OnKeyboardAction} calls.
 * The service owns every composition decision; this view owns only panel
 * state ({@link KeyboardMode}), gestures and rendering.
 */
public final class KeyboardView extends View {
    public interface OnKeyboardAction {
        void onKana(String kana);
        void onKanaModifier();
        void onBackspace(boolean japanese);
        void onDeleteRange(DeleteRange range);
        void onSpace(boolean japanese);
        void onCursorMove(int horizontal, int vertical);
        void onEnter();
        void onRawText(String text);
        /** Panel changed by a key (language, symbols, numbers, clipboard). */
        void onModeChanged(KeyboardMode mode);
        void onCandidate(int candidateId);
        void onPrivateModeToggle();
        void onClipboardClear();
        void onAddWordRequested();
    }

    private static final int NORMAL_HEIGHT_DP = 300;
    private static final float FLICK_THRESHOLD_DP = FlickMap.FLICK_THRESHOLD_DP;
    /**
     * Backspace flicks delete whole ranges (even the entire field), so they
     * need a deliberate swipe: a small drift while tapping must stay a single
     * backspace.
     */
    static final float DELETE_FLICK_THRESHOLD_DP = 32f;
    private static final float CLIPBOARD_SCROLL_STEP_DP = 32f;
    private static final float LIST_SCROLL_STEP_DP = 28f;
    private static final long KEY_FADE_DURATION_MS = 160;
    private static final long DELETE_REPEAT_START_MS = 400;
    private static final long DELETE_REPEAT_INTERVAL_MS = 50;
    private static final float RESIZE_SLOP_DP = 28f;

    private static final int KIND_KEY = 0;
    private static final int KIND_BAR = 1;

    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SparseArray<PointerState> pointers = new SparseArray<>();
    private final CandidateBar bar;
    private final Haptics haptics;
    private final String unavailableNotice;
    private KeyFadeTracker fades = new KeyFadeTracker(KEY_FADE_DURATION_MS);
    private boolean keyFadeEnabled = true;
    private boolean flickPreviewEnabled = true;

    private OnKeyboardAction action;
    private KeyboardMode mode = KeyboardMode.initial();
    private String enterLabel = "";
    private List<String> clipboardHistory = Collections.emptyList();
    private int clipboardScroll;
    private long lastShiftTapMs = Long.MIN_VALUE / 2;

    private List<KeyLayout.Key> keys = Collections.emptyList();
    private boolean keysDirty = true;
    private int cursorPointerId = MotionEvent.INVALID_POINTER_ID;
    private int barPointerId = MotionEvent.INVALID_POINTER_ID;

    private int keyboardHeightDp = NORMAL_HEIGHT_DP;
    private int keyboardWidthDp = Integer.MAX_VALUE;
    private int keyboardLeftDp;
    private int bottomGapDp;
    private int availableHeightDp = Integer.MAX_VALUE;
    private int availableWidthDp = Integer.MAX_VALUE;
    private int keyGapDp = KeyboardSettings.DEFAULT_KEY_GAP_DP;
    private int keyRadiusDp = KeyboardSettings.DEFAULT_KEY_RADIUS_DP;
    private SplitMode splitMode = SplitMode.OFF;
    private int splitGapPercent = SplitMode.DEFAULT_GAP_PERCENT;

    private boolean resizeMode;
    private int resizePointerId = MotionEvent.INVALID_POINTER_ID;
    private int resizeEdges;
    private float resizeDownRawX;
    private float resizeDownRawY;
    private ResizeGeometry.Frame resizeStart;

    private final Runnable fadeTick = this::postInvalidateOnAnimation;

    private static final class PointerState {
        final int id;
        final int kind;
        final KeyLayout.Key key;
        final float downX;
        final float downY;
        float x;
        float y;
        float lastX;
        float lastY;
        boolean dragging;
        /** A long-press action already fired; release must not also tap. */
        boolean consumed;
        boolean cursorMode;
        float cursorX;
        float cursorY;
        float cursorEventX;
        long cursorEventTime;
        float clipboardY;
        String clipboardText;
        Runnable pending;
        String[] flicks;
        boolean flickPreview;
        boolean flickGuide;
        /** Flick index currently shown in the key, and the one sliding out. */
        int flickShown;
        int flickFrom;
        long flickChangeMs = Long.MIN_VALUE / 2;

        PointerState(int id, int kind, KeyLayout.Key key, float x, float y, long eventTime) {
            this.id = id;
            this.kind = kind;
            this.key = key;
            this.downX = x;
            this.downY = y;
            this.x = x;
            this.y = y;
            this.lastX = x;
            this.lastY = y;
            this.cursorX = x;
            this.cursorY = y;
            this.cursorEventX = x;
            this.cursorEventTime = eventTime;
            this.clipboardY = y;
        }
    }

    public KeyboardView(Context context) {
        super(context);
        setBackgroundColor(Color.TRANSPARENT);
        setMinimumHeight(dp(NORMAL_HEIGHT_DP));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(string(context, R.string.keyboard_content_description,
                "KeyApp keyboard"));
        unavailableNotice = string(context, R.string.kana_only_notice,
                "Kana only · Mozc unavailable");
        bar = new CandidateBar(context.getResources().getDisplayMetrics().density);
        haptics = new Haptics(this);
    }

    private static String string(Context context, int id, String fallback) {
        try {
            return context.getString(id);
        } catch (android.content.res.Resources.NotFoundException ignored) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- state API

    public void setAction(OnKeyboardAction action) {
        this.action = action;
    }

    public KeyboardMode mode() {
        return mode;
    }

    /** Raw English panel: auto-caps and letter long-press apply here only. */
    public boolean isEnglishPanel() {
        return mode.isEnglishPanel();
    }

    /** New editor: show {@code initial} and drop every transient state. */
    public void resetForInput(KeyboardMode initial) {
        cancelPointers();
        clearFades();
        mode = initial == null ? KeyboardMode.initial() : initial;
        clipboardScroll = 0;
        lastShiftTapMs = Long.MIN_VALUE / 2;
        bar.reset();
        bar.setJapanese(mode.japanese);
        invalidateKeys();
    }

    public void resetForInput() {
        resetForInput(KeyboardMode.initial());
    }

    /**
     * Applies service-computed auto-caps. Never fights an explicit caps lock
     * and never touches Japanese/symbol panels.
     */
    public void setShiftForAutoCaps(boolean caps) {
        if (mode.shiftLocked || !mode.isEnglishPanel() || mode.shifted == caps) return;
        mode = mode.withShift(caps, false);
        invalidateKeys();
    }

    /** Enter key label for the current editor action; empty = default glyph. */
    public void setEnterLabel(String label) {
        String next = label == null ? "" : label;
        if (next.equals(enterLabel)) return;
        enterLabel = next;
        invalidateKeys();
    }

    public void setSettings(KeyboardSettings settings) {
        KeyboardSettings value = settings == null ? KeyboardSettings.defaults() : settings;
        setKeyStyle(value.keyGapDp, value.keyRadiusDp);
        setFlickPreviewEnabled(value.flickPreview);
        setKeyFadeEnabled(value.keyFade);
        setHapticEnabled(value.haptics);
        setSplit(value.splitMode, value.splitGapPercent);
    }

    public void setHapticEnabled(boolean enabled) {
        haptics.setEnabled(enabled);
    }

    public void setKeyStyle(int gapDp, int radiusDp) {
        keyGapDp = KeyboardGeometry.clamp(gapDp, 0, KeyboardSettings.MAX_KEY_GAP_DP);
        keyRadiusDp = KeyboardGeometry.clamp(radiusDp, 0, KeyboardSettings.MAX_KEY_RADIUS_DP);
        clearFades();
        invalidateKeys();
    }

    public void setSplit(SplitMode splitMode, int gapPercent) {
        this.splitMode = splitMode == null ? SplitMode.OFF : splitMode;
        this.splitGapPercent = SplitMode.clampGapPercent(gapPercent);
        clearFades();
        invalidateKeys();
    }

    /** Whether the current frame renders as two halves. */
    public boolean isSplitActive() {
        return splitMode.isActive(drawnWidthDp());
    }

    /** Width actually drawn: the configured frame clipped to the view. */
    private int drawnWidthDp() {
        float right = getWidth() > 0 ? Math.min(keyboardRight(), getWidth()) : keyboardRight();
        return Math.max(0, pxToDp(right - keyboardLeft()));
    }

    public void setFlickPreviewEnabled(boolean enabled) {
        flickPreviewEnabled = enabled;
        if (!enabled) {
            for (int i = 0; i < pointers.size(); i++) {
                PointerState state = pointers.valueAt(i);
                if (state.flicks != null) cancelPending(state);
                state.flickPreview = false;
                state.flickGuide = false;
            }
        }
        invalidate();
    }

    public void setKeyFadeEnabled(boolean enabled) {
        keyFadeEnabled = enabled;
        if (!enabled) clearFades();
    }

    public void setKeyFadeDurationMs(long durationMs) {
        fades = new KeyFadeTracker(Math.max(0, durationMs));
        invalidate();
    }

    void setKeyboardFrame(int widthDp, int heightDp, int leftDp, int gapDp) {
        keyboardWidthDp = Math.max(1, widthDp);
        keyboardHeightDp = KeyboardGeometry.constrainHeight(heightDp);
        keyboardLeftDp = Math.max(0, leftDp);
        bottomGapDp = Math.max(0, gapDp);
        constrainFrame();
        clearFades();
        invalidateKeys();
        requestLayout();
    }

    int getKeyboardWidthDp() { return keyboardWidthDp; }
    int getKeyboardHeightDp() { return keyboardHeightDp; }
    int getKeyboardLeftDp() { return keyboardLeftDp; }
    int getKeyboardBottomGapDp() { return bottomGapDp; }

    void setResizeMode(boolean enabled) {
        resizeMode = enabled;
        cancelPointers();
        clearFades();
        resizePointerId = MotionEvent.INVALID_POINTER_ID;
        invalidate();
    }

    public void setClipboardHistory(List<String> history) {
        List<String> next = history == null ? Collections.emptyList() : new ArrayList<>(history);
        List<String> previous = clipboardHistory;
        clipboardHistory = next;
        // A new head means a fresh clip arrived: jump to top so it is visible.
        // Otherwise preserve the user's scroll position instead of jumping.
        if (next.isEmpty() || ClipboardLogic.headChanged(previous, next)) {
            clipboardScroll = 0;
        } else {
            clipboardScroll = ClipboardLogic.clampScroll(clipboardScroll, next.size());
        }
        if (mode.clipboard) invalidateKeys();
    }

    /** Pushes the engine snapshot: candidates, Mozc availability and private mode. */
    public void setImeState(List<ImeCandidate> candidates, boolean available, boolean isPrivate) {
        bar.setState(candidates, available, isPrivate);
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelPointers();
        clearFades();
    }

    // ------------------------------------------------------------- measurement

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        availableWidthDp = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE
                : pxToDp(MeasureSpec.getSize(widthMeasureSpec));
        availableHeightDp = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE
                : pxToDp(MeasureSpec.getSize(heightMeasureSpec));
        constrainFrame();
        int measuredGapDp = bottomGapDp;
        if (availableHeightDp != Integer.MAX_VALUE) {
            measuredGapDp = Math.min(measuredGapDp,
                    Math.max(0, availableHeightDp - pxToDp(keyboardBoundary())));
        }
        int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Math.round(keyboardRight()) : MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, keyboardBoundary() + dp(measuredGapDp));
        invalidateKeys();
    }

    private void constrainFrame() {
        keyboardHeightDp = KeyboardGeometry.constrainHeight(keyboardHeightDp);
        if (availableWidthDp != Integer.MAX_VALUE) {
            keyboardWidthDp = KeyboardGeometry.constrainWidth(keyboardWidthDp, availableWidthDp);
            keyboardLeftDp = KeyboardGeometry.constrainLeft(
                    keyboardLeftDp, keyboardWidthDp, availableWidthDp);
        }
        if (availableHeightDp != Integer.MAX_VALUE) {
            keyboardHeightDp = Math.min(keyboardHeightDp, Math.max(1, availableHeightDp));
            bottomGapDp = KeyboardGeometry.constrainBottomGap(
                    bottomGapDp, keyboardHeightDp, availableHeightDp);
        }
    }

    private float keyboardLeft() { return dp(keyboardLeftDp); }

    private float keyboardRight() {
        return keyboardWidthDp == Integer.MAX_VALUE
                ? keyboardLeft() + getWidth() : keyboardLeft() + dp(keyboardWidthDp);
    }

    private int keyboardBoundary() { return dp(keyboardHeightDp); }

    private float keysTop() { return bar.barHeight() + dp(KeyboardTheme.KEYS_TOP_PADDING_DP); }

    private float keysBottom() {
        return keyboardBoundary() - dp(KeyboardTheme.KEYS_BOTTOM_PADDING_DP);
    }

    private float keyHeight() {
        return Math.max(dp(KeyboardTheme.MIN_KEY_HEIGHT_DP),
                (keysBottom() - keysTop() - dp(keyGapDp) * 3) / 4f);
    }

    // ------------------------------------------------------------------ layout

    private void invalidateKeys() {
        keysDirty = true;
        invalidate();
    }

    /** Rebuilds keys only when something they depend on changed. */
    private void ensureLayout() {
        if (keysDirty) {
            keysDirty = false;
            KeyLayout.Input input = new KeyLayout.Input();
            input.mode = mode;
            input.clipboardHistory = clipboardHistory;
            input.clipboardScroll = clipboardScroll;
            input.enterLabel = enterLabel;
            input.leftPx = keyboardLeft();
            input.topPx = keysTop();
            input.widthPx = keyboardRight() - keyboardLeft();
            input.keyHeightPx = keyHeight();
            input.pitchPx = keyHeight() + dp(keyGapDp);
            input.gapPx = dp(keyGapDp);
            input.marginPx = dp(KeyboardTheme.KEYS_SIDE_MARGIN_DP);
            input.split = isSplitActive();
            input.splitGapPx = dp(SplitMode.gapDp(drawnWidthDp(), splitGapPercent));
            keys = KeyLayout.build(input);
        }
        bar.setJapanese(mode.japanese);
        bar.layout(keyboardLeft(), keyboardRight(), keysBottom(), paint);
    }

    // ----------------------------------------------------------------- drawing

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        ensureLayout();
        long now = SystemClock.uptimeMillis();
        fades.prune(now);
        paint.setColor(KeyboardTheme.SCRIM);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        // Layer order: backgrounds, release fades, then labels on top, which
        // mirrors the pressed state (text over highlight).
        bar.drawBackgrounds(canvas, paint);
        boolean keysVisible = !bar.isExpanded();
        if (keysVisible) drawKeyBackgrounds(canvas);
        drawFades(canvas, now);
        bar.drawLabels(canvas, paint, unavailableNotice);
        boolean sliding = false;
        if (keysVisible) {
            drawKeyLabels(canvas, now);
            sliding = drawFlickSlides(canvas, now);
        }
        if (resizeMode) drawResizeHandles(canvas);
        if (!fades.isEmpty() || sliding) postOnAnimation(fadeTick);
    }

    private boolean isHighlighted(KeyLayout.Key key) {
        if (key.isInert()) return false;
        return isPressed(key) || ("#shift".equals(key.value) && mode.shiftLocked);
    }

    private void drawKeyBackgrounds(Canvas canvas) {
        float radius = dp(keyRadiusDp);
        for (int i = 0; i < keys.size(); i++) {
            KeyLayout.Key key = keys.get(i);
            paint.setColor(KeyboardTheme.keyBackground(isHighlighted(key)));
            canvas.drawRoundRect(key.rect(), radius, radius, paint);
        }
    }

    private void drawKeyLabels(Canvas canvas, long now) {
        if (cursorPointerId != MotionEvent.INVALID_POINTER_ID) return; // trackpad mode
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < keys.size(); i++) {
            KeyLayout.Key key = keys.get(i);
            if (key.label.isEmpty()) continue;
            if (flickStateFor(key) != null) continue; // drawn by drawFlickSlides
            if (isHighlighted(key)) {
                paint.setColor(KeyboardTheme.PRESSED_LABEL);
            } else {
                // While the release fade animates the background still looks
                // highlighted, so ease the label with the same progress.
                paint.setColor(KeyboardTheme.fadingLabel(
                        fades.progressFor(key.left, key.top, key.right, key.bottom, now)));
            }
            String label = fitLabel(key);
            canvas.drawText(label, key.centerX(), centeredY(key.centerY()), paint);
        }
    }

    /** Sizes the label to its key; shrinks, then ellipsizes, instead of overflowing. */
    private String fitLabel(KeyLayout.Key key) {
        String label = key.label;
        float preferred = dp(label.codePointCount(0, label.length()) > 2
                ? KeyboardTheme.KEY_LABEL_SMALL_DP : KeyboardTheme.KEY_LABEL_DP);
        paint.setTextSize(preferred);
        float available = key.width() - dp(8);
        if (available <= 0) return "";
        float width = paint.measureText(label);
        if (width <= available) return label;
        paint.setTextSize(Math.max(dp(KeyboardTheme.KEY_LABEL_MIN_DP),
                preferred * available / width));
        if (paint.measureText(label) <= available) return label;
        return TextUtils.ellipsize(label, paint, available, TextUtils.TruncateAt.END).toString();
    }

    private void drawFades(Canvas canvas, long now) {
        for (KeyFadeTracker.FadeFrame frame : fades.frames(now)) {
            paint.setColor(KeyboardTheme.fadeColor(frame.progress));
            canvas.drawRoundRect(frame.left, frame.top, frame.right, frame.bottom,
                    frame.radiusPx, frame.radiusPx, paint);
        }
    }

    /** The pointer showing in-key flick feedback for {@code key}, if any. */
    private PointerState flickStateFor(KeyLayout.Key key) {
        for (int i = 0; i < pointers.size(); i++) {
            PointerState state = pointers.valueAt(i);
            if (state.key == key && state.flickPreview && state.flicks != null) return state;
        }
        return null;
    }

    /**
     * Flick feedback inside the pressed key: the character slides in the flick
     * direction as the selection changes. Returns whether a slide is running.
     */
    private boolean drawFlickSlides(Canvas canvas, long now) {
        if (cursorPointerId != MotionEvent.INVALID_POINTER_ID) return false;
        boolean running = false;
        paint.setTextAlign(Paint.Align.CENTER);
        for (int pointer = 0; pointer < pointers.size(); pointer++) {
            PointerState state = pointers.valueAt(pointer);
            if (!state.flickPreview || state.flicks == null || state.key == null) continue;
            KeyLayout.Key key = state.key;
            float progress = FlickSlide.progress(now - state.flickChangeMs);
            if (progress < 1f) running = true;
            canvas.save();
            canvas.clipRect(key.left, key.top, key.right, key.bottom);
            if (state.flickGuide && state.flickShown == 0) drawFlickHints(canvas, state);
            int[] motion = FlickSlide.motion(state.flickFrom, state.flickShown);
            float travelX = key.width() * 0.6f;
            float travelY = key.height() * 0.6f;
            int labelSize = Math.round(dp(KeyboardTheme.KEY_LABEL_DP + 4));
            if (progress < 1f && state.flickFrom != state.flickShown) {
                paint.setColor(KeyboardTheme.withAlpha(KeyboardTheme.PRESSED_LABEL,
                        Math.round(255 * (1f - progress))));
                paint.setTextSize(labelSize);
                canvas.drawText(flickLabel(state, state.flickFrom),
                        key.centerX() + motion[0] * travelX * progress,
                        centeredY(key.centerY() + motion[1] * travelY * progress), paint);
            }
            float rest = 1f - progress;
            paint.setColor(KeyboardTheme.withAlpha(KeyboardTheme.PRESSED_LABEL,
                    Math.round(255 * progress)));
            paint.setTextSize(labelSize);
            canvas.drawText(flickLabel(state, state.flickShown),
                    key.centerX() - motion[0] * travelX * rest,
                    centeredY(key.centerY() - motion[1] * travelY * rest), paint);
            canvas.restore();
        }
        return running;
    }

    /** Hold hint: the four flick characters, faint, at the key's edges. */
    private void drawFlickHints(Canvas canvas, PointerState state) {
        KeyLayout.Key key = state.key;
        float inset = dp(9);
        paint.setColor(KeyboardTheme.FLICK_HINT);
        paint.setTextSize(dp(KeyboardTheme.KEY_LABEL_MIN_DP + 2));
        for (int i = 1; i < state.flicks.length && i < 5; i++) {
            float x = key.centerX() + FlickSlide.dirX(i) * (key.width() / 2f - inset);
            float y = key.centerY() + FlickSlide.dirY(i) * (key.height() / 2f - inset);
            canvas.drawText(state.flicks[i], x, centeredY(y), paint);
        }
    }

    private String flickLabel(PointerState state, int index) {
        if (index > 0 && index < state.flicks.length) return state.flicks[index];
        return state.key.label.isEmpty() ? state.flicks[0] : state.key.label;
    }

    /** Starts a slide when the pointer's flick selection changes. */
    private void updateFlickSelection(PointerState state) {
        int selected = FlickMap.flickIndex(
                state.x - state.downX, state.y - state.downY, dp(FLICK_THRESHOLD_DP));
        if (selected >= state.flicks.length) selected = 0;
        if (selected == state.flickShown) return;
        long now = SystemClock.uptimeMillis();
        // Mid-slide re-change: the outgoing glyph is whatever is mostly visible.
        if (FlickSlide.progress(now - state.flickChangeMs) >= 0.5f) {
            state.flickFrom = state.flickShown;
        }
        state.flickShown = selected;
        state.flickChangeMs = now;
        if (state.flickFrom == state.flickShown) state.flickChangeMs = Long.MIN_VALUE / 2;
        haptics.cursorTick();
    }

    private void drawResizeHandles(Canvas canvas) {
        float left = keyboardLeft();
        float right = keyboardRight();
        float bottom = keyboardBoundary();
        float inset = dp(3);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(KeyboardTheme.RESIZE_FRAME);
        canvas.drawRect(left + inset, inset, right - inset, bottom - inset, paint);
        paint.setStyle(Paint.Style.FILL);
        float radius = dp(6);
        float[] xs = {left + radius, (left + right) / 2f, right - radius};
        float[] ys = {radius, bottom / 2f, bottom - radius};
        for (float x : xs) {
            canvas.drawCircle(x, ys[0], radius, paint);
            canvas.drawCircle(x, ys[2], radius, paint);
        }
        canvas.drawCircle(xs[0], ys[1], radius, paint);
        canvas.drawCircle(xs[2], ys[1], radius, paint);
    }

    // ------------------------------------------------------------------- fades

    private void startFade(RectF rect, float radiusPx) {
        if (!keyFadeEnabled || rect == null) return;
        fades.add(rect.left, rect.top, rect.right, rect.bottom, radiusPx,
                SystemClock.uptimeMillis());
        postInvalidateOnAnimation();
    }

    private void clearFades() {
        if (fades.isEmpty()) return;
        fades.clear();
        removeCallbacks(fadeTick);
        invalidate();
    }

    // ------------------------------------------------------------------- touch

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (resizeMode) return handleResizeTouch(event);
        ensureLayout();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelPointers();
                startPointer(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                startPointer(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_MOVE:
                movePointers(event);
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                finishPointer(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_CANCEL:
                // Abort in-flight presses only; completed-release fades animate out.
                cancelPointers();
                break;
            default:
                break;
        }
        return true;
    }

    private void startPointer(MotionEvent event, int index) {
        if (cursorPointerId != MotionEvent.INVALID_POINTER_ID) return;
        int id = event.getPointerId(index);
        float x = event.getX(index);
        float y = event.getY(index);
        if (bar.owns(x, y)) {
            if (barPointerId != MotionEvent.INVALID_POINTER_ID) return;
            barPointerId = id;
            pointers.put(id, new PointerState(id, KIND_BAR, null, x, y, event.getEventTime()));
            return;
        }
        if (bar.isExpanded()) return; // keys are covered by the candidate list

        int keyIndex = KeyLayout.hitTest(keys, x, y, dp(3), dp(4));
        KeyLayout.Key key = keyIndex < 0 ? null : keys.get(keyIndex);
        if (key != null && key.isInert()) key = null;
        PointerState state = new PointerState(id, KIND_KEY, key, x, y, event.getEventTime());
        if (mode.clipboard && key != null && key.value.startsWith(ClipboardLayout.PASTE_PREFIX)) {
            // Snapshot what the user pressed so a history update between
            // DOWN/UP cannot redirect the paste to a different entry.
            state.clipboardText = ClipboardLogic.resolvePaste(key.value, clipboardHistory, null);
        }
        pointers.put(id, state);
        if (key != null) scheduleLongPress(state);
        invalidate();
    }

    /** Each key has at most one hold behavior, so one pending runnable suffices. */
    private void scheduleLongPress(PointerState state) {
        String value = state.key.value;
        long longPress = ViewConfiguration.getLongPressTimeout();
        if ("#del".equals(value)) {
            state.pending = new Runnable() {
                @Override public void run() {
                    if (pointers.get(state.id) != state) return;
                    state.consumed = true; // release must not add another delete
                    dispatchBackspace(0, 0);
                    handler.postDelayed(this, DELETE_REPEAT_INTERVAL_MS);
                }
            };
            handler.postDelayed(state.pending, DELETE_REPEAT_START_MS);
        } else if ("#shift".equals(value)) {
            state.pending = () -> {
                if (pointers.get(state.id) != state) return;
                state.consumed = true;
                boolean lock = !mode.shiftLocked;
                setMode(mode.withShift(lock, lock));
                haptics.longPress();
            };
            handler.postDelayed(state.pending, longPress);
        } else if (mode.isEnglishPanel() && EnglishTextRules.longPressAlt(value) != null) {
            String alt = EnglishTextRules.longPressAlt(value);
            state.pending = () -> {
                if (pointers.get(state.id) != state) return;
                state.consumed = true;
                if (action != null) action.onRawText(alt);
                startFade(state.key.rect(), dp(keyRadiusDp));
                haptics.longPress();
                invalidate();
            };
            handler.postDelayed(state.pending, longPress);
        } else if (" ".equals(value)) {
            state.pending = () -> {
                if (pointers.get(state.id) != state) return;
                enterCursorMode(state);
            };
            handler.postDelayed(state.pending, longPress);
        } else if (mode.isFlickEntry() && FlickMap.flickRow(value) != null) {
            state.flicks = FlickMap.flickRow(value);
            if (flickPreviewEnabled) {
                state.pending = () -> {
                    if (pointers.get(state.id) != state || !flickPreviewEnabled) return;
                    state.flickPreview = true;
                    state.flickGuide = true;
                    invalidate();
                };
                handler.postDelayed(state.pending, longPress);
            }
        }
    }

    /** Space long-press: the keyboard becomes a trackpad for this pointer. */
    private void enterCursorMode(PointerState state) {
        for (int i = pointers.size() - 1; i >= 0; i--) {
            PointerState other = pointers.valueAt(i);
            if (other == state) continue;
            cancelPending(other);
            pointers.removeAt(i);
        }
        barPointerId = MotionEvent.INVALID_POINTER_ID;
        cursorPointerId = state.id;
        state.cursorMode = true;
        state.cursorEventX = state.cursorX;
        state.cursorEventTime = SystemClock.uptimeMillis();
        haptics.longPress();
        invalidate();
    }

    private void movePointers(MotionEvent event) {
        for (int i = 0; i < event.getPointerCount(); i++) {
            PointerState state = pointers.get(event.getPointerId(i));
            if (state == null) continue;
            float x = event.getX(i);
            float y = event.getY(i);
            if (state.cursorMode) {
                moveCursor(state, x, y, event.getEventTime());
            } else if (state.kind == KIND_BAR) {
                moveBarPointer(state, x, y);
            } else if (mode.clipboard) {
                moveClipboardPointer(state, y);
            } else {
                if (Math.abs(x - state.downX) + Math.abs(y - state.downY)
                        > dp(FLICK_THRESHOLD_DP)) {
                    cancelPending(state);
                    if (state.flicks != null && flickPreviewEnabled) state.flickPreview = true;
                }
                state.x = x;
                state.y = y;
                if (state.flickPreview) {
                    updateFlickSelection(state);
                    invalidate();
                }
                continue;
            }
            state.x = x;
            state.y = y;
        }
    }

    private void moveBarPointer(PointerState state, float x, float y) {
        if (state.downY < bar.barHeight()) {
            if (!bar.isInStrip(state.downX, state.downY)) return;
            if (Math.abs(x - state.downX) > dp(8)) state.dragging = true;
            if (state.dragging) {
                bar.scrollStrip(x - state.lastX);
                state.lastX = x;
                invalidate();
            }
            return;
        }
        float delta = y - state.lastY;
        if (Math.abs(y - state.downY) > dp(10)) state.dragging = true;
        int steps = (int) (-delta / dp(LIST_SCROLL_STEP_DP));
        if (state.dragging && steps != 0) {
            bar.scrollList(steps);
            state.lastY -= steps * dp(LIST_SCROLL_STEP_DP);
            invalidate();
        }
    }

    /** Scroll from anywhere in clipboard mode; a real scroll suppresses the tap. */
    private void moveClipboardPointer(PointerState state, float y) {
        if (Math.abs(y - state.downY) > dp(12)) {
            state.dragging = true;
            cancelPending(state);
        }
        int steps = (int) (-(y - state.clipboardY) / dp(CLIPBOARD_SCROLL_STEP_DP));
        if (steps == 0) return;
        int next = ClipboardLogic.clampScroll(clipboardScroll + steps, clipboardHistory.size());
        state.clipboardY -= steps * dp(CLIPBOARD_SCROLL_STEP_DP);
        if (next != clipboardScroll) {
            clipboardScroll = next;
            invalidateKeys();
        }
    }

    private void finishPointer(MotionEvent event, int index) {
        int id = event.getPointerId(index);
        PointerState state = pointers.get(id);
        if (state == null) return;
        float x = event.getX(index);
        float y = event.getY(index);
        cancelPending(state);
        pointers.remove(id);
        if (state.cursorMode) {
            moveCursor(state, x, y, event.getEventTime());
            cursorPointerId = MotionEvent.INVALID_POINTER_ID;
        } else if (state.kind == KIND_BAR) {
            if (barPointerId == id) barPointerId = MotionEvent.INVALID_POINTER_ID;
            if (!state.dragging) handleBarTap(x, y);
        } else if (state.dragging || state.consumed || state.key == null) {
            // Scrolled, already handled by a long-press, or released off-key.
        } else {
            performClick();
            haptics.tap();
            handleKey(state, x - state.downX, y - state.downY);
            startFade(state.key.rect(), dp(keyRadiusDp));
        }
        invalidate();
    }

    private void handleBarTap(float x, float y) {
        ensureLayout();
        CandidateBar.Hit hit = bar.hit(x, y);
        switch (hit.target) {
            case PRIVACY:
                performClick();
                if (action != null) action.onPrivateModeToggle();
                break;
            case ADD_WORD:
                performClick();
                startFade(hit.rect, hit.radiusPx);
                if (action != null) action.onAddWordRequested();
                break;
            case EXPAND:
                performClick();
                bar.toggleExpanded();
                cancelKeyPointers();
                break;
            case CHIP:
            case ROW:
                performClick();
                startFade(hit.rect, hit.radiusPx);
                if (hit.target == CandidateBar.Target.ROW) bar.collapse();
                if (action != null) action.onCandidate(hit.candidate.id);
                break;
            default:
                break;
        }
        invalidate();
    }

    private void handleKey(PointerState state, float dx, float dy) {
        String value = state.key.value;
        if (KeyboardMode.isPanelKey(value)) {
            if ("#clip".equals(value)) clipboardScroll = 0;
            setMode(mode.onPanelKey(value));
            return;
        }
        if (action == null) return;
        switch (value) {
            case "#del":
                dispatchBackspace(dx, dy);
                return;
            case "#enter":
                action.onEnter();
                return;
            case "#shift":
                tapShift();
                return;
            case "#clear":
                action.onClipboardClear();
                return;
            case "#small":
                action.onKanaModifier();
                return;
            default:
                break;
        }
        if (value.startsWith(ClipboardLayout.PASTE_PREFIX)) {
            String text = ClipboardLogic.resolvePaste(value, clipboardHistory, state.clipboardText);
            if (text != null) action.onRawText(text);
            return;
        }
        if (" ".equals(value)) {
            action.onSpace(mode.isConversionSpace());
            return;
        }
        if (mode.isEnglishPanel()) {
            boolean upper = mode.shifted && value.length() == 1;
            action.onRawText(upper ? value.toUpperCase(Locale.ROOT) : value);
            setMode(mode.afterCharacter());
        } else if (mode.commitsRawCharacters()) {
            // Symbols' shift is a page switch, not a case change (π must stay π).
            action.onRawText(value);
        } else {
            action.onKana(FlickMap.resolveFlick(value, dx, dy, dp(FLICK_THRESHOLD_DP)));
        }
    }

    private void dispatchBackspace(float dx, float dy) {
        if (action == null) return;
        boolean japanese = mode.isBackspaceFlickEnabled();
        DeleteRange range = japanese
                ? DeleteRange.fromBackspaceFlick(dx, dy, dp(DELETE_FLICK_THRESHOLD_DP)) : null;
        if (range == null) action.onBackspace(japanese);
        else action.onDeleteRange(range);
    }

    /** Tap toggles shift; a quick second tap on the English panel locks caps. */
    private void tapShift() {
        long now = SystemClock.uptimeMillis();
        boolean doubleTap = now - lastShiftTapMs <= ViewConfiguration.getDoubleTapTimeout();
        if (doubleTap && mode.isEnglishPanel() && mode.shifted && !mode.shiftLocked) {
            setMode(mode.withShift(true, true));
            lastShiftTapMs = Long.MIN_VALUE / 2;
        } else {
            setMode(mode.toggledShift());
            lastShiftTapMs = now;
        }
    }

    private void setMode(KeyboardMode next) {
        if (next.equals(mode)) return;
        boolean panelChanged = next.japanese != mode.japanese || next.symbols != mode.symbols
                || next.numberMode != mode.numberMode || next.clipboard != mode.clipboard;
        mode = next;
        bar.setJapanese(mode.japanese);
        invalidateKeys();
        if (panelChanged && action != null) action.onModeChanged(mode);
    }

    private void moveCursor(PointerState state, float x, float y, long eventTime) {
        float step = dp(KeyboardTheme.CURSOR_STEP_DP);
        float dx = x - state.cursorX;
        float dy = y - state.cursorY;
        long elapsed = eventTime - state.cursorEventTime;
        float horizontalSpeed = elapsed > 0
                ? Math.abs(x - state.cursorEventX) * 1000f / elapsed : 0;
        state.cursorEventX = x;
        state.cursorEventTime = eventTime;
        if (Math.abs(dx) >= Math.abs(dy)) {
            int horizontal = CursorPhysics.steps(dx, step);
            if (horizontal == 0) return;
            state.cursorX += horizontal * step;
            state.cursorY = y;
            int accelerated = CursorPhysics.accelerate(horizontal, horizontalSpeed,
                    dp(KeyboardTheme.CURSOR_ACCELERATION_DP_PER_SECOND));
            if (action != null) action.onCursorMove(accelerated, 0);
        } else {
            int vertical = CursorPhysics.steps(dy, step);
            if (vertical == 0) return;
            state.cursorX = x;
            state.cursorY += vertical * step;
            if (action != null) action.onCursorMove(0, vertical);
        }
        haptics.cursorTick();
    }

    private void cancelPending(PointerState state) {
        if (state.pending != null) {
            handler.removeCallbacks(state.pending);
            state.pending = null;
        }
    }

    private void cancelPointers() {
        for (int i = 0; i < pointers.size(); i++) cancelPending(pointers.valueAt(i));
        pointers.clear();
        barPointerId = MotionEvent.INVALID_POINTER_ID;
        cursorPointerId = MotionEvent.INVALID_POINTER_ID;
        invalidate();
    }

    /** Drops key presses (e.g. the candidate list now covers the keys). */
    private void cancelKeyPointers() {
        for (int i = pointers.size() - 1; i >= 0; i--) {
            PointerState state = pointers.valueAt(i);
            if (state.kind != KIND_KEY) continue;
            cancelPending(state);
            pointers.removeAt(i);
        }
        cursorPointerId = MotionEvent.INVALID_POINTER_ID;
    }

    private boolean isPressed(KeyLayout.Key key) {
        for (int i = 0; i < pointers.size(); i++) {
            PointerState state = pointers.valueAt(i);
            if (state.kind == KIND_KEY && key.sameBounds(state.key)) return true;
        }
        return false;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    // ------------------------------------------------------------------ resize

    private boolean handleResizeTouch(MotionEvent event) {
        int eventAction = event.getActionMasked();
        if (eventAction == MotionEvent.ACTION_DOWN) {
            resizeEdges = ResizeGeometry.detectEdges(event.getX(), event.getY(),
                    keyboardLeft(), keyboardRight(), keyboardBoundary(), dp(RESIZE_SLOP_DP));
            if (resizeEdges == 0) return true;
            resizePointerId = event.getPointerId(0);
            resizeDownRawX = event.getRawX();
            resizeDownRawY = event.getRawY();
            resizeStart = new ResizeGeometry.Frame(
                    keyboardWidthDp, keyboardHeightDp, keyboardLeftDp, bottomGapDp);
        } else if (eventAction == MotionEvent.ACTION_MOVE
                && resizePointerId != MotionEvent.INVALID_POINTER_ID && resizeStart != null) {
            if (event.findPointerIndex(resizePointerId) < 0) return true;
            int maxRight = availableWidthDp == Integer.MAX_VALUE
                    ? pxToDp(getResources().getDisplayMetrics().widthPixels) : availableWidthDp;
            int maxHeight = availableHeightDp == Integer.MAX_VALUE
                    ? KeyboardGeometry.MAX_HEIGHT_DP
                    : Math.min(KeyboardGeometry.MAX_HEIGHT_DP,
                            availableHeightDp - resizeStart.bottomGapDp);
            int maxGap = availableHeightDp == Integer.MAX_VALUE
                    ? pxToDp(getResources().getDisplayMetrics().heightPixels)
                    : Math.max(0, availableHeightDp - resizeStart.heightDp);
            ResizeGeometry.Frame next = ResizeGeometry.applyDrag(resizeEdges, resizeStart,
                    pxToDp(event.getRawX() - resizeDownRawX),
                    pxToDp(event.getRawY() - resizeDownRawY),
                    Math.min(KeyboardGeometry.MIN_WIDTH_DP, maxRight), maxRight, maxHeight, maxGap);
            keyboardWidthDp = next.widthDp;
            keyboardHeightDp = next.heightDp;
            keyboardLeftDp = next.leftDp;
            bottomGapDp = next.bottomGapDp;
            constrainFrame();
            invalidateKeys();
            requestLayout();
        } else if (eventAction == MotionEvent.ACTION_UP
                || eventAction == MotionEvent.ACTION_CANCEL) {
            resizePointerId = MotionEvent.INVALID_POINTER_ID;
            resizeEdges = 0;
            resizeStart = null;
        }
        return true;
    }

    // ----------------------------------------------------------------- helpers

    private float centeredY(float center) {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        return center - (metrics.ascent + metrics.descent) / 2f;
    }

    private int pxToDp(float value) {
        return KeyboardGeometry.pxToDp(value, getResources().getDisplayMetrics().density);
    }

    private int dp(float value) {
        return KeyboardGeometry.dpToPx(value, getResources().getDisplayMetrics().density);
    }
}
