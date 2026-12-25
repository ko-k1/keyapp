package dev.kxki.keyapp.english;

import android.view.inputmethod.InputConnection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.kxki.keyapp.ime.EditorTextCache;
import dev.kxki.keyapp.ime.ImeCandidate;

/**
 * Direct typing: letters go straight to the editor, without the conversion
 * engine, while suggestions follow in the background.
 *
 * <p>Owns everything that depends on the word being typed: picking a
 * suggestion, the space that comes with it, optional auto-correction and its
 * undo, double-space periods and learning. Main thread only.
 */
public final class EnglishTyper {
    /** What the typer needs from the keyboard service. */
    public interface Host {
        /** Current editor, or null when there is none. */
        InputConnection connection();
        /** A panel that types Latin text is visible, so English words make sense. */
        boolean isLatinPanel();
        /** The next letter would be typed in upper case. */
        boolean isShifted();
        /** The capital was used, as after a typed letter; caps lock stays. */
        void releaseShift();
        void showSuggestions(List<ImeCandidate> suggestions);
        /** Text before the cursor changed; shift may need an update. */
        void onTextChanged();
    }

    /** Field- and user-dependent behavior, fixed until the next {@link #start}. */
    public static final class Options {
        public boolean suggestions;
        public boolean autoCorrect;
        public boolean doubleSpacePeriod;
        /** Private mode or a sensitive field: nothing is learned or recalled. */
        public boolean isPrivate;
    }

    private static final long NEVER = Long.MIN_VALUE;
    private static final int LITERAL_ID = 1000;
    /** Punctuation that belongs to the word before it. */
    private static final String ATTACHING = ".,!?;:)]}%\u2026";

    private final Host host;
    private final EditorTextCache cache;
    private final EnglishSuggester suggester;
    private Options options = new Options();

    private WordContext shownFor = WordContext.NONE;
    private EnglishPredictor.Result shown = EnglishPredictor.Result.EMPTY;
    /** The space before the cursor came with a picked word. */
    private boolean spaceIsOurs;
    /**
     * The cursor was placed inside a word, where replacing its start would be wrong.
     * Null until somebody needs to know, because that is a question to the app.
     */
    private Boolean insideWord;
    /** The word before the cursor was learned when it was picked or ended; once is enough. */
    private boolean wordLearned;
    private long lastSpaceMs = NEVER;
    /** What a correction replaced and wrote, while backspace can still undo it. */
    private String correctedFrom;
    private String correctedTo;

    public EnglishTyper(Host host, EditorTextCache cache, EnglishSuggester suggester) {
        this.host = host;
        this.cache = cache;
        this.suggester = suggester;
    }

    public void start(Options options) {
        this.options = options;
        forgetPlace();
        clear();
        if (options.suggestions) suggester.warmUp();
    }

    /** Learned words must not outlive the process. */
    public void save() { suggester.save(); }

    public void close() { suggester.close(); }

    // -------------------------------------------------------------------- keys

    /** Commits typed or pasted text. */
    public void type(String text) {
        InputConnection connection = host.connection();
        if (connection == null || text.isEmpty()) return;
        boolean letter = text.length() == 1 && endsInWord(text);
        boolean swallowSpace = spaceIsOurs && text.length() == 1
                && ATTACHING.indexOf(text.charAt(0)) >= 0;
        forgetTransientState();
        connection.beginBatchEdit();
        try {
            if (swallowSpace) delete(connection, 1);
            if (letter || !correct(connection, text)) {
                if (endsWord(text.charAt(0))) finishWord(connection);
                commit(connection, text);
            }
        } finally {
            connection.endBatchEdit();
        }
        if (!letter) insideWord = false;
        changed();
    }

    public void space(long nowMs) {
        InputConnection connection = host.connection();
        if (connection == null) return;
        if (spaceIsOurs) {
            // Pressing space after picking a word is a habit, not a second space.
            forgetTransientState();
            lastSpaceMs = nowMs;
            return;
        }
        boolean period = options.doubleSpacePeriod
                && EnglishTextRules.isDoubleSpace(nowMs, lastSpaceMs, cache.before(connection));
        forgetTransientState();
        connection.beginBatchEdit();
        try {
            if (period) {
                delete(connection, 1);
                commit(connection, ". ");
            } else if (!correct(connection, " ")) {
                finishWord(connection);
                commit(connection, " ");
            }
        } finally {
            connection.endBatchEdit();
        }
        if (!period) lastSpaceMs = nowMs;
        insideWord = false;
        changed();
    }

    public void backspace() {
        InputConnection connection = host.connection();
        if (connection == null) return;
        String from = correctedFrom;
        String to = correctedTo;
        forgetTransientState();
        connection.beginBatchEdit();
        try {
            if (from != null && endsWith(cache.before(connection), to)) {
                String separator = to.substring(to.length() - 1);
                delete(connection, to.length());
                commit(connection, from + separator);
                if (!options.isPrivate) suggester.trust(from);
            } else {
                if (wordLearned && endsInWord(cache.before(connection))) wordLearned = false;
                cache.backspace(connection);
            }
        } finally {
            connection.endBatchEdit();
        }
        changed();
    }

    /** Before the editor's own action (send, search, newline): the word is complete. */
    public void beforeEnter() {
        InputConnection connection = host.connection();
        if (connection != null) finishWord(connection);
        forgetTransientState();
        insideWord = false;
    }

    /** Replaces the word being typed with a suggestion and adds a space. */
    public void pick(int id) {
        InputConnection connection = host.connection();
        String typed = shownFor.typed;
        String word = id == LITERAL_ID ? typed
                : id >= 0 && id < shown.predictions.size() ? shown.predictions.get(id).word : null;
        if (connection == null || word == null || word.isEmpty()) return;
        WordContext now = WordContext.before(cache.before(connection));
        if (now.typed == null || !editorEndsWith(connection, now.typed)) {
            cache.drop(); // the app changed its text behind our back
            refresh();
            return;
        }
        forgetTransientState();
        connection.beginBatchEdit();
        try {
            boolean spaceFollows = startsWithSpace(connection);
            delete(connection, now.typed.length());
            commit(connection, spaceFollows ? word : word + " ");
            spaceIsOurs = !spaceFollows;
        } finally {
            connection.endBatchEdit();
        }
        if (!options.isPrivate) {
            if (id == LITERAL_ID) suggester.trust(word); else suggester.learn(now.newer, word);
            wordLearned = true;
        }
        host.releaseShift();
        changed();
    }

    // --------------------------------------------------------------- the editor

    /** Text or cursor changed in a way this class did not cause. */
    public void onEditorMoved() {
        forgetPlace();
        refresh();
    }

    private void forgetPlace() {
        forgetTransientState();
        insideWord = null;
        wordLearned = false;
    }

    private boolean isInsideWord(InputConnection connection) {
        if (insideWord == null) {
            CharSequence after = connection.getTextAfterCursor(1, 0);
            insideWord = after != null && after.length() > 0
                    && WordContext.isWordLetter(after.charAt(0));
        }
        return insideWord;
    }

    /** Recomputes suggestions, for example after shift was pressed. */
    public void refresh() {
        InputConnection connection = host.connection();
        if (!options.suggestions || !host.isLatinPanel() || cache.hasSelection()
                || connection == null || isInsideWord(connection) || !cache.isKnown(connection)) {
            clear();
            return;
        }
        WordContext context = WordContext.before(cache.before(connection));
        if (context.typed == null) {
            clear();
            return;
        }
        suggester.request(context, host.isShifted(), !options.isPrivate);
    }

    /** Answers a request made by {@link #refresh}. */
    public void onSuggestions(WordContext context, EnglishPredictor.Result result) {
        shownFor = context;
        shown = result;
        host.showSuggestions(candidates(context, result, options.autoCorrect));
    }

    /**
     * Slots of the suggestion bar. With auto-correction on, a pending
     * correction is highlighted and the typed text stands in front of it, so
     * one tap keeps the original.
     */
    static List<ImeCandidate> candidates(
            WordContext context, EnglishPredictor.Result result, boolean autoCorrect) {
        List<ImeCandidate> out = new ArrayList<>(EnglishSuggester.SHOWN);
        boolean pending = autoCorrect && result.correction != null;
        if (pending) {
            out.add(new ImeCandidate(LITERAL_ID, "\u201c" + context.typed + "\u201d", "", false));
        }
        for (int i = 0; i < result.predictions.size() && out.size() < EnglishSuggester.SHOWN; i++) {
            out.add(new ImeCandidate(i, result.predictions.get(i).word, "", pending && i == 0));
        }
        // The best one belongs in the middle, where the eye and either thumb are.
        if (!pending && out.size() == EnglishSuggester.SHOWN) Collections.swap(out, 0, 1);
        return out;
    }

    // ----------------------------------------------------------------- helpers

    private void changed() {
        host.onTextChanged();
        refresh();
    }

    private void clear() {
        suggester.cancel();
        shownFor = WordContext.NONE;
        shown = EnglishPredictor.Result.EMPTY;
        host.showSuggestions(Collections.emptyList());
    }

    private void forgetTransientState() {
        spaceIsOurs = false;
        lastSpaceMs = NEVER;
        correctedFrom = null;
        correctedTo = null;
    }

    /** Replaces the finished word when it is almost certainly a typo. */
    private boolean correct(InputConnection connection, String separator) {
        if (!options.autoCorrect || shown.correction == null) return false;
        if (isInsideWord(connection)) return false;
        if (!separator.equals(" ") && ATTACHING.indexOf(separator) < 0) return false;
        CharSequence before = cache.before(connection);
        String typed = shownFor.typed;
        if (!typed.equals(WordContext.before(before).typed)) return false; // answer is outdated
        String correction = shown.correction;
        delete(connection, typed.length());
        commit(connection, correction + separator);
        correctedFrom = typed;
        correctedTo = correction + separator;
        if (!options.isPrivate) {
            suggester.learn(shownFor.newer, correction);
            wordLearned = true;
        }
        return true;
    }

    /** A separator is about to follow the word before the cursor. */
    private void finishWord(InputConnection connection) {
        if (options.isPrivate || !options.suggestions || wordLearned) return;
        if (cache.hasSelection()) return; // the word may reach into what is replaced
        if (isInsideWord(connection)) return;
        WordContext context = WordContext.before(cache.before(connection));
        if (context.typed == null || context.typed.isEmpty()) return;
        suggester.learn(context.newer, context.typed);
        wordLearned = true;
    }

    private void commit(InputConnection connection, String text) {
        connection.commitText(text, 1);
        cache.inserted(text);
        if (endsInWord(text)) wordLearned = false; // a new word, or a longer one
    }

    private void delete(InputConnection connection, int count) {
        if (count <= 0) return;
        connection.deleteSurroundingText(count, 0);
        cache.deleted(count);
    }

    /** Digits and signs may be part of a code or an address, which is not a word. */
    private static boolean endsWord(char value) {
        return Character.isWhitespace(value) || ATTACHING.indexOf(value) >= 0;
    }

    private static boolean endsInWord(CharSequence text) {
        if (text.length() == 0) return false;
        char last = text.charAt(text.length() - 1);
        return WordContext.isWordLetter(last) || WordContext.isApostrophe(last);
    }

    private static boolean endsWith(CharSequence text, String end) {
        int start = text.length() - end.length();
        return start >= 0 && text.subSequence(start, text.length()).toString().equals(end);
    }

    private static boolean editorEndsWith(InputConnection connection, String word) {
        if (word.isEmpty()) return true;
        CharSequence actual = connection.getTextBeforeCursor(word.length(), 0);
        return actual != null && actual.toString().equals(word);
    }

    private static boolean startsWithSpace(InputConnection connection) {
        CharSequence after = connection.getTextAfterCursor(1, 0);
        return after != null && after.length() > 0 && Character.isWhitespace(after.charAt(0));
    }
}
