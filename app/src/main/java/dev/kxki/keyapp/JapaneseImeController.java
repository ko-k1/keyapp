package dev.kxki.keyapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import dev.kxki.keyapp.ime.CandidateReader;
import dev.kxki.keyapp.ime.Composition;
import dev.kxki.keyapp.ime.EditBatch;
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.ime.SessionManager;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.kana.KanaTable;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.rerank.MitsumeRanker;
import dev.kxki.keyapp.rerank.Phrase;
import dev.kxki.keyapp.rerank.SentenceRanker;
import dev.kxki.keyapp.userdict.SharedPreferencesUserDictionary;
import dev.kxki.keyapp.userdict.UserDictionaryEntry;
import dev.kxki.keyapp.userdict.UserDictionaryProvider;

/**
 * Turns keys into Mozc commands and Mozc's output into edits.
 *
 * <p>Every public call queues one step on the engine thread. The step works on
 * {@link Composition} and collects its edits in an {@link EditBatch}, which is
 * delivered on the main thread unless a newer editor (token) took over.
 *
 * <p>Text is never lost to an engine failure: keys are applied to the reading
 * first, a recreated session gets the full reading back, and without any
 * session the composition continues as plain kana.
 */
public final class JapaneseImeController implements TextEngine {
    /**
     * Ids from here down are locally injected user-dictionary candidates.
     * Mozc has negative ids too, small ones, for transliterations like ｶﾝｼﾞ.
     */
    static final int USER_DICT_ID_BASE = -1000000;
    static final int MAX_USER_CANDIDATES = 3;
    static final String USER_DICT_LABEL = "辞書";
    /** Id of a sentence the ranker put together that Mozc does not offer as a whole. */
    static final int RANKED_ID = USER_DICT_ID_BASE + 1;
    /** After this long the list may be in use; it does not change under a finger. */
    private static final long LATEST_RANKING_NANOS = 200_000_000L;
    /** What is remembered of the text in front, in UTF-16 units. */
    private static final int MAX_CONTEXT = 80;

    private final SessionManager sessions;
    private final ImeListener listener;
    private final Executor serial;
    private final Executor callbacks;
    private final ExecutorService ownedExecutor;
    private final UserDictionaryProvider userDictionary;
    private final SentenceRanker ranker;
    /** Identifies the editor and composition; edits of older ones are dropped. */
    private final AtomicLong currentToken = new AtomicLong();
    /** Steps whose edits have not reached the editor yet. */
    private final AtomicInteger undelivered = new AtomicInteger();
    /** Steps that have not started yet. */
    private final AtomicInteger waiting = new AtomicInteger();

    /** Caller's thread: the last {@link #setJapanese} of this editor. */
    private boolean wantsJapanese;

    private volatile boolean privateMode;
    /** Reading after the last step, for other threads. */
    private volatile String publishedReading = "";

    // Accessed only by serial.
    private final Composition composition = new Composition();
    private List<ImeCandidate> candidates = Collections.emptyList();
    private List<ImeCandidate> userCandidates = Collections.emptyList();
    private boolean japanese;
    private EditBatch batch;
    private boolean stateChanged;
    private long stepToken;
    /** How many of {@link #candidates}, from the first, come from the user. */
    private int userLead;
    /** The reading the ranker was asked about last, and when it was first shown. */
    private String rankedReading = "";
    private long readingShownAt;
    /** The ranker's answer when it differs from Mozc's choice, otherwise null. */
    private Ranking ranking;
    /** What KeyApp itself has just written in front of the composition. */
    private final StringBuilder context = new StringBuilder();

    /** A better choice of phrases for one reading. */
    private static final class Ranking {
        final String reading;
        final List<Phrase> phrases;
        final int[] choice;
        final String mozcs;
        final String text;

        Ranking(String reading, List<Phrase> phrases, int[] choice) {
            this.reading = reading;
            this.phrases = phrases;
            this.choice = choice;
            this.mozcs = Phrase.text(phrases, null);
            this.text = Phrase.text(phrases, choice);
        }
    }

    public JapaneseImeController(Context context, ImeListener listener) {
        this.sessions = new SessionManager(new MozcEngine(context));
        this.listener = listener;
        this.userDictionary = new SharedPreferencesUserDictionary(context);
        SharedPreferences preferences = KeyboardPrefsRepository.prefs(context);
        this.ranker = new MitsumeRanker(context,
                () -> KeyboardPrefsRepository.betterSentencesEnabled(preferences));
        this.ownedExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "KeyApp-Mozc");
            thread.setDaemon(true);
            return thread;
        });
        this.serial = ownedExecutor;
        this.callbacks = new Handler(Looper.getMainLooper())::post;
    }

    public JapaneseImeController(ImeTransport transport, ImeListener listener, Executor serial, Executor callbacks) {
        this(transport, listener, serial, callbacks, emptyUserDictionary());
    }

    public JapaneseImeController(ImeTransport transport, ImeListener listener, Executor serial,
            Executor callbacks, UserDictionaryProvider userDictionary) {
        this(transport, listener, serial, callbacks, userDictionary, SentenceRanker.NONE);
    }

    public JapaneseImeController(ImeTransport transport, ImeListener listener, Executor serial,
            Executor callbacks, UserDictionaryProvider userDictionary, SentenceRanker ranker) {
        this.sessions = new SessionManager(transport);
        this.listener = listener;
        this.serial = serial;
        this.callbacks = callbacks;
        this.userDictionary = userDictionary == null ? emptyUserDictionary() : userDictionary;
        this.ranker = ranker;
        this.ownedExecutor = null;
    }

    static UserDictionaryProvider emptyUserDictionary() {
        return new UserDictionaryProvider() {
            @Override public List<UserDictionaryEntry> entries() { return Collections.emptyList(); }
            @Override public boolean add(String reading, String word) { return false; }
        };
    }

    // --------------------------------------------------------------- lifecycle

    @Override public long begin(boolean isPrivate) {
        long token = currentToken.incrementAndGet();
        wantsJapanese = false;
        configure(false, () -> {
            sessions.deleteSession();
            japanese = false;
            privateMode = isPrivate;
            clearAll();
            forgetText();
            sessions.open();
        });
        return token;
    }

    @Override public void setJapanese(boolean enabled) {
        if (wantsJapanese == enabled) return;
        wantsJapanese = enabled;
        configure(!enabled, () -> {
            if (!enabled) finishCurrent();
            japanese = enabled;
            forgetText();
            if (enabled) ranker.prepare();
            if (enabled) ensureSession();
            stateChanged = true;
        });
    }

    @Override public void setPrivateMode(boolean enabled) {
        configure(true, () -> {
            privateMode = enabled;
            stateChanged = true;
            forgetText();
            if (sessions.isActive() && !sessions.applyPrivacy(enabled, userWords())) {
                // Typing on without suggestions beats learning a secret.
                sessions.deleteSession();
                fallBackToKana();
            }
        });
    }

    @Override public void finish() {
        configure(true, () -> {
            finishCurrent();
            forgetText();
            sessions.saveLearning();
        });
    }

    @Override public long resetComposition() {
        long token = currentToken.incrementAndGet();
        configure(true, () -> {
            if (!composition.isEmpty() && sessions.isActive()) {
                sessions.send(ProtoCommands.SessionCommand.CommandType.REVERT);
                resetContext();
            } else {
                dismissSuggestions();
            }
            clearAll();
            forgetText();
        });
        return token;
    }

    @Override public void abandon() {
        currentToken.incrementAndGet();
        wantsJapanese = false;
        configure(false, () -> {
            sessions.deleteSession();
            japanese = false;
            clearAll();
            forgetText();
            sessions.saveLearning();
        });
    }

    @Override public void close() {
        abandon();
        ranker.close();
        if (ownedExecutor != null) ownedExecutor.shutdown();
    }

    @Override public boolean isIdle() { return undelivered.get() == 0; }

    // -------------------------------------------------------------------- keys

    @Override public void kana(String kana) {
        queue(() -> {
            if (!japanese || kana.isEmpty()) return;
            boolean isNewText = composition.isEmpty();
            boolean hadSession = sessions.isActive();
            composition.insert(kana);
            if (!ensureSession()) showComposition();
            else if (hadSession || isNewText) project(sessions.insert(kana));
            else restoreReading();
        });
    }

    @Override public void modifyKana() {
        queue(() -> {
            if (!japanese) return;
            int cursor = composition.readingCursor();
            String changed = KanaTable.transformBeforeCursor(composition.reading(), cursor);
            if (cursor == 0 || changed.equals(composition.reading())) return;
            composition.setKana(changed, cursor);
            if (ensureSession()) restoreReading(); else showComposition();
        });
    }

    @Override public void backspace(boolean inJapaneseMode) {
        queue(() -> {
            if (!inJapaneseMode || !japanese || composition.isEmpty()) {
                // Mozc would only dismiss its suggestions; the editor has to delete.
                finishCurrent();
                forgetText();
                emit(token -> listener.onBackspace(token));
                return;
            }
            if (sessions.isActive()) {
                project(sessions.press(ProtoCommands.KeyEvent.SpecialKey.BACKSPACE));
                if (sessions.isActive()) return;
            }
            // The key never reached an engine that knows this text.
            composition.deleteBeforeCursor();
            if (composition.isEmpty()) {
                clearAll();
                emitFinish();
            } else if (ensureSession()) {
                restoreReading();
            } else {
                showComposition();
            }
        });
    }

    @Override public void moveCursor(int horizontal, int vertical) {
        if (horizontal == 0 && vertical == 0) return;
        queue(() -> {
            if (composition.isEmpty()) {
                forgetText();
                emit(token -> listener.onEditorCursorMove(token, horizontal, vertical));
                return;
            }
            moveTo(composition.visibleCursor() + horizontal);
        });
    }

    @Override public void placeCursor(int position) { queue(() -> moveTo(position)); }

    private void moveTo(int position) {
        int target = KanaTable.clamp(position, 0, composition.visibleLength());
        int steps = target - composition.visibleCursor();
        if (steps == 0) return;
        if (sessions.isActive()) {
            project(sessions.moveCursor(target));
        } else {
            composition.setKana(composition.reading(), composition.readingCursor() + steps);
            showComposition();
        }
    }

    @Override public void deleteRange(DeleteRange range) {
        queue(() -> {
            finishCurrent();
            emitFinish();
            forgetText();
            emit(token -> listener.onDeleteRange(token, range));
        });
    }

    @Override public void space(boolean inJapaneseMode) {
        queue(() -> {
            boolean hadSession = sessions.isActive();
            if (!inJapaneseMode || !japanese || composition.isEmpty() || !ensureSession()) {
                // With nothing to convert, space is always a plain half-width one.
                finishCurrent();
                emitCommit(" ");
                return;
            }
            if (!hadSession) restoreReading();
            if (!sessions.isActive()) return;
            Ranking better = ranking();
            project(better == null ? sessions.press(ProtoCommands.KeyEvent.SpecialKey.SPACE)
                    : convertAs(better));
        });
    }

    @Override public void rawText(String text) {
        if (text.isEmpty()) return;
        queue(() -> {
            finishCurrent();
            emitCommit(text);
        });
    }

    /** Commits the composition, or performs the editor's action when there is none. */
    @Override public void enter() {
        queue(() -> {
            if (!composition.isEmpty()) {
                submit(); // suggestions for the next word stay
                return;
            }
            dismissSuggestions();
            forgetText();
            emit(token -> listener.onEditorAction(token));
        });
    }

    @Override public void selectCandidate(int candidateId) {
        queue(() -> {
            if (candidateId <= USER_DICT_ID_BASE) commitUserCandidate(candidateId);
            else if (candidateId == RANKED_ID) commitRanked();
            else if (sessions.isActive()) project(sessions.submitCandidate(candidateId));
        });
    }

    // --------------------------------------------------------- user dictionary

    @Override public String composingReading() { return publishedReading; }

    @Override public boolean addUserWord(String reading, String word) {
        if (privateMode || !userDictionary.add(reading, word)) return false;
        configure(false, () -> {
            stateChanged = true;
            if (sessions.isActive()) sessions.applyPrivacy(privateMode, userWords());
        });
        return true;
    }

    private List<UserDictionaryEntry> userWords() {
        try {
            List<UserDictionaryEntry> words = userDictionary.entries();
            return words == null ? Collections.emptyList() : words;
        } catch (RuntimeException unreadable) {
            return Collections.emptyList(); // damaged preferences must not stop typing
        }
    }

    List<ImeCandidate> userMatches(String reading, boolean japaneseMode, boolean incognito) {
        if (!japaneseMode || incognito || reading == null || reading.isEmpty()) {
            return Collections.emptyList();
        }
        List<UserDictionaryEntry> matches = new ArrayList<>();
        for (UserDictionaryEntry entry : userWords()) {
            if (entry != null && entry.reading.startsWith(reading)) matches.add(entry);
        }
        matches.sort((first, second) -> {
            int byReading = Integer.compare(first.reading.length(), second.reading.length());
            return byReading != 0 ? byReading : first.word.compareTo(second.word);
        });
        List<ImeCandidate> result = new ArrayList<>(Math.min(MAX_USER_CANDIDATES, matches.size()));
        for (int i = 0; i < matches.size() && i < MAX_USER_CANDIDATES; i++) {
            result.add(new ImeCandidate(
                    USER_DICT_ID_BASE - i, matches.get(i).word, USER_DICT_LABEL, false));
        }
        return result;
    }

    private void commitUserCandidate(int candidateId) {
        for (ImeCandidate candidate : userCandidates) {
            if (candidate.id != candidateId || candidate.value.isEmpty()) continue;
            commitInstead(candidate.value);
            return;
        }
    }

    /** Commits a text that Mozc does not know as a conversion of the reading. */
    private void commitInstead(String text) {
        if (sessions.isActive()) {
            sessions.send(ProtoCommands.SessionCommand.CommandType.REVERT);
            resetContext();
        }
        clearAll();
        emitCommit(text);
        emitFinish();
    }

    // ----------------------------------------------------------------- ranking

    /**
     * Has the ranker look at a new reading, once it is on the screen. Mozc's
     * order is shown right away and the answer follows; while keys are waiting
     * the question would be outdated before it is asked.
     */
    private void askRanker(long token) {
        String reading = composition.reading();
        if (reading.equals(rankedReading) || waiting.get() > 0 || !isCurrent(token)) return;
        ranking = null;
        rankedReading = reading;
        // One kana says too little, and behind the cursor Mozc converts nothing.
        if (!japanese || !ranker.isAvailable() || !sessions.isActive() || isConverting()
                || reading.length() < 2 || composition.readingCursor() < reading.length()) return;
        List<Phrase> phrases = sessions.phrases().read(reading);
        List<UserDictionaryEntry> words = privateMode ? Collections.emptyList() : userWords();
        phrases.replaceAll(phrase -> keepRegistered(phrase, words));
        for (Phrase phrase : phrases) {
            if (phrase.size() == 1) continue;
            ask(token, reading, phrases);
            return;
        }
    }

    /** Mozc converts with the words of the user dictionary but does not say where. */
    private static Phrase keepRegistered(Phrase phrase, List<UserDictionaryEntry> words) {
        Set<String> theirs = new HashSet<>();
        for (UserDictionaryEntry word : words) {
            if (word == null || !phrase.reading.contains(word.reading)) continue;
            for (int i = 0; i < phrase.size(); i++) {
                if (phrase.option(i).contains(word.word)) theirs.add(phrase.option(i));
            }
        }
        return theirs.contains(phrase.mozcs()) ? phrase.checked(theirs) : phrase;
    }

    private void ask(long token, String reading, List<Phrase> phrases) {
        ranker.rank(context.toString(), phrases, choice ->
                queue(token, false, false, () -> answer(reading, phrases, choice)));
    }

    private void answer(String reading, List<Phrase> phrases, int[] choice) {
        if (!reading.equals(composition.reading()) || isConverting()
                || System.nanoTime() - readingShownAt > LATEST_RANKING_NANOS) return;
        List<Phrase> checked = new ArrayList<>(phrases);
        boolean isMozcs = true;
        boolean isNews = false;
        for (int i = 0; i < choice.length; i++) {
            if (choice[i] == 0) continue;
            isMozcs = false;
            if (phrases.get(i).isChecked) continue;
            Phrase phrase = phrases.get(i);
            checked.set(i, phrase.checked(sessions.phrases().usersWords(phrase.reading)));
            isNews |= checked.get(i).size() < phrase.size();
        }
        if (isMozcs) return;
        if (isNews) {
            // Mozc's choice is a word of the user, others are out of the question.
            ask(stepToken, reading, checked);
            return;
        }
        ranking = new Ranking(reading, phrases, choice);
        stateChanged = true;
    }

    /** The better choice for what is composed right now, or null. */
    private Ranking ranking() {
        return ranking != null && !isConverting() && ranking.reading.equals(composition.reading())
                ? ranking : null;
    }

    /**
     * The better sentence takes the place of Mozc's own, behind what the user
     * typed before. When Mozc would rather complete a single word than convert
     * it, there is no such place and the list stays.
     */
    private static List<ImeCandidate> insertRanked(
            Ranking better, List<ImeCandidate> engine, int userLead) {
        if (better == null) return engine;
        int own = indexOf(engine, better.mozcs);
        if (own < 0 && better.phrases.size() == 1) return engine;
        int place = Math.max(own, Math.min(userLead, engine.size()));
        int offered = indexOf(engine, better.text);
        if (offered >= 0 && offered <= place) return engine;
        List<ImeCandidate> result = new ArrayList<>(engine);
        result.add(place, offered >= 0 ? result.remove(offered)
                : new ImeCandidate(RANKED_ID, better.text, "", false));
        return result;
    }

    private static int indexOf(List<ImeCandidate> list, String value) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).value.equals(value)) return i;
        return -1;
    }

    /**
     * Converts and gives each phrase the better choice, with the first phrase
     * in focus as after space. Where Mozc splits the reading differently now,
     * its own conversion stands.
     */
    private ProtoCommands.Command convertAs(Ranking better) {
        ProtoCommands.Command shown = sessions.press(ProtoCommands.KeyEvent.SpecialKey.SPACE);
        int count = better.phrases.size();
        int last = count - 1;
        while (last > 0 && better.choice[last] == 0) last--;
        for (int i = 0; i < count && SessionManager.succeeded(shown); i++) {
            ProtoCommands.Preedit preedit = shown.getOutput().getPreedit();
            if (preedit.getSegmentCount() != count
                    || !preedit.getSegment(i).getKey().equals(better.phrases.get(i).reading)) {
                return shown;
            }
        }
        for (int i = 0; i <= last && SessionManager.succeeded(shown); i++) {
            if (i > 0) shown = sessions.press(ProtoCommands.KeyEvent.SpecialKey.RIGHT);
            if (better.choice[i] == 0 || !SessionManager.succeeded(shown)) continue;
            String wanted = better.phrases.get(i).option(better.choice[i]);
            int at = indexOf(CandidateReader.read(shown.getOutput()), wanted);
            if (at < 0) continue;
            shown = sessions.highlightCandidate(
                    shown.getOutput().getAllCandidateWords().getCandidates(at).getId());
        }
        for (int i = 0; i < last && SessionManager.succeeded(shown); i++) {
            shown = sessions.press(ProtoCommands.KeyEvent.SpecialKey.LEFT);
        }
        return shown;
    }

    /** Through Mozc, so that it learns the choice; the text is the one that was shown. */
    private void commitRanked() {
        Ranking better = ranking();
        if (better == null) return;
        ProtoCommands.Command shown = sessions.isActive() ? convertAs(better) : null;
        if (SessionManager.succeeded(shown)) {
            StringBuilder text = new StringBuilder();
            for (ProtoCommands.Preedit.Segment segment : shown.getOutput().getPreedit().getSegmentList()) {
                text.append(segment.getValue());
            }
            if (text.toString().equals(better.text)) {
                project(sessions.send(ProtoCommands.SessionCommand.CommandType.SUBMIT));
                return;
            }
        }
        commitInstead(better.text);
    }

    /** The text in front is not known any more, and nothing of it is kept. */
    private void forgetText() {
        context.setLength(0);
        ranking = null;
        rankedReading = "";
        ranker.forget();
    }

    // ------------------------------------------------------------------ engine

    private boolean ensureSession() {
        return sessions.ensureSession(stepToken, privateMode, this::userWords);
    }

    /** Gives the engine the whole reading again and puts its cursor back. */
    private void restoreReading() {
        int cursor = composition.readingCursor();
        project(sessions.replaceReading(composition.reading()));
        int target = composition.toVisible(cursor);
        if (sessions.isActive() && !composition.isEmpty() && target != composition.visibleCursor()) {
            project(sessions.moveCursor(target));
        }
    }

    private void project(ProtoCommands.Command command) {
        if (!SessionManager.succeeded(command)) {
            sessions.invalidate();
            fallBackToKana();
            return;
        }
        ProtoCommands.Output output = command.getOutput();
        if (output.getDeletionRange().getLength() > 0) {
            int length = output.getDeletionRange().getLength();
            emitFinish();
            forgetText();
            emit(token -> listener.onDeleteBefore(token, length));
        }
        if (!output.getResult().getValue().isEmpty()) {
            emitCommit(output.getResult().getValue());
            candidates = Collections.emptyList();
        }
        if (output.hasPreedit()) {
            composition.set(output.getPreedit());
            showComposition();
        } else {
            composition.clear();
            candidates = Collections.emptyList();
            emitFinish();
        }
        if (output.hasAllCandidateWords()) {
            candidates = CandidateReader.read(output);
            userLead = CandidateReader.leadingUsers(output);
        } else if (!output.hasCandidateWindow()) {
            candidates = Collections.emptyList();
        }
        if (output.hasCandidateWindow()) {
            candidates = CandidateReader.updateFocus(candidates, output.getCandidateWindow());
        }
        stateChanged = true;
    }

    private void fallBackToKana() {
        composition.dropConversion();
        candidates = Collections.emptyList();
        showComposition();
    }

    /** Commits what is composed; Mozc may answer with suggestions for the next word. */
    private void submit() {
        if (sessions.isActive()) {
            ProtoCommands.Command result =
                    sessions.send(ProtoCommands.SessionCommand.CommandType.SUBMIT);
            if (SessionManager.succeeded(result)) {
                project(result);
                return;
            }
            sessions.invalidate();
        }
        emitCommit(composition.visible());
        clearAll();
        emitFinish();
    }

    /** Commits what is composed, drops suggestions and starts a new context. */
    private void finishCurrent() {
        boolean wasComposing = !composition.isEmpty();
        if (wasComposing) submit();
        if (wasComposing || !candidates.isEmpty()) forgetContext();
    }

    private void dismissSuggestions() {
        if (!candidates.isEmpty()) forgetContext();
    }

    private void forgetContext() {
        if (sessions.isActive()) resetContext();
        candidates = Collections.emptyList();
        stateChanged = true;
    }

    /** Not REVERT: outside a composition that would undo what was just learned. */
    private void resetContext() {
        sessions.send(ProtoCommands.SessionCommand.CommandType.RESET_CONTEXT);
    }

    private void clearAll() {
        composition.clear();
        candidates = Collections.emptyList();
        stateChanged = true;
    }

    // ------------------------------------------------------------------- edits

    private interface Edit { void run(long token); }

    private void emit(Edit edit) {
        long token = stepToken;
        batch.add(() -> edit.run(token));
    }

    private void emitCommit(String text) {
        if (text.isEmpty()) return;
        emit(token -> listener.onCommit(token, text));
        if (privateMode) return;
        context.append(text);
        context.delete(0, Math.max(0, context.length() - MAX_CONTEXT));
    }

    private void emitFinish() {
        emit(token -> {
            listener.onComposing(token, "", 0);
            listener.onFinishComposing(token);
        });
    }

    private void showComposition() {
        String text = composition.visible();
        int cursor = composition.visibleCursor();
        long token = stepToken;
        batch.addComposing(() -> listener.onComposing(token, text, cursor));
        stateChanged = true;
    }

    /** Queues a key; it is dropped when its editor is gone by the time it runs. */
    private void queue(Runnable step) { queue(true, false, step); }

    /** Queues a change of engine state, which has to happen whatever editor follows. */
    private void configure(boolean edits, Runnable step) { queue(edits, true, step); }

    /**
     * Runs {@code step} on the engine thread, then delivers its edits.
     *
     * @param edits whether the step may change text; until it is delivered
     *              {@link #isIdle} is false and typed letters have to queue too.
     *              Loading the engine changes none, so English need not wait for it.
     *              After {@link #close} there is no thread left and nothing happens
     */
    private void queue(boolean edits, boolean always, Runnable step) {
        queue(currentToken.get(), edits, always, step);
    }

    private void queue(long token, boolean edits, boolean always, Runnable step) {
        if (edits) undelivered.incrementAndGet();
        waiting.incrementAndGet();
        try {
            serial.execute(() -> run(token, edits, always, step));
        } catch (RejectedExecutionException closed) {
            waiting.decrementAndGet();
            if (edits) undelivered.decrementAndGet();
        }
    }

    private void run(long token, boolean edits, boolean always, Runnable step) {
        waiting.decrementAndGet();
        EditBatch result = new EditBatch();
        if (always || isCurrent(token)) {
            batch = result;
            stepToken = token;
            stateChanged = false;
            step.run();
            if (!publishedReading.equals(composition.reading())) readingShownAt = System.nanoTime();
            publishedReading = composition.reading();
            if (stateChanged) result.setState(state());
        }
        callbacks.execute(() -> {
            if (edits) undelivered.decrementAndGet();
            result.deliver(listener, token, () -> isCurrent(token));
        });
        askRanker(token);
    }

    private boolean isCurrent(long token) { return currentToken.get() == token; }

    private ImeState state() {
        userCandidates = userMatches(composition.reading(), japanese, privateMode);
        List<ImeCandidate> shown = isConverting()
                ? appendMissing(userCandidates, candidates)
                : merge(userCandidates, insertRanked(ranking(), candidates, userLead));
        return new ImeState(sessions.isAvailable(), privateMode, shown, sessions.error());
    }

    /** Mozc focuses a candidate only once space picked one, never while typing. */
    private boolean isConverting() {
        for (ImeCandidate candidate : candidates) if (candidate.focused) return true;
        return false;
    }

    /**
     * Keeps Mozc's order, which space follows: around words moved to the front
     * the highlight would jump. User words that Mozc does not offer come last.
     */
    static List<ImeCandidate> appendMissing(
            List<ImeCandidate> userWords, List<ImeCandidate> engine) {
        if (userWords.isEmpty()) return engine;
        List<ImeCandidate> result = new ArrayList<>(engine);
        for (ImeCandidate word : userWords) {
            int index = 0;
            while (index < engine.size() && !engine.get(index).value.equals(word.value)) index++;
            if (index == engine.size()) {
                result.add(word);
            } else {
                ImeCandidate same = engine.get(index);
                result.set(index,
                        new ImeCandidate(same.id, same.value, word.label, same.focused));
            }
        }
        return result;
    }

    /**
     * While typing, user words lead. One that Mozc offers too keeps Mozc's id,
     * so choosing it is learned.
     */
    static List<ImeCandidate> merge(List<ImeCandidate> userWords, List<ImeCandidate> engine) {
        if (userWords.isEmpty()) return engine;
        List<ImeCandidate> rest = new ArrayList<>(engine);
        List<ImeCandidate> merged = new ArrayList<>(userWords.size() + engine.size());
        for (ImeCandidate word : userWords) {
            ImeCandidate lead = word;
            for (int i = 0; i < rest.size(); i++) {
                ImeCandidate candidate = rest.get(i);
                if (!candidate.value.equals(word.value)) continue;
                lead = new ImeCandidate(candidate.id, word.value, word.label, candidate.focused);
                rest.remove(i);
                break;
            }
            merged.add(lead);
        }
        merged.addAll(rest);
        return merged;
    }
}
