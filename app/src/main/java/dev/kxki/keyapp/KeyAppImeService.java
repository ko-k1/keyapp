package dev.kxki.keyapp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import dev.kxki.keyapp.clipboard.ClipboardCaptureController;
import dev.kxki.keyapp.english.EnglishTextRules;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.InputConnectionOps;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.ime.TextEngineFactory;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.keyboard.EditorProfile;
import dev.kxki.keyapp.keyboard.KeyboardMode;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.privacy.PrivacyPolicy;

public final class KeyAppImeService extends InputMethodService
        implements KeyboardView.OnKeyboardAction, ImeListener {
    private static final int DEFAULT_HEIGHT_DP = 300;

    private TextEngine controller;
    private KeyboardView keyboard;
    private ClipboardCaptureController clipboard;
    private SharedPreferences preferences;
    private ImeState state;
    private long activeToken;
    private boolean forcedPrivate;
    private boolean manualPrivate;
    private long lastSpaceMs = Long.MIN_VALUE;
    private EditorProfile profile = EditorProfile.plainText();
    /**
     * Main-thread mirror of "the editor holds our composing region". Lets
     * onUpdateSelection tell a user tap outside the composition apart from
     * the cursor moves our own edits cause.
     */
    private boolean composingActive;

    @Override public void onCreate() {
        super.onCreate();
        preferences = KeyboardPrefsRepository.prefs(this);
        controller = TextEngineFactory.create(this, this);
        clipboard = new ClipboardCaptureController(this);
        clipboard.setOnChanged(this::updateClipboardView);
        clipboard.start();
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(manualPrivate);
    }

    @Override public View onCreateInputView() {
        keyboard = new KeyboardView(this);
        keyboard.setAction(this);
        keyboard.setClipboardHistory(clipboard.history());
        keyboard.setSettings(KeyboardPrefsRepository.loadSettings(preferences));
        loadKeyboardSize();
        if (state != null) applyState(state);
        Window window = getWindow().getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.getDecorView().setBackgroundColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(30);
        }
        return keyboard;
    }

    /**
     * The landscape extract (fullscreen) UI would cover the app and squeeze
     * the keyboard; KeyApp always types into the app's own field. Landscape
     * is where split mode is most useful, so it needs the full width.
     */
    @Override public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        if (keyboard != null) {
            keyboard.setSettings(KeyboardPrefsRepository.loadSettings(preferences));
            loadKeyboardSize();
        }
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(forcedPrivate || manualPrivate);
        clipboard.capture();
    }

    @Override public void onStartInput(EditorInfo attribute, boolean restarting) {
        super.onStartInput(attribute, restarting);
        forcedPrivate = PrivacyPolicy.isSensitive(attribute);
        manualPrivate = KeyboardPrefsRepository.isManualPrivate(preferences);
        clipboard.setPrivate(forcedPrivate || manualPrivate);
        activeToken = controller.begin(forcedPrivate || manualPrivate);
        composingActive = false;
        lastSpaceMs = Long.MIN_VALUE;
        clipboard.capture();
    }

    @Override public void onStartInputView(EditorInfo attribute, boolean restarting) {
        super.onStartInputView(attribute, restarting);
        EditorProfile next = attribute == null
                ? EditorProfile.plainText()
                : EditorProfile.from(attribute.inputType, attribute.imeOptions);
        boolean sameField = restarting && next.kind == profile.kind;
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
        controller.setJapanese(keyboard.mode().japanese);
        refreshAutoCaps();
    }

    @Override public void onFinishInput() {
        InputConnection connection = getCurrentInputConnection();
        if (connection != null) connection.finishComposingText();
        controller.abandon();
        activeToken = 0;
        state = null;
        composingActive = false;
        lastSpaceMs = Long.MIN_VALUE;
        super.onFinishInput();
    }

    @Override public void onWindowHidden() {
        controller.finish();
        super.onWindowHidden();
    }

    @Override public void onDestroy() {
        clipboard.stop();
        controller.close();
        super.onDestroy();
    }

    /**
     * When the user taps outside the composing text the editor commits it
     * where it is; the engine must forget it, or the next kana would be
     * composed together with stale text at the new cursor.
     */
    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart,
            int newSelEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                candidatesStart, candidatesEnd);
        if (composingActive && candidatesStart >= 0
                && (newSelStart < candidatesStart || newSelEnd > candidatesEnd)) {
            InputConnection connection = getCurrentInputConnection();
            if (connection != null) connection.finishComposingText();
            composingActive = false;
            activeToken = controller.resetComposition();
        }
        // lastSpaceMs is deliberately kept: our own space commit reports a
        // selection change too, and double-space must survive it.
        if (newSelStart != oldSelStart || newSelEnd != oldSelEnd) refreshAutoCaps();
    }

    // ------------------------------------------------------ keyboard actions

    @Override public void onKana(String kana) {
        lastSpaceMs = Long.MIN_VALUE;
        controller.kana(kana);
    }

    @Override public void onKanaModifier() { controller.modifyKana(); }

    @Override public void onBackspace(boolean japanese) {
        lastSpaceMs = Long.MIN_VALUE;
        controller.backspace(japanese);
    }

    @Override public void onDeleteRange(DeleteRange range) {
        lastSpaceMs = Long.MIN_VALUE;
        controller.deleteRange(range);
    }

    @Override public void onSpace(boolean japanese) {
        if (!japanese && tryDoubleSpacePeriod()) return;
        lastSpaceMs = japanese ? Long.MIN_VALUE : SystemClock.uptimeMillis();
        controller.space(japanese);
    }

    @Override public void onCursorMove(int horizontal, int vertical) {
        controller.moveCursor(horizontal, vertical);
    }

    @Override public void onEnter() {
        lastSpaceMs = Long.MIN_VALUE;
        controller.enter();
    }

    @Override public void onRawText(String text) {
        lastSpaceMs = Long.MIN_VALUE;
        controller.rawText(text);
    }

    @Override public void onModeChanged(KeyboardMode mode) {
        controller.setJapanese(mode.japanese);
        // Only a deliberate language choice in a prose field is remembered:
        // the number pad of a PIN field must not flip the next chat to kana.
        boolean languageKey = mode.isEnglishPanel() || mode.isFlickEntry();
        if (languageKey && profile.remembersLanguage()) {
            KeyboardPrefsRepository.setLastJapanese(preferences, mode.japanese);
        }
        lastSpaceMs = Long.MIN_VALUE;
        refreshAutoCaps();
    }

    @Override public void onCandidate(int candidateId) { controller.selectCandidate(candidateId); }

    @Override public void onClipboardClear() {
        clipboard.clearHistory();
    }

    @Override public void onAddWordRequested() {
        String reading;
        try {
            reading = controller.composingReading();
        } catch (RuntimeException ignored) {
            reading = "";
        }
        Intent intent = new Intent(this, UserDictionaryActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (reading != null && !reading.isEmpty()) {
            intent.putExtra(UserDictionaryActivity.EXTRA_READING, reading);
        }
        try {
            startActivity(intent);
        } catch (RuntimeException ignored) {
            // Never break typing when the activity cannot start.
        }
    }

    @Override public void onPrivateModeToggle() {
        boolean manual = !KeyboardPrefsRepository.isManualPrivate(preferences);
        KeyboardPrefsRepository.setManualPrivate(preferences, manual);
        manualPrivate = manual;
        clipboard.setPrivate(forcedPrivate || manual);
        controller.setPrivateMode(forcedPrivate || manual);
    }

    // ------------------------------------------------------- engine callbacks

    @Override public void onComposing(long token, String text, int cursor) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        composingActive = !text.isEmpty();
        InputConnectionOps.setComposingText(connection, text, cursor);
    }

    @Override public void onCommit(long token, String text) {
        InputConnection connection = connection(token);
        if (connection != null) connection.commitText(text, 1);
        composingActive = false;
        refreshAutoCaps();
    }

    @Override public void onDeleteBefore(long token, int length) {
        InputConnection connection = connection(token);
        if (connection != null) connection.deleteSurroundingText(length, 0);
        refreshAutoCaps();
    }

    @Override public void onDeleteRange(long token, DeleteRange range) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        InputConnectionOps.deleteRange(connection, range);
        refreshAutoCaps();
    }

    @Override public void onFinishComposing(long token) {
        InputConnection connection = connection(token);
        if (connection != null) connection.finishComposingText();
        composingActive = false;
    }

    @Override public void onEditorAction(long token) {
        if (connection(token) == null) return;
        // Performs the editor's action (search/send/next...) unless the field
        // opts out, otherwise sends a newline.
        sendKeyChar('\n');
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
        if (keyboard != null) keyboard.setImeState(next.candidates, next.available, next.privateMode);
    }

    private InputConnection connection(long token) {
        return token == activeToken && activeToken != 0 ? getCurrentInputConnection() : null;
    }

    private void updateClipboardView() {
        if (keyboard != null) keyboard.setClipboardHistory(clipboard.history());
    }

    // ----------------------------------------------------- English helpers

    /** Converts a fast second space into ". " on the English panel. */
    private boolean tryDoubleSpacePeriod() {
        if (!profile.allowsDoubleSpacePeriod()
                || !KeyboardPrefsRepository.doubleSpacePeriodEnabled(preferences, true)) {
            return false;
        }
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || activeToken == 0) return false;
        CharSequence before;
        try {
            before = connection.getTextBeforeCursor(2, 0);
        } catch (RuntimeException ignored) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        if (!EnglishTextRules.isDoubleSpace(now, lastSpaceMs, before)) return false;
        boolean began = false;
        try {
            began = connection.beginBatchEdit();
            connection.deleteSurroundingText(1, 0);
            connection.commitText(". ", 1);
        } catch (RuntimeException ignored) {
            return false;
        } finally {
            if (began) {
                try {
                    connection.endBatchEdit();
                } catch (RuntimeException ignored) {
                    // Batch bookkeeping must never break typing.
                }
            }
        }
        lastSpaceMs = Long.MIN_VALUE;
        refreshAutoCaps();
        return true;
    }

    /** Enables shift at sentence starts on the English panel of prose fields. */
    private void refreshAutoCaps() {
        if (keyboard == null || !keyboard.isEnglishPanel()) return;
        if (!profile.allowsAutoCaps()
                || !KeyboardPrefsRepository.autoCapsEnabled(preferences, false)) {
            return;
        }
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        CharSequence before;
        try {
            before = connection.getTextBeforeCursor(EnglishTextRules.AUTO_CAPS_LOOKBACK, 0);
        } catch (RuntimeException ignored) {
            return;
        }
        if (before == null) return;
        keyboard.setShiftForAutoCaps(EnglishTextRules.shouldAutoCapitalize(before));
    }

    private void loadKeyboardSize() {
        if (keyboard == null) return;
        keyboard.setKeyboardFrame(
                KeyboardPrefsRepository.loadWidth(this),
                KeyboardPrefsRepository.loadHeight(this, DEFAULT_HEIGHT_DP),
                KeyboardPrefsRepository.loadLeft(this),
                KeyboardPrefsRepository.loadBottomGap(this));
    }
}
