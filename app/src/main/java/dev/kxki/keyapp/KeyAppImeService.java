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
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeState;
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
 * {@link EnglishTyper} straight into the editor. What is composed there, and
 * when that ends, is up to {@link EditorSession}.
 *
 * <p>Not final only because tests put their own editor behind it.
 */
public class KeyAppImeService extends InputMethodService
        implements KeyboardView.OnKeyboardAction, EditorSession.Host, EnglishTyper.Host {
    private static final int DEFAULT_HEIGHT_DP = 300;

    private EditorSession session;
    /** The engine of {@link #session}. */
    private TextEngine controller;
    private EnglishTyper typer;
    private KeyboardView keyboard;
    private ClipboardCaptureController clipboard;
    private SharedPreferences preferences;
    /** Of the field the keyboard was shown for last. */
    private EditorProfile profile = EditorProfile.plainText();
    private boolean forcedPrivate;
    private boolean manualPrivate;

    private boolean blurAvailable;
    private Consumer<Boolean> blurListener;
    private GlassPalette palette;
    private int[] appliedFrame;

    // --------------------------------------------------------------- lifecycle

    @Override public void onCreate() {
        super.onCreate();
        preferences = KeyboardPrefsRepository.prefs(this);
        session = new EditorSession(this, listener -> TextEngineFactory.create(this, listener));
        controller = session.engine();
        typer = new EnglishTyper(this, session.text(),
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
        if (session.engineState() != null) onEngineState(session.engineState());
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
        forcedPrivate = PrivacyPolicy.isSensitive(attribute);
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(isPrivate());
        // Not this.profile: that one is only replaced once the keyboard shows.
        session.start(attribute, profileOf(attribute), isPrivate());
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
        session.finish();
        typer.save();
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

    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart,
            int newSelEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                candidatesStart, candidatesEnd);
        boolean moved = session.onSelectionChanged(
                newSelStart, newSelEnd, candidatesStart, candidatesEnd, needsEngine());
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
        return !needsEngine() && session.takesDirectEdits();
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
        if (typesDirectly()) session.deleteRange(range); else controller.deleteRange(range);
    }

    @Override public void onSpace(boolean japanese) {
        if (typesDirectly()) typer.space(SystemClock.uptimeMillis());
        else controller.space(japanese);
    }

    @Override public void onCursorMove(int horizontal, int vertical) {
        if (typesDirectly()) session.moveCursor(horizontal, vertical);
        else controller.moveCursor(horizontal, vertical);
    }

    @Override public void onEnter() {
        if (typesDirectly()) {
            typer.beforeEnter();
            session.performAction();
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

    // ------------------------------------------------------- the editor session

    @Override public InputConnection connection() { return getCurrentInputConnection(); }

    /** The editor's action (search/send/next...) unless the field opts out, otherwise a newline. */
    @Override public void performEditorAction() { sendKeyChar('\n'); }

    @Override public void onComposingChanged(boolean composing) {
        if (keyboard != null) keyboard.setComposing(composing);
    }

    @Override public void onEngineEdits() {
        // Only Latin keys that had to queue behind Japanese text end up here.
        if (!keyboard.mode().japanese) onTextChanged();
        typer.refresh();
    }

    @Override public void onEngineState(ImeState state) {
        if (keyboard == null) return;
        keyboard.setEngineState(state.available, state.privateMode);
        if (keyboard.mode().japanese) keyboard.setCandidates(state.candidates);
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
        keyboard.setShiftForAutoCaps(session.text().isKnown(connection)
                && EnglishTextRules.shouldAutoCapitalize(session.text().before(connection)));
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
