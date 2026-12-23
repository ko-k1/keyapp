package dev.kxki.keyapp.keyboard;

/**
 * Immutable keyboard panel state: which panel is visible plus shift.
 *
 * <p>This is the single source of truth the view renders from and the only
 * place panel-switch keys are interpreted, so mode transitions stay explicit
 * and unit-testable instead of being scattered boolean assignments.
 */
public final class KeyboardMode {
    public final boolean japanese;
    public final boolean symbols;
    public final boolean numberMode;
    public final boolean clipboard;
    public final boolean shifted;
    public final boolean shiftLocked;

    public KeyboardMode(boolean japanese, boolean symbols, boolean numberMode,
            boolean clipboard, boolean shifted, boolean shiftLocked) {
        this.japanese = japanese;
        this.symbols = symbols;
        this.numberMode = numberMode;
        this.clipboard = clipboard;
        this.shifted = shifted || shiftLocked;
        this.shiftLocked = shiftLocked;
    }

    public static KeyboardMode initial() {
        return english();
    }

    public static KeyboardMode english() {
        return new KeyboardMode(false, false, false, false, false, false);
    }

    public static KeyboardMode japaneseKana() {
        return new KeyboardMode(true, false, false, false, false, false);
    }

    public static KeyboardMode japaneseNumbers() {
        return new KeyboardMode(true, false, true, false, false, false);
    }

    public static KeyboardMode symbolPanel() {
        return new KeyboardMode(false, true, false, false, false, false);
    }

    /** 12-key flick entry is active (Japanese kana panel, not symbols/numbers). */
    public boolean isFlickEntry() {
        return japanese && !symbols && !numberMode && !clipboard;
    }

    /** A Japanese 12-key panel is visible: kana or numbers. */
    public boolean isTwelveKey() {
        return japanese && !symbols && !clipboard;
    }

    /** Raw English QWERTY: auto-caps and letter long-press apply here only. */
    public boolean isEnglishPanel() {
        return !japanese && !symbols && !numberMode && !clipboard;
    }

    /** Backspace flick ranges apply on the Japanese panels (kana and numbers). */
    public boolean isBackspaceFlickEnabled() {
        return isTwelveKey();
    }

    /** Space converts (instead of inserting a space) only on Japanese panels. */
    public boolean isConversionSpace() {
        return japanese && !symbols;
    }

    /** Single characters on this panel commit directly instead of composing kana. */
    public boolean commitsRawCharacters() {
        return !japanese || symbols || numberMode;
    }

    public KeyboardMode withJapanese(boolean enabled) {
        return new KeyboardMode(enabled, symbols, numberMode, clipboard, shifted, shiftLocked);
    }

    public KeyboardMode withSymbols(boolean enabled) {
        return new KeyboardMode(japanese, enabled, numberMode, clipboard, shifted, shiftLocked);
    }

    public KeyboardMode withNumberMode(boolean enabled) {
        return new KeyboardMode(japanese, symbols, enabled, clipboard, shifted, shiftLocked);
    }

    public KeyboardMode withClipboard(boolean enabled) {
        return new KeyboardMode(japanese, symbols, numberMode, enabled, shifted, shiftLocked);
    }

    public KeyboardMode withShift(boolean shifted, boolean locked) {
        return new KeyboardMode(japanese, symbols, numberMode, clipboard, shifted, locked);
    }

    public KeyboardMode toggledShift() {
        if (shiftLocked) return withShift(false, false);
        return withShift(!shifted, false);
    }

    /** Releases a one-shot shift after a character; caps lock stays. */
    public KeyboardMode afterCharacter() {
        return shifted && !shiftLocked ? withShift(false, false) : this;
    }

    public KeyboardMode resetForInput() {
        return initial();
    }

    /** Whether {@code value} is a panel-switch key handled by {@link #onPanelKey}. */
    public static boolean isPanelKey(String value) {
        switch (value) {
            case "#sym":
            case "#num":
            case "#abc":
            case "#en":
            case "#jp":
            case "#clip":
                return true;
            default:
                return false;
        }
    }

    /**
     * Applies a panel-switch key. Entering a panel always clears shift: a
     * one-shot (auto-caps) shift must not open the second symbols page.
     */
    public KeyboardMode onPanelKey(String value) {
        switch (value) {
            case "#sym": return symbolPanel();
            case "#num": return japaneseNumbers();
            case "#abc":
            case "#en": return english();
            case "#jp": return japaneseKana();
            case "#clip": return withClipboard(!clipboard).withShift(false, false);
            default: return this;
        }
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof KeyboardMode)) return false;
        KeyboardMode that = (KeyboardMode) other;
        return japanese == that.japanese && symbols == that.symbols
                && numberMode == that.numberMode && clipboard == that.clipboard
                && shifted == that.shifted && shiftLocked == that.shiftLocked;
    }

    @Override public int hashCode() {
        int result = japanese ? 1 : 0;
        result = 31 * result + (symbols ? 1 : 0);
        result = 31 * result + (numberMode ? 1 : 0);
        result = 31 * result + (clipboard ? 1 : 0);
        result = 31 * result + (shifted ? 1 : 0);
        result = 31 * result + (shiftLocked ? 1 : 0);
        return result;
    }

    @Override public String toString() {
        return "KeyboardMode{japanese=" + japanese + ", symbols=" + symbols
                + ", numberMode=" + numberMode + ", clipboard=" + clipboard
                + ", shifted=" + shifted + ", shiftLocked=" + shiftLocked + '}';
    }
}
