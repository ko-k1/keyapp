package dev.kxki.keyapp.ime;

import dev.kxki.keyapp.keyboard.DeleteRange;

/**
 * Engine behind the IME service.
 *
 * <p>{@code JapaneseImeController} is the shipped Mozc-backed implementation. New
 * languages or backends (direct-commit Latin, voice, predictions) implement this
 * interface and are constructed via {@link TextEngineFactory}, so the service never
 * hardcodes a single controller again.
 */
public interface TextEngine extends AutoCloseable {
    long begin(boolean isPrivate);

    void setJapanese(boolean enabled);

    void setPrivateMode(boolean enabled);

    void kana(String kana);

    void modifyKana();

    void backspace(boolean inJapaneseMode);

    void moveCursor(int horizontal, int vertical);

    /**
     * The user tapped inside the composing text, {@code position} code points
     * from its start; the engine's cursor has to follow the editor's.
     */
    void placeCursor(int position);

    void deleteRange(DeleteRange range);

    void space(boolean inJapaneseMode);

    void selectCandidate(int candidateId);

    void rawText(String text);

    void enter();

    void finish();

    void abandon();

    /**
     * Drops the composition without touching the editor: the user moved the
     * cursor out of it, so the editor already owns that text. Returns the new
     * token; callbacks still queued under the old one are discarded.
     */
    long resetComposition();

    /**
     * True when no edit is on its way to the editor, so the caller may edit it
     * directly without overtaking an earlier key.
     */
    boolean isIdle();

    /** Current kana composition reading, or empty when not composing Japanese. */
    String composingReading();

    /**
     * Registers a user-dictionary word. Returns false when invalid, duplicate,
     * full, or in private mode.
     */
    boolean addUserWord(String reading, String word);

    @Override void close();
}
