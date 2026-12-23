package dev.kxki.keyapp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import dev.kxki.keyapp.clipboard.ClipboardCaptureController;
import dev.kxki.keyapp.english.EnglishPredictor;
import dev.kxki.keyapp.english.EnglishSuggester;
import dev.kxki.keyapp.english.EnglishTextRules;
import dev.kxki.keyapp.english.EnglishTyper;
import dev.kxki.keyapp.english.WordContext;
import dev.kxki.keyapp.ime.ComposingRegion;
import dev.kxki.keyapp.ime.EditorTextCache;
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.InputConnectionOps;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.ime.TextEngineFactory;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.keyboard.EditorProfile;
import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.GlassSheet;
import dev.kxki.keyapp.keyboard.KeyboardMode;
import dev.kxki.keyapp.keyboard.KeyboardTheme;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.privacy.PrivacyPolicy;

/**
 * Connects the editor, the keyboard view and the two ways of typing: Japanese
 * goes through the {@link TextEngine} on its own thread, Latin text through
 * {@link EnglishTyper} straight into the editor.
 *
 * <p>Not final only because tests put their own editor behind it.
 */
public class KeyAppImeService extends InputMethodService
        implements KeyboardView.OnKeyboardAction, ImeListener, EnglishTyper.Host {
    private static final int DEFAULT_HEIGHT_DP = 300;

    private final EditorTextCache cache = new EditorTextCache();
    private TextEngine controller;
    private EnglishTyper typer;
    private KeyboardView keyboard;
    private ClipboardCaptureController clipboard;
    private SharedPreferences preferences;
    private EditorProfile profile = EditorProfile.plainText();
    private ImeState state;
    private long activeToken;
    private boolean forcedPrivate;
    private boolean manualPrivate;
    private final ComposingRegion composing = new ComposingRegion();

    private boolean blurAvailable;
    private Consumer<Boolean> blurListener;
    private GlassPalette palette;
    private int[] appliedFrame;

    // --------------------------------------------------------------- lifecycle

    @Override public void onCreate() {
        super.onCreate();
        preferences = KeyboardPrefsRepository.prefs(this);
        controller = TextEngineFactory.create(this, this);
        typer = new EnglishTyper(this, cache,
                new EnglishSuggester(getApplicationContext(), this::onEnglishSuggestions));
        clipboard = new ClipboardCaptureController(this);
        clipboard.setOnChanged(this::updateClipboardView);
        clipboard.start();
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(manualPrivate);
        watchBlur();
    }

    @Override public View onCreateInputView() {
        keyboard = new KeyboardView(this);
        keyboard.setAction(this);
        keyboard.setClipboardHistory(clipboard.history());
        palette = null;
        appliedFrame = null;
        applyUserSettings();
        if (state != null) applyState(state);
        return keyboard;
    }

    /**
     * The landscape extract (fullscreen) UI would cover the app and squeeze
     * the keyboard; KeyApp always types into the app's own field. Landscape
     * is where split mode is most useful, so it needs the full width.
     */
    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onWindowShown() {
        super.onWindowShown();
        applyUserSettings();
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(isPrivate());
        clipboard.capture();
    }

    @Override public void onStartInput(EditorInfo attribute, boolean restarting) {
        super.onStartInput(attribute, restarting);
        // After a rotation the same editor goes on and still underlines our text,
        // which the engine is about to forget: the next kana would replace it.
        InputConnection connection = getCurrentInputConnection();
        if (composing.isActive() && connection != null) connection.finishComposingText();
        forcedPrivate = PrivacyPolicy.isSensitive(attribute);
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(isPrivate());
        activeToken = controller.begin(isPrivate());
        composing.end();
        if (attribute == null) cache.reset(-1, -1);
        else cache.reset(attribute.initialSelStart, attribute.initialSelEnd);
        // Not from the profile: that one is only replaced once the keyboard shows.
        if (profileOf(attribute).kind == EditorProfile.Kind.RAW) cache.setRaw();
    }

    private static EditorProfile profileOf(EditorInfo attribute) {
        return attribute == null ? EditorProfile.plainText()
                : EditorProfile.from(attribute.inputType, attribute.imeOptions);
    }

    @Override public void onStartInputView(EditorInfo attribute, boolean restarting) {
        super.onStartInputView(attribute, restarting);
        EditorProfile next = profileOf(attribute);
        boolean sameField = restarting && next.isSameKind(profile);
        profile = next;
        if (keyboard == null) return;
        keyboard.setEnterLabel(profile.enterLabel);
        keyboard.setComposing(false);
        // A restart of the same field (chat apps reset it after "send") keeps
        // the user's panel; a new field picks one from its input type.
        if (!sameField) {
            keyboard.resetForInput(profile.initialMode(
                    KeyboardPrefsRepository.lastJapanese(preferences)));
        }
        // begin() reset the engine to non-Japanese; re-sync it with the panel.
        controller.setJapanese(needsEngine());
        typer.start(typerOptions());
        refreshAutoCaps();
        typer.onEditorMoved();
    }

    @Override public void onFinishInput() {
        InputConnection connection = getCurrentInputConnection();
        if (connection != null) connection.finishComposingText();
        controller.abandon();
        typer.save();
        activeToken = 0;
        state = null;
        composing.end();
        // The password field is gone; what is copied from now on is not private.
        forcedPrivate = false;
        clipboard.setPrivate(isPrivate());
        super.onFinishInput();
    }

    @Override public void onWindowHidden() {
        controller.finish();
        typer.save();
        super.onWindowHidden();
    }

    @Override public void onDestroy() {
        unwatchBlur();
        // Still ends the current input, so onFinishInput() needs both writers.
        super.onDestroy();
        clipboard.stop();
        typer.close();
        controller.close();
    }

    /**
     * When the user taps outside the composing text the editor commits it
     * where it is, and an app that clears its field ("send") takes it away;
     * the engine must forget it, or the next kana would be composed together
     * with stale text at the new cursor. A tap inside the text moves the
     * engine's cursor along.
     */
    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart,
            int newSelEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                candidatesStart, candidatesEnd);
        boolean moved = cache.onSelectionChanged(newSelStart, newSelEnd);
        ComposingRegion.Change change = composing.onReport(
                moved, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (change == ComposingRegion.Change.LEFT) {
            InputConnection connection = getCurrentInputConnection();
            if (connection != null) connection.finishComposingText();
            endComposing();
            cache.drop();
            activeToken = controller.resetComposition();
        } else if (change == ComposingRegion.Change.CURSOR) {
            cache.placedInComposing(composing.cursor());
            // A key on its way brings its own cursor, which wins.
            if (controller.isIdle()) controller.placeCursor(composing.cursorInCodePoints());
        } else if (moved && !composing.isActive() && controller.isIdle()
                && (needsEngine() || state != null && !state.candidates.isEmpty())) {
            // Suggestions for the next word made sense at the old position only,
            // and the text in front of the cursor is another one now.
            activeToken = controller.resetComposition();
        }
        if (!moved) return;
        refreshAutoCaps();
        typer.onEditorMoved();
    }

    // ------------------------------------------------------ keyboard actions

    /** False before the keyboard was first shown: the editor may report earlier than that. */
    private boolean needsEngine() {
        return keyboard != null && profile.needsEngine(keyboard.mode());
    }

    /** Letters and digits may skip the engine unless one of its edits is still on the way. */
    private boolean typesDirectly() {
        return !needsEngine() && controller.isIdle() && activeToken != 0;
    }

    @Override public void onKana(String kana) { controller.kana(kana); }

    @Override public void onKanaModifier() { controller.modifyKana(); }

    @Override public void onRawText(String text) {
        if (typesDirectly()) typer.type(text); else controller.rawText(text);
    }

    @Override public void onBackspace(boolean japanese) {
        if (typesDirectly()) typer.backspace(); else controller.backspace(japanese);
    }

    @Override public void onDeleteRange(DeleteRange range) {
        if (typesDirectly()) onDeleteRange(activeToken, range); else controller.deleteRange(range);
    }

    @Override public void onSpace(boolean japanese) {
        if (typesDirectly()) typer.space(SystemClock.uptimeMillis());
        else controller.space(japanese);
    }

    @Override public void onCursorMove(int horizontal, int vertical) {
        if (typesDirectly()) onEditorCursorMove(activeToken, horizontal, vertical);
        else controller.moveCursor(horizontal, vertical);
    }

    @Override public void onEnter() {
        if (typesDirectly()) {
            typer.beforeEnter();
            onEditorAction(activeToken);
        } else {
            controller.enter();
        }
    }

    @Override public void onModeChanged(KeyboardMode mode) {
        controller.setJapanese(needsEngine());
        // Only a deliberate language choice in a prose field is remembered:
        // the number pad of a PIN field must not flip the next chat to kana.
        boolean languageKey = mode.isEnglishPanel() || mode.isFlickEntry();
        if (languageKey && profile.remembersLanguage()) {
            KeyboardPrefsRepository.setLastJapanese(preferences, mode.japanese);
        }
        refreshAutoCaps();
        typer.refresh();
    }

    @Override public void onShiftChanged() { typer.refresh(); }

    @Override public void onCandidate(int candidateId) {
        if (keyboard.mode().japanese) controller.selectCandidate(candidateId);
        else typer.pick(candidateId);
    }

    @Override public void onClipboardClear() { clipboard.clearHistory(); }

    @Override public void onAddWordRequested() {
        Intent intent = new Intent(this, UserDictionaryActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String reading = controller.composingReading();
        if (!reading.isEmpty()) intent.putExtra(UserDictionaryActivity.EXTRA_READING, reading);
        try {
            startActivity(intent);
        } catch (RuntimeException ignored) {
            // Never break typing when the activity cannot start.
        }
    }

    @Override public void onPrivateModeToggle() {
        // The field keeps the lock closed. Switching the setting behind it would show
        // nothing here and surprise the user in every other field.
        if (forcedPrivate) return;
        manualPrivate = !KeyboardPrefsRepository.isManualPrivate(preferences);
        KeyboardPrefsRepository.setManualPrivate(preferences, manualPrivate);
        clipboard.setPrivate(isPrivate());
        controller.setPrivateMode(isPrivate());
        typer.start(typerOptions());
        typer.refresh();
    }

    private boolean isPrivate() { return forcedPrivate || manualPrivate; }

    // ------------------------------------------------------- engine callbacks

    @Override public void onEdits(long token, Runnable edits) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        connection.beginBatchEdit();
        try {
            edits.run();
        } finally {
            connection.endBatchEdit();
        }
        // Only Latin keys that had to queue behind Japanese text end up here.
        if (!keyboard.mode().japanese) onTextChanged();
        typer.refresh();
    }

    @Override public void onComposing(long token, String text, int cursor) {
        InputConnection connection = connection(token);
        if (connection == null || text.isEmpty() && !composing.isActive()) return;
        int position = text.offsetByCodePoints(0, cursor);
        if (!composing.show(text, position)) return;
        keyboard.setComposing(composing.isActive());
        InputConnectionOps.setComposingText(connection, text, cursor);
        cache.composed(text, position);
    }

    @Override public void onCommit(long token, String text) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        connection.commitText(text, 1);
        cache.inserted(text);
        endComposing();
    }

    @Override public void onBackspace(long token) {
        InputConnection connection = connection(token);
        if (connection != null) cache.backspace(connection);
    }

    @Override public void onDeleteBefore(long token, int length) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        connection.deleteSurroundingText(length, 0);
        cache.deleted(length);
    }

    @Override public void onDeleteRange(long token, DeleteRange range) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        InputConnectionOps.deleteRange(connection, range);
        cache.drop();
    }

    @Override public void onFinishComposing(long token) {
        InputConnection connection = connection(token);
        if (connection == null || !composing.isActive()) return;
        connection.finishComposingText();
        endComposing();
    }

    private void endComposing() {
        composing.end();
        cache.finishedComposing();
        if (keyboard != null) keyboard.setComposing(false);
    }

    @Override public void onEditorAction(long token) {
        if (connection(token) == null) return;
        // Performs the editor's action (search/send/next...) unless the field
        // opts out, otherwise sends a newline.
        sendKeyChar('\n');
        cache.drop();
    }

    @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        if (profile.clampsCursorToText()) {
            InputConnectionOps.moveCursorWithinText(
                    connection, horizontal, vertical, profile.multiLine);
        } else {
            InputConnectionOps.sendCursorLeftRight(connection, horizontal);
            InputConnectionOps.sendCursorUpDown(connection, vertical);
        }
    }

    @Override public void onState(long token, ImeState next) {
        if (token != activeToken || activeToken == 0) return;
        state = next;
        applyState(next);
    }

    private void applyState(ImeState next) {
        if (keyboard == null) return;
        keyboard.setEngineState(next.available, next.privateMode);
        if (keyboard.mode().japanese) keyboard.setCandidates(next.candidates);
    }

    private InputConnection connection(long token) {
        return token == activeToken && activeToken != 0 ? getCurrentInputConnection() : null;
    }

    private void updateClipboardView() {
        if (keyboard != null) keyboard.setClipboardHistory(clipboard.history());
    }

    // ----------------------------------------------------------------- English

    private EnglishTyper.Options typerOptions() {
        EnglishTyper.Options options = new EnglishTyper.Options();
        options.suggestions = profile.allowsSuggestions()
                && KeyboardPrefsRepository.englishSuggestionsEnabled(preferences);
        options.autoCorrect = KeyboardPrefsRepository.autoCorrectEnabled(preferences);
        options.doubleSpacePeriod = profile.allowsDoubleSpacePeriod()
                && KeyboardPrefsRepository.doubleSpacePeriodEnabled(preferences, true);
        options.isPrivate = isPrivate();
        return options;
    }

    private void onEnglishSuggestions(WordContext context, EnglishPredictor.Result result) {
        typer.onSuggestions(context, result);
    }

    @Override public InputConnection connection() { return getCurrentInputConnection(); }

    @Override public boolean isLatinPanel() {
        return keyboard != null && !keyboard.mode().japanese && !keyboard.mode().clipboard;
    }

    @Override public boolean isShifted() { return keyboard != null && keyboard.mode().shifted; }

    @Override public void releaseShift() { if (keyboard != null) keyboard.releaseShift(); }

    @Override public void showSuggestions(List<ImeCandidate> suggestions) {
        if (keyboard != null && !keyboard.mode().japanese) keyboard.setCandidates(suggestions);
    }

    /** Enables shift at sentence starts on the English panel of prose fields. */
    @Override public void onTextChanged() { refreshAutoCaps(); }

    private void refreshAutoCaps() {
        if (keyboard == null || !keyboard.isEnglishPanel() || !profile.allowsAutoCaps()
                || !KeyboardPrefsRepository.autoCapsEnabled(preferences, false)) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        // Text the app does not show is not the start of a sentence.
        keyboard.setShiftForAutoCaps(cache.isKnown(connection)
                && EnglishTextRules.shouldAutoCapitalize(cache.before(connection)));
    }

    // -------------------------------------------------------------- appearance

    private void applyUserSettings() {
        if (keyboard == null) return;
        keyboard.setSettings(KeyboardPrefsRepository.loadSettings(preferences));
        int[] frame = {KeyboardPrefsRepository.loadWidth(this),
                KeyboardPrefsRepository.loadHeight(this, DEFAULT_HEIGHT_DP),
                KeyboardPrefsRepository.loadLeft(this),
                KeyboardPrefsRepository.loadBottomGap(this)};
        if (!Arrays.equals(frame, appliedFrame)) {
            appliedFrame = frame;
            keyboard.setKeyboardFrame(frame[0], frame[1], frame[2], frame[3]);
        }
        applyPalette();
    }

    /** The system can switch blur off at any time, for example to save power. */
    private void watchBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        WindowManager windows = getSystemService(WindowManager.class);
        blurAvailable = KeyboardPrefsRepository.isBlurEnabled(this);
        blurListener = enabled -> {
            blurAvailable = enabled;
            applyPalette();
        };
        windows.addCrossWindowBlurEnabledListener(getMainExecutor(), blurListener);
    }

    private void unwatchBlur() {
        if (blurListener == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        getSystemService(WindowManager.class).removeCrossWindowBlurEnabledListener(blurListener);
        blurListener = null;
    }

    private void applyPalette() {
        if (keyboard == null) return;
        GlassPalette next = KeyboardPrefsRepository.palette(this, preferences, blurAvailable);
        if (next.equals(palette)) return;
        palette = next;
        keyboard.setPalette(next);
        Window window = getWindow().getWindow();
        if (window == null) return;
        float density = getResources().getDisplayMetrics().density;
        window.setBackgroundDrawable(new GlassSheet(next, density));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setBackgroundBlurRadius(blurAvailable
                    ? Math.round(KeyboardTheme.BLUR_RADIUS_DP * density) : 0);
        }
        matchNavigationBar(window, next.night);
    }

    /** The sheet reaches under the navigation bar, whose buttons must stay visible on it. */
    @SuppressWarnings("deprecation")
    private static void matchNavigationBar(Window window, boolean night) {
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController insets = window.getInsetsController();
            int light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (insets != null) insets.setSystemBarsAppearance(night ? 0 : light, light);
        } else {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility();
            int light = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(night ? flags & ~light : flags | light);
        }
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        applyUserSettings(); // orientation has its own frame, day and night their own palette
    }
}
