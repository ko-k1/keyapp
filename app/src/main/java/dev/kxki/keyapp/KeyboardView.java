package dev.kxki.keyapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.VelocityTracker;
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
import dev.kxki.keyapp.keyboard.CandidateBarPainter;
import dev.kxki.keyapp.keyboard.CandidateStrip;
import dev.kxki.keyapp.keyboard.CursorPhysics;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.Haptics;
import dev.kxki.keyapp.keyboard.KeyFadeTracker;
import dev.kxki.keyapp.keyboard.KeyLayout;
import dev.kxki.keyapp.keyboard.KeyPainter;
import dev.kxki.keyapp.keyboard.KeyPress;
import dev.kxki.keyapp.keyboard.KeyboardFrame;
import dev.kxki.keyapp.keyboard.KeyboardGeometry;
import dev.kxki.keyapp.keyboard.KeyboardMode;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.KeyboardTheme;
import dev.kxki.keyapp.keyboard.RecedingKeys;
import dev.kxki.keyapp.keyboard.ResizeGeometry;
import dev.kxki.keyapp.keyboard.ShiftTaps;
import dev.kxki.keyapp.keyboard.SplitMode;
import dev.kxki.keyapp.keyboard.ThemeMode;

/**
 * The keyboard: panel state, layout and gestures, reported as
 * {@link OnKeyboardAction} calls. Painters do the drawing, the service owns
 * every decision about text, and the glass sheet behind is a background.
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
        /** Shift was tapped or released: suggestions follow its case. */
        default void onShiftChanged() {}
    }

    private static final float FLICK_THRESHOLD_DP = FlickMap.FLICK_THRESHOLD_DP;
    /**
     * Backspace flicks delete whole ranges (even the entire field), so they
     * need a deliberate swipe: a small drift while tapping must stay a single
     * backspace.
     */
    static final float DELETE_FLICK_THRESHOLD_DP = 32f;
    private static final float SCROLL_SLOP_DP = 8f;
    private static final float CLIPBOARD_SCROLL_STEP_DP = 32f;
    private static final long KEY_FADE_DURATION_MS = 160;
    private static final long DELETE_REPEAT_START_MS = 400;
    private static final long DELETE_REPEAT_INTERVAL_MS = 50;
    private static final int NONE = MotionEvent.INVALID_POINTER_ID;

    private final float density;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Haptics haptics;
    private final CandidateBar bar;
    private final CandidateBarPainter barPainter;
    private final KeyPainter keyPainter;
    private final RecedingKeys recedingKeys;
    private final RecedingKeys.Content keyContent = this::drawKeysAndLabels;
    private final RectF keyArea = new RectF();
    private final KeyboardFrame frame;
    private KeyFadeTracker fades = new KeyFadeTracker(KEY_FADE_DURATION_MS);
    private GlassPalette palette;

    private OnKeyboardAction action;
    private KeyboardMode mode = KeyboardMode.initial();
    private KeyboardSettings settings;
    private boolean flickPreviewEnabled = true;
    private boolean keyFadeEnabled = true;
    private int keyGapDp = KeyboardSettings.DEFAULT_KEY_GAP_DP;
    private int keyRadiusDp = KeyboardSettings.DEFAULT_KEY_RADIUS_DP;
    private SplitMode splitMode = SplitMode.OFF;
    private int splitGapPercent = SplitMode.DEFAULT_GAP_PERCENT;

    private String enterLabel = "";
    private boolean composing;
    private List<String> clipboardHistory = Collections.emptyList();
    private int clipboardScroll;
    private final ShiftTaps shiftTaps = new ShiftTaps();
    private boolean resizeMode;

    private List<KeyLayout.Key> keys = Collections.emptyList();
    private boolean keysDirty = true;
    private final SparseArray<KeyPress> presses = new SparseArray<>();
    private int pressCount;
    private final List<KeyLayout.Key> flickedKeys = new ArrayList<>(2);
    private int cursorPointer = NONE;
    private int barPointer = NONE;
    private VelocityTracker barVelocity;

    public KeyboardView(Context context) {
        super(context);
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        density = metrics.density;
        frame = new KeyboardFrame(density);
        haptics = new Haptics(this);
        bar = new CandidateBar(context);
        barPainter = new CandidateBarPainter(bar, string(context, R.string.kana_only_notice,
                "Kana only · Mozc unavailable"));
        keyPainter = new KeyPainter(density);
        recedingKeys = new RecedingKeys(density);
        setPalette(GlassPalette.of(ThemeMode.isSystemNight(context), 0, false));
        setBackgroundColor(Color.TRANSPARENT);
        setMinimumHeight(dp(KeyboardFrame.DEFAULT_HEIGHT_DP));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(string(context, R.string.keyboard_content_description,
                "KeyApp keyboard"));
    }

    private static String string(Context context, int id, String fallback) {
        try {
            return context.getString(id);
        } catch (android.content.res.Resources.NotFoundException ignored) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- state API

    public void setAction(OnKeyboardAction action) { this.action = action; }

    public KeyboardMode mode() { return mode; }

    /** Raw English panel: auto-caps and letter long-press apply here only. */
    public boolean isEnglishPanel() { return mode.isEnglishPanel(); }

    /** New editor: show {@code initial} and drop every transient state. */
    public void resetForInput(KeyboardMode initial) {
        cancelPresses();
        clearFades();
        mode = initial == null ? KeyboardMode.initial() : initial;
        composing = false;
        clipboardScroll = 0;
        shiftTaps.reset();
        bar.reset();
        bar.setJapanese(mode.japanese);
        invalidateKeys();
    }

    public void resetForInput() { resetForInput(KeyboardMode.initial()); }

    /** A picked word used the one-shot shift. Elsewhere shift is a page, which stays. */
    public void releaseShift() {
        if (mode.isEnglishPanel()) setMode(mode.afterCharacter());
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

    /** Enter key label for the current editor action; empty = plain return. */
    public void setEnterLabel(String label) {
        String next = label == null ? "" : label;
        if (next.equals(enterLabel)) return;
        enterLabel = next;
        invalidateKeys();
    }

    /** While kana is composed, space converts and return confirms; their labels say so. */
    public void setComposing(boolean isComposing) {
        if (composing == isComposing) return;
        composing = isComposing;
        invalidateKeys();
    }

    public void setPalette(GlassPalette next) {
        palette = next;
        keyPainter.setPalette(next);
        barPainter.setPalette(next);
        invalidateKeys();
    }

    public void setSettings(KeyboardSettings next) {
        KeyboardSettings value = next == null ? KeyboardSettings.defaults() : next;
        if (value.equals(settings)) return;
        settings = value;
        setKeyStyle(value.keyGapDp, value.keyRadiusDp);
        setTextScale(value.textScalePercent);
        setFlickPreviewEnabled(value.flickPreview);
        setKeyFadeEnabled(value.keyFade);
        setHapticEnabled(value.haptics);
        shiftTaps.setLocksCaps(value.doubleTapCapsLock);
        setSplit(value.splitMode, value.splitGapPercent);
    }

    public void setHapticEnabled(boolean enabled) { haptics.setEnabled(enabled); }

    public void setKeyStyle(int gapDp, int radiusDp) {
        keyGapDp = KeyboardGeometry.clamp(gapDp, 0, KeyboardSettings.MAX_KEY_GAP_DP);
        keyRadiusDp = KeyboardGeometry.clamp(radiusDp, 0, KeyboardSettings.MAX_KEY_RADIUS_DP);
        clearFades();
        invalidateKeys();
    }

    /** Size of the key labels on every panel, in percent of the designed size. */
    public void setTextScale(int percent) {
        keyPainter.setTextScale(percent);
        invalidateKeys();
    }

    public void setSplit(SplitMode splitMode, int gapPercent) {
        this.splitMode = splitMode == null ? SplitMode.OFF : splitMode;
        this.splitGapPercent = SplitMode.clampGapPercent(gapPercent);
        clearFades();
        invalidateKeys();
    }

    /** Whether the current frame renders as two halves. */
    public boolean isSplitActive() { return splitMode.isActive(drawnWidthDp()); }

    /** Width actually drawn: the configured frame clipped to the view. */
    private int drawnWidthDp() {
        float right = frame.right(getWidth());
        if (getWidth() > 0) right = Math.min(right, getWidth());
        return Math.max(0, KeyboardGeometry.pxToDp(right - frame.left(), density));
    }

    public void setFlickPreviewEnabled(boolean enabled) {
        flickPreviewEnabled = enabled;
        if (!enabled) {
            for (int i = 0; i < presses.size(); i++) {
                KeyPress press = presses.valueAt(i);
                if (press.flicks != null) cancelPending(press);
                press.flickVisible = false;
                press.flickHints = false;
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

    void setKeyboardFrame(ResizeGeometry.Frame next) {
        setKeyboardFrame(next.widthDp, next.heightDp, next.leftDp, next.bottomGapDp);
    }

    void setKeyboardFrame(int widthDp, int heightDp, int leftDp, int gapDp) {
        frame.set(widthDp, heightDp, leftDp, gapDp);
        clearFades();
        invalidateKeys();
        requestLayout();
    }

    /** The frame to save, which may be larger than what fits this view. */
    ResizeGeometry.Frame getFrameToStore() { return frame.toStore(); }

    int getKeyboardWidthDp() { return frame.widthDp(); }
    int getKeyboardHeightDp() { return frame.heightDp(); }
    int getKeyboardLeftDp() { return frame.leftDp(); }
    int getKeyboardBottomGapDp() { return frame.bottomGapDp(); }

    void setResizeMode(boolean enabled) {
        resizeMode = enabled;
        cancelPresses();
        clearFades();
        frame.cancelDrag();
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

    /** Engine snapshot for a Japanese panel: candidates, availability, private mode. */
    public void setImeState(List<ImeCandidate> candidates, boolean available, boolean isPrivate) {
        setEngineState(available, isPrivate);
        setCandidates(candidates);
    }

    public void setEngineState(boolean available, boolean isPrivate) {
        bar.setEngineState(available, isPrivate);
        invalidate();
    }

    /** Suggestions for the language of the visible panel. */
    public void setCandidates(List<ImeCandidate> candidates) {
        bar.setCandidates(candidates);
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelPresses();
        clearFades();
    }

    // ------------------------------------------------------ measuring and layout

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        frame.setAvailable(availableDp(widthMeasureSpec), availableDp(heightMeasureSpec));
        int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Math.round(frame.right(getWidth())) : MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, frame.measuredHeight());
        invalidateKeys();
    }

    private int availableDp(int measureSpec) {
        return MeasureSpec.getMode(measureSpec) == MeasureSpec.UNSPECIFIED
                ? KeyboardFrame.UNBOUNDED
                : KeyboardGeometry.pxToDp(MeasureSpec.getSize(measureSpec), density);
    }

    private void invalidateKeys() {
        keysDirty = true;
        invalidate();
    }

    /** Rebuilds keys and bar only when something they depend on changed. */
    private void ensureLayout() {
        float left = frame.left();
        float right = frame.right(getWidth());
        float top = bar.barHeight() + dp(KeyboardTheme.KEYS_TOP_PADDING_DP);
        float bottom = frame.bottom() - dp(KeyboardTheme.KEYS_BOTTOM_PADDING_DP);
        if (keysDirty) {
            keysDirty = false;
            float gap = dp(keyGapDp);
            KeyLayout.Input input = new KeyLayout.Input();
            input.mode = mode;
            input.composing = composing;
            input.clipboardHistory = clipboardHistory;
            input.clipboardScroll = clipboardScroll;
            input.enterLabel = enterLabel;
            input.leftPx = left;
            input.topPx = top;
            input.widthPx = right - left;
            input.keyHeightPx = Math.max(dp(KeyboardTheme.MIN_KEY_HEIGHT_DP),
                    (bottom - top - gap * 3) / 4f);
            input.pitchPx = input.keyHeightPx + gap;
            input.gapPx = gap;
            input.marginPx = dp(KeyboardTheme.KEYS_SIDE_MARGIN_DP);
            input.split = isSplitActive();
            input.splitGapPx = dp(SplitMode.gapDp(drawnWidthDp(), splitGapPercent));
            keys = KeyLayout.build(input);
            keyPainter.setKeys(keys, mode, !enterLabel.isEmpty() && !composing, dp(keyRadiusDp));
        }
        keyArea.set(left, bar.barHeight(), right, frame.bottom());
        bar.layout(left, right, frame.bottom());
    }

    // ----------------------------------------------------------------- drawing

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        boolean animating = bar.animate();
        ensureLayout();
        long now = SystemClock.uptimeMillis();
        fades.prune(now);
        float covered = bar.expansion();
        if (covered <= 0f || covered >= 1f) recedingKeys.release();
        if (covered <= 0f) {
            keyPainter.drawKeys(canvas);
            drawTouches(canvas, now);
            barPainter.draw(canvas);
            animating |= drawLabels(canvas, now);
        } else {
            if (covered < 1f) {
                recedingKeys.draw(canvas, keyArea, covered, bar.listEdge(), bar.listFeather(),
                        keyContent);
            }
            drawTouches(canvas, now);
            barPainter.draw(canvas);
        }
        if (resizeMode) drawResizeHandles(canvas);
        // Not from a posted callback: that would only invalidate every second frame.
        if (animating || !fades.isEmpty()) postInvalidateOnAnimation();
    }

    private void drawKeysAndLabels(Canvas canvas) {
        keyPainter.drawKeys(canvas);
        drawLabels(canvas, SystemClock.uptimeMillis());
    }

    /** Pressed keys and candidates, and the fading ones just released. */
    private void drawTouches(Canvas canvas, long now) {
        for (int i = 0; i < presses.size(); i++) {
            KeyPress press = presses.valueAt(i);
            if (press.highlight != null) {
                float give = bar.give();
                canvas.translate(0f, give);
                drawTouch(canvas, press.highlight, bar.pillRadius());
                canvas.translate(0f, -give);
            } else if (press.key != null) {
                drawTouch(canvas, press.key.rect(), dp(keyRadiusDp));
            }
        }
        for (KeyFadeTracker.FadeFrame fade : fades.frames(now)) {
            keyPainter.drawTouch(canvas, fade.left, fade.top, fade.right, fade.bottom,
                    fade.radiusPx, 1f - fade.progress);
        }
    }

    private void drawTouch(Canvas canvas, RectF rect, float radius) {
        keyPainter.drawTouch(canvas, rect.left, rect.top, rect.right, rect.bottom, radius, 1f);
    }

    /** Returns whether a flick slide is still running. */
    private boolean drawLabels(Canvas canvas, long now) {
        if (cursorPointer != NONE) return false; // a trackpad has no letters
        flickedKeys.clear();
        for (int i = 0; i < presses.size(); i++) {
            KeyPress press = presses.valueAt(i);
            if (press.showsFlick()) flickedKeys.add(press.key);
        }
        keyPainter.drawLabels(canvas, flickedKeys);
        boolean running = false;
        for (int i = 0; i < presses.size(); i++) {
            KeyPress press = presses.valueAt(i);
            if (!press.showsFlick()) continue;
            float progress = press.flickProgress(now);
            running |= progress < 1f;
            keyPainter.drawFlick(canvas, press.key, press.flicks, press.flickFrom, press.flickTo,
                    progress, press.flickHints);
        }
        return running;
    }

    private void drawResizeHandles(Canvas canvas) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float left = frame.left();
        float right = frame.right(getWidth());
        float bottom = frame.bottom();
        float inset = dp(3);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(palette.resizeFrame);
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

    private void startFade(RectF rect, float radiusPx) {
        if (!keyFadeEnabled || rect == null) return;
        fades.add(rect.left, rect.top, rect.right, rect.bottom, radiusPx,
                SystemClock.uptimeMillis());
        postInvalidateOnAnimation();
    }

    private void clearFades() {
        if (fades.isEmpty()) return;
        fades.clear();
        invalidate();
    }

    // ------------------------------------------------------------------- touch

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (resizeMode) {
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            if (frame.onTouch(event, getWidth(), metrics.widthPixels, metrics.heightPixels)) {
                invalidateKeys();
                requestLayout();
            }
            return true;
        }
        ensureLayout();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelPresses();
                startPress(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                startPress(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_MOVE:
                movePresses(event);
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                finishPress(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_CANCEL:
                // Abort in-flight presses only; completed-release fades animate out.
                cancelPresses();
                break;
            default:
                break;
        }
        return true;
    }

    private void startPress(MotionEvent event, int index) {
        if (cursorPointer != NONE) return;
        int id = event.getPointerId(index);
        float x = event.getX(index);
        float y = event.getY(index);
        if (bar.owns(x, y)) {
            if (barPointer != NONE) return;
            barPointer = id;
            barVelocity = VelocityTracker.obtain();
            barVelocity.addMovement(event);
            KeyPress press = new KeyPress(
                    id, pressCount++, true, null, x, y, event.getEventTime());
            press.dragging = bar.stopFling();
            press.barHit = bar.hit(x, y);
            if (!press.dragging) press.highlight = press.barHit.rect;
            presses.put(id, press);
            invalidate();
            return;
        }
        if (bar.coversKeys()) return;

        // However far apart the keys are, there is no dead strip between them.
        float slop = Math.max(dp(4), dp(keyGapDp) / 2f + 1f);
        int keyIndex = KeyLayout.hitTest(keys, x, y, slop, slop);
        KeyLayout.Key key = keyIndex < 0 ? null : keys.get(keyIndex);
        if (key != null && key.isInert()) key = null;
        KeyPress press = new KeyPress(id, pressCount++, false, key, x, y, event.getEventTime());
        if (mode.clipboard && key != null && key.value.startsWith(ClipboardLogic.PASTE_PREFIX)) {
            // Snapshot what the user pressed so a history update between
            // DOWN/UP cannot redirect the paste to a different entry.
            press.clipboardText = ClipboardLogic.resolvePaste(key.value, clipboardHistory, null);
        }
        presses.put(id, press);
        if (key != null) scheduleLongPress(press);
        invalidate();
    }

    /** Each key has at most one hold behavior, so one pending runnable suffices. */
    private void scheduleLongPress(KeyPress press) {
        String value = press.key.value;
        long longPress = ViewConfiguration.getLongPressTimeout();
        if ("#del".equals(value)) {
            press.pending = new Runnable() {
                @Override public void run() {
                    if (presses.get(press.id) != press) return;
                    press.consumed = true; // release must not add another delete
                    dispatchBackspace(0, 0);
                    handler.postDelayed(this, DELETE_REPEAT_INTERVAL_MS);
                }
            };
            handler.postDelayed(press.pending, DELETE_REPEAT_START_MS);
        } else if ("#shift".equals(value)) {
            hold(press, longPress, () -> {
                press.consumed = true;
                boolean lock = !mode.shiftLocked;
                changeShift(mode.withShift(lock, lock));
                haptics.longPress();
            });
        } else if (mode.isEnglishPanel() && EnglishTextRules.longPressAlt(value) != null) {
            String alt = EnglishTextRules.longPressAlt(value);
            hold(press, longPress, () -> {
                press.consumed = true;
                if (action != null) action.onRawText(alt);
                startFade(press.key.rect(), dp(keyRadiusDp));
                haptics.longPress();
                invalidate();
            });
        } else if (" ".equals(value)) {
            hold(press, longPress, () -> enterCursorMode(press));
        } else if (mode.isFlickEntry() && FlickMap.flickRow(value) != null) {
            press.setFlicks(FlickMap.flickRow(value));
            if (!flickPreviewEnabled) return;
            hold(press, longPress, () -> {
                if (!flickPreviewEnabled) return;
                press.flickVisible = true;
                press.flickHints = true;
                invalidate();
            });
        }
    }

    private void hold(KeyPress press, long delayMs, Runnable behavior) {
        press.pending = () -> {
            if (presses.get(press.id) == press) behavior.run();
        };
        handler.postDelayed(press.pending, delayMs);
    }

    /** Space long-press: the keyboard becomes a trackpad for this finger. */
    private void enterCursorMode(KeyPress press) {
        for (int i = presses.size() - 1; i >= 0; i--) {
            if (presses.valueAt(i) != press) removePressAt(i);
        }
        endBarPress();
        cursorPointer = press.id;
        press.movesCursor = true;
        press.cursorEventX = press.cursorX;
        press.cursorEventTime = SystemClock.uptimeMillis();
        haptics.longPress();
        invalidate();
    }

    private void movePresses(MotionEvent event) {
        if (barVelocity != null) barVelocity.addMovement(event);
        for (int i = 0; i < event.getPointerCount(); i++) {
            KeyPress press = presses.get(event.getPointerId(i));
            if (press == null) continue;
            press.x = event.getX(i);
            press.y = event.getY(i);
            if (press.movesCursor) moveCursor(press, event.getEventTime());
            else if (press.onBar) dragBar(press);
            else if (mode.clipboard) dragClipboard(press);
            else moveKeyPress(press);
        }
    }

    private void moveKeyPress(KeyPress press) {
        if (Math.abs(press.x - press.downX) + Math.abs(press.y - press.downY)
                > dp(FLICK_THRESHOLD_DP)) {
            cancelPending(press);
            if (press.flicks != null && flickPreviewEnabled) press.flickVisible = true;
        }
        if (!press.showsFlick()) return;
        if (press.updateFlick(dp(FLICK_THRESHOLD_DP), SystemClock.uptimeMillis())) {
            haptics.cursorTick();
        }
        invalidate();
    }

    private boolean isInList(KeyPress press) { return press.downY >= bar.barHeight(); }

    private void dragBar(KeyPress press) {
        if (press.barDrag == KeyPress.BarDrag.NONE && !startBarDrag(press)) return;
        float dx = press.x - press.scrolledX;
        float dy = press.y - press.scrolledY;
        press.scrolledX = press.x;
        press.scrolledY = press.y;
        if (press.barDrag != KeyPress.BarDrag.EXPANSION) {
            bar.drag(press.barDrag == KeyPress.BarDrag.LIST, dx, dy);
        } else if (bar.pullList(dy)) {
            haptics.cursorTick(); // far enough to stay there
        }
        invalidate();
    }

    /** Once the finger has moved enough: scroll sideways, or pull the list out or back. */
    private boolean startBarDrag(KeyPress press) {
        float dx = Math.abs(press.x - press.downX);
        float dy = Math.abs(press.y - press.downY);
        int slop = dp(SCROLL_SLOP_DP);
        KeyPress.BarDrag drag;
        if (isInList(press)) {
            if (dy <= slop) return false;
            drag = bar.listScrolls() ? KeyPress.BarDrag.LIST : KeyPress.BarDrag.EXPANSION;
        } else if (dx >= dy) {
            if (dx <= slop) return false;
            drag = KeyPress.BarDrag.STRIP;
        } else {
            // Up, there is nothing to pull unless the list is out.
            if (dy <= slop || (press.y < press.downY && !bar.isExpanded())) return false;
            drag = KeyPress.BarDrag.EXPANSION;
        }
        press.startBarDrag(drag, slop);
        if (drag == KeyPress.BarDrag.EXPANSION) {
            bar.grabList();
            // The words only give a little when nothing is hidden, and can still be chosen.
            if (!bar.coversKeys()) return true;
            cancelKeyPresses();
        }
        press.dragging = true;
        press.highlight = null;
        return true;
    }

    /** Scroll from anywhere in clipboard mode; a real scroll suppresses the tap. */
    private void dragClipboard(KeyPress press) {
        if (Math.abs(press.y - press.downY) > dp(SCROLL_SLOP_DP + 4)) {
            press.dragging = true;
            cancelPending(press);
        }
        int steps = (int) (-(press.y - press.scrolledY) / dp(CLIPBOARD_SCROLL_STEP_DP));
        if (steps == 0) return;
        int next = ClipboardLogic.clampScroll(clipboardScroll + steps, clipboardHistory.size());
        press.scrolledY -= steps * dp(CLIPBOARD_SCROLL_STEP_DP);
        if (next != clipboardScroll) {
            clipboardScroll = next;
            invalidateKeys();
        }
    }

    private void finishPress(MotionEvent event, int index) {
        int id = event.getPointerId(index);
        KeyPress press = presses.get(id);
        if (press == null) return;
        press.x = event.getX(index);
        press.y = event.getY(index);
        cancelPending(press);
        presses.remove(id);
        if (press.movesCursor) {
            moveCursor(press, event.getEventTime());
            cursorPointer = NONE;
        } else if (press.onBar) {
            releaseBar(press);
            if (!press.dragging) tapBar(press);
            endBarPress();
        } else if (press.wouldType()) {
            if (!mode.clipboard) typeEarlierPresses(press);
            type(press);
        }
        invalidate();
    }

    /** Types the keys that went down before {@code released} and are still held. */
    private void typeEarlierPresses(KeyPress released) {
        if (presses.size() == 0) return;
        List<KeyPress> down = new ArrayList<>(presses.size());
        for (int i = 0; i < presses.size(); i++) down.add(presses.valueAt(i));
        for (KeyPress earlier : KeyPress.pressedBefore(released, down)) {
            cancelPending(earlier);
            earlier.consumed = true;
            earlier.flicks = null;
            type(earlier);
        }
    }

    private void type(KeyPress press) {
        performClick();
        haptics.tap();
        typeKey(press);
        startFade(press.key.rect(), dp(keyRadiusDp));
    }

    /** What was dragged goes on at the speed of the finger. */
    private void releaseBar(KeyPress press) {
        if (press.barDrag == KeyPress.BarDrag.NONE) return;
        ViewConfiguration configuration = ViewConfiguration.get(getContext());
        barVelocity.computeCurrentVelocity(1000, configuration.getScaledMaximumFlingVelocity());
        float vx = barVelocity.getXVelocity(press.id);
        float vy = barVelocity.getYVelocity(press.id);
        if (press.barDrag == KeyPress.BarDrag.EXPANSION) {
            if (bar.releaseList(vy)) haptics.cursorTick();
            return;
        }
        boolean inList = press.barDrag == KeyPress.BarDrag.LIST;
        if (Math.abs(inList ? vy : vx) < configuration.getScaledMinimumFlingVelocity()) return;
        bar.fling(inList, vx, vy);
    }

    private void tapBar(KeyPress press) {
        CandidateBar.Hit hit = bar.hit(press.x, press.y);
        if (hit.target == CandidateBar.Target.NONE || hit.target != press.barHit.target) return;
        ImeCandidate chosen = null;
        if (hit.target == CandidateBar.Target.CANDIDATE) {
            chosen = CandidateStrip.find(bar.candidates(), press.barHit.candidate);
            if (chosen == null) return;
        }
        performClick();
        if (chosen == null || chosen == hit.candidate) startFade(hit.rect, bar.pillRadius());
        if (hit.target == CandidateBar.Target.EXPAND) {
            bar.toggleExpanded();
            cancelKeyPresses();
        }
        if (action == null) return;
        switch (hit.target) {
            case PRIVACY:
                action.onPrivateModeToggle();
                break;
            case ADD_WORD:
                action.onAddWordRequested();
                break;
            case CANDIDATE:
                haptics.tap();
                bar.collapse();
                action.onCandidate(chosen.id);
                break;
            default:
                break;
        }
    }

    private void moveCursor(KeyPress press, long eventTime) {
        float step = dp(KeyboardTheme.CURSOR_STEP_DP);
        float dx = press.x - press.cursorX;
        float dy = press.y - press.cursorY;
        long elapsed = eventTime - press.cursorEventTime;
        float horizontalSpeed = elapsed > 0
                ? Math.abs(press.x - press.cursorEventX) * 1000f / elapsed : 0;
        press.cursorEventX = press.x;
        press.cursorEventTime = eventTime;
        if (Math.abs(dx) >= Math.abs(dy)) {
            int horizontal = CursorPhysics.steps(dx, step);
            if (horizontal == 0) return;
            press.cursorX += horizontal * step;
            press.cursorY = press.y;
            int accelerated = CursorPhysics.accelerate(horizontal, horizontalSpeed,
                    dp(KeyboardTheme.CURSOR_ACCELERATION_DP_PER_SECOND));
            if (action != null) action.onCursorMove(accelerated, 0);
        } else {
            int vertical = CursorPhysics.steps(dy, step);
            if (vertical == 0) return;
            press.cursorX = press.x;
            press.cursorY += vertical * step;
            if (action != null) action.onCursorMove(0, vertical);
        }
        haptics.cursorTick();
    }

    private void cancelPending(KeyPress press) {
        if (press.pending == null) return;
        handler.removeCallbacks(press.pending);
        press.pending = null;
    }

    private void removePressAt(int index) {
        cancelPending(presses.valueAt(index));
        presses.removeAt(index);
    }

    private void endBarPress() {
        barPointer = NONE;
        bar.cancelPull();
        if (barVelocity == null) return;
        barVelocity.recycle();
        barVelocity = null;
    }

    private void cancelPresses() {
        for (int i = presses.size() - 1; i >= 0; i--) removePressAt(i);
        endBarPress();
        cursorPointer = NONE;
        invalidate();
    }

    /** Drops key presses, because the candidate list now covers the keys. */
    private void cancelKeyPresses() {
        for (int i = presses.size() - 1; i >= 0; i--) {
            if (!presses.valueAt(i).onBar) removePressAt(i);
        }
        cursorPointer = NONE;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    // -------------------------------------------------------------------- keys

    private void typeKey(KeyPress press) {
        String value = press.key.value;
        float dx = press.x - press.downX;
        float dy = press.y - press.downY;
        if (!"#shift".equals(value)) shiftTaps.reset();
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
                tapShift(press);
                return;
            case "#clear":
                action.onClipboardClear();
                return;
            case "#small":
                action.onKanaModifier();
                return;
            case " ":
                action.onSpace(mode.isConversionSpace());
                return;
            default:
                break;
        }
        if (value.startsWith(ClipboardLogic.PASTE_PREFIX)) {
            String text = ClipboardLogic.resolvePaste(value, clipboardHistory, press.clipboardText);
            if (text != null) action.onRawText(text);
        } else if (mode.isEnglishPanel()) {
            boolean upper = mode.shifted && value.length() == 1;
            // Shift is released first, so suggestions already know about it.
            setMode(mode.afterCharacter());
            action.onRawText(upper ? value.toUpperCase(Locale.ROOT) : value);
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
    private void tapShift(KeyPress press) {
        changeShift(shiftTaps.tap(mode, press.downTime, SystemClock.uptimeMillis(),
                ViewConfiguration.getDoubleTapTimeout()));
    }

    /** Elsewhere shift is a page, which {@link #setMode} reports if it has to. */
    private void changeShift(KeyboardMode next) {
        setMode(next);
        if (action != null && mode.isEnglishPanel()) action.onShiftChanged();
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

    private int dp(float value) { return KeyboardGeometry.dpToPx(value, density); }
}
