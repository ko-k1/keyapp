package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoConfig;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionary;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import dev.kxki.keyapp.userdict.UserDictionaryEntry;

/**
 * Owns the Mozc session, the engine settings and what the engine may remember.
 * Not thread-safe; call only from the controller's serial executor.
 *
 * <p>Mozc keeps one request for the whole process and takes it from
 * {@code SET_REQUEST} only; a request attached to any other command is ignored.
 * Phone-style suggestions and private mode both depend on it, so it is sent
 * before every session and whenever private mode changes. If the engine refuses
 * the private request there is no session at all: typing falls back to plain
 * kana instead of being learned.
 */
public final class SessionManager {
    private static final String DICTIONARY_NAME = "KeyApp";
    /** Emoji sets of every Unicode version the engine knows. */
    private static final int ALL_EMOJI = 7;

    private final ImeTransport transport;
    private final PhraseReader phrases = new PhraseReader(this);
    private long sessionId;
    private long revision;
    private boolean privateMode;
    private boolean configured;
    /** Private flag of the request the engine accepted last; null before that. */
    private Boolean acceptedPrivate;
    private UserDictionaryStorage importedWords;
    private boolean hasUnsavedLearning;

    public SessionManager(ImeTransport transport) {
        this.transport = transport;
    }

    public boolean open() { return transport.open(); }

    public boolean isAvailable() { return transport.isAvailable(); }

    public String error() { return transport.error(); }

    /** A session exists and the engine still answers. */
    public boolean isActive() { return sessionId != 0 && transport.isAvailable(); }

    /** Forgets the session id without telling Mozc (used after failed commands). */
    public void invalidate() { sessionId = 0; }

    /** Reads conversions without touching the session of the composition. */
    public PhraseReader phrases() { return phrases; }

    public void deleteSession() {
        phrases.close();
        if (isActive()) {
            evaluate(ProtoCommands.Input.newBuilder()
                    .setType(ProtoCommands.Input.CommandType.DELETE_SESSION)
                    .setId(sessionId));
        }
        sessionId = 0;
    }

    /**
     * Makes sure a session exists. A new one starts with an empty composition;
     * callers that held text must restore it with {@link #replaceReading}.
     *
     * @param revision names the typing session; Mozc forgets its context when it changes
     * @param words    the user's dictionary; withheld from the engine in private mode
     */
    public boolean ensureSession(long revision, boolean privateMode,
            Supplier<List<UserDictionaryEntry>> words) {
        this.revision = revision;
        if (isActive()) return true;
        sessionId = 0;
        if (!transport.open()) return false;
        configure();
        if (!applyPrivacy(privateMode, words.get())) return false;
        ProtoCommands.Command created = evaluate(input(ProtoCommands.Input.CommandType.CREATE_SESSION));
        if (!succeeded(created) || created.getOutput().getId() == 0) return false;
        sessionId = created.getOutput().getId();
        ProtoCommands.Command turnedOn = send(turnOn());
        if (!succeeded(turnedOn)) sessionId = 0;
        return isActive();
    }

    /**
     * Switches learning, history and the user's words on or off.
     *
     * @return false when private mode was wanted but the engine did not confirm it
     */
    public boolean applyPrivacy(boolean isPrivate, List<UserDictionaryEntry> words) {
        privateMode = isPrivate;
        if (acceptedPrivate == null || acceptedPrivate != isPrivate) {
            boolean accepted = succeeded(evaluate(ProtoCommands.Input.newBuilder()
                    .setType(ProtoCommands.Input.CommandType.SET_REQUEST)
                    .setRequest(request(isPrivate))));
            acceptedPrivate = accepted ? isPrivate : null;
        }
        importWords(isPrivate ? Collections.emptyList() : words);
        return !isPrivate || acceptedPrivate != null;
    }

    /**
     * Writes what Mozc learned to disk. Without this its prediction history
     * lives in memory only, and Android kills keyboards without warning.
     */
    public void saveLearning() {
        if (!hasUnsavedLearning || !transport.isAvailable()) return;
        hasUnsavedLearning = false;
        evaluate(ProtoCommands.Input.newBuilder()
                .setType(ProtoCommands.Input.CommandType.SYNC_DATA));
    }

    // ---------------------------------------------------------------- commands

    public ProtoCommands.Command insert(String kana) {
        return sendKey(kanaKey(kana));
    }

    public ProtoCommands.Command press(ProtoCommands.KeyEvent.SpecialKey key) {
        return sendKey(ProtoCommands.KeyEvent.newBuilder().setSpecialKey(key));
    }

    /** Replaces the whole composition; Mozc's cursor ends up behind it. */
    public ProtoCommands.Command replaceReading(String reading) {
        return send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.UPDATE_COMPOSITION)
                .addCompositionEvents(ProtoCommands.SessionCommand.CompositionEvent.newBuilder()
                        .setCompositionString(reading)
                        .setProbability(1)));
    }

    public ProtoCommands.Command moveCursor(int visiblePosition) {
        return send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.MOVE_CURSOR)
                .setCursorPosition(visiblePosition));
    }

    public ProtoCommands.Command submitCandidate(int candidateId) {
        return send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.SUBMIT_CANDIDATE)
                .setId(candidateId));
    }

    /** Puts a candidate in the place of the focused phrase; the conversion goes on. */
    public ProtoCommands.Command highlightCandidate(int candidateId) {
        return send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.HIGHLIGHT_CANDIDATE)
                .setId(candidateId));
    }

    public ProtoCommands.Command send(ProtoCommands.SessionCommand.CommandType type) {
        return send(ProtoCommands.SessionCommand.newBuilder().setType(type));
    }

    public static boolean succeeded(ProtoCommands.Command command) {
        return command != null && command.hasOutput() && command.getOutput().getErrorCode()
                == ProtoCommands.Output.ErrorCode.SESSION_SUCCESS;
    }

    // ------------------------------------------------------------------ set-up

    /** Phone behavior instead of the desktop defaults; one attempt per engine. */
    private void configure() {
        if (configured) return;
        configured = true;
        ProtoCommands.Command current = evaluate(ProtoCommands.Input.newBuilder()
                .setType(ProtoCommands.Input.CommandType.GET_CONFIG));
        if (!succeeded(current)) return;
        ProtoConfig.Config before = current.getOutput().getConfig();
        ProtoConfig.Config after = before.toBuilder()
                .setSessionKeymap(ProtoConfig.Config.SessionKeymap.MOBILE)
                // "かつこう" also finds 学校: dakuten and small kana are optional.
                .setUseKanaModifierInsensitiveConversion(true)
                .setUseEmojiConversion(true)
                .build();
        if (after.equals(before)) return;
        evaluate(ProtoCommands.Input.newBuilder()
                .setType(ProtoCommands.Input.CommandType.SET_CONFIG)
                .setConfig(after));
    }

    /**
     * Gives Mozc the user's words so they also convert inside sentences. Best
     * effort: whole-word matches are offered by the controller either way.
     * Mozc keeps the file, so the first import of a process replaces old ones.
     *
     * <p>Reloading reads the learned history from disk again as well, so what
     * is only in memory has to be saved first. It is waited for: in a private
     * field the words must be gone before the first key.
     */
    private void importWords(List<UserDictionaryEntry> words) {
        UserDictionaryStorage dictionary = dictionary(words);
        if (dictionary.equals(importedWords)) return;
        importedWords = null;
        if (!transport.writeUserDictionary(dictionary)) return;
        saveLearning();
        if (succeeded(evaluate(ProtoCommands.Input.newBuilder()
                .setType(ProtoCommands.Input.CommandType.RELOAD_AND_WAIT)))) {
            importedWords = dictionary;
        }
    }

    private static UserDictionaryStorage dictionary(List<UserDictionaryEntry> words) {
        UserDictionary.Builder dictionary = UserDictionary.newBuilder().setName(DICTIONARY_NAME);
        for (UserDictionaryEntry entry : words) {
            dictionary.addEntries(UserDictionary.Entry.newBuilder()
                    .setKey(entry.reading)
                    .setValue(entry.word)
                    .setPos(UserDictionary.PosType.NOUN));
        }
        return UserDictionaryStorage.newBuilder().addDictionaries(dictionary).build();
    }

    /**
     * How much cheaper Mozc makes a phrase whose particle was left out, as in
     * "学校行く". This is the default of Mozc since November 2026; the engine
     * used here is older and has it switched off.
     */
    private static final int LEFT_OUT_PARTICLE_BONUS = 1000;

    private static ProtoCommands.Request request(boolean privateMode) {
        return ProtoCommands.Request.newBuilder()
                .setZeroQuerySuggestion(true)
                .setMixedConversion(true)
                .setKanaModifierInsensitiveConversion(true)
                // Offers the start of a long sentence too, to be picked piece by piece.
                .setAutoPartialSuggestion(true)
                .setEmojiRewriterCapability(ALL_EMOJI)
                .setCandidatePageSize(9)
                .setCandidatesSizeLimit(100)
                .setIsIncognitoMode(privateMode)
                .setDecoderExperimentParams(ProtoCommands.DecoderExperimentParams.newBuilder()
                        .setParticleOmissionTransitionCostBonus(LEFT_OUT_PARTICLE_BONUS))
                .build();
    }

    // ---------------------------------- commands that PhraseReader sends as well

    static ProtoCommands.SessionCommand.Builder turnOn() {
        return ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.TURN_ON_IME)
                .setCompositionMode(ProtoCommands.CompositionMode.HIRAGANA);
    }

    /** Any number of kana as one key. */
    static ProtoCommands.KeyEvent.Builder kanaKey(String kana) {
        return ProtoCommands.KeyEvent.newBuilder()
                .setKeyString(kana)
                .setInputStyle(ProtoCommands.KeyEvent.InputStyle.AS_IS)
                .setMode(ProtoCommands.CompositionMode.HIRAGANA)
                .setActivated(true);
    }

    // --------------------------------------------------------------- transport

    private ProtoCommands.Command sendKey(ProtoCommands.KeyEvent.Builder key) {
        return evaluate(input(ProtoCommands.Input.CommandType.SEND_KEY).setKey(key));
    }

    private ProtoCommands.Command send(ProtoCommands.SessionCommand.Builder command) {
        return evaluate(input(ProtoCommands.Input.CommandType.SEND_COMMAND).setCommand(command));
    }

    ProtoCommands.Command evaluate(ProtoCommands.Input.Builder input) {
        ProtoCommands.Command result = transport.evaluate(
                ProtoCommands.Command.newBuilder().setInput(input).build());
        if (!privateMode && result != null && result.getOutput().hasResult()) {
            hasUnsavedLearning = true;
        }
        return result;
    }

    ProtoCommands.Input.Builder input(ProtoCommands.Input.CommandType type) {
        ProtoCommands.Input.Builder input = ProtoCommands.Input.newBuilder()
                .setType(type)
                .setRequest(request(privateMode))
                .setContext(ProtoCommands.Context.newBuilder()
                        .setInputFieldType(ProtoCommands.Context.InputFieldType.NORMAL)
                        .setRevision((int) revision))
                .setCapability(ProtoCommands.Capability.newBuilder().setTextDeletion(
                        ProtoCommands.Capability.TextDeletionCapabilityType.DELETE_PRECEDING_TEXT));
        if (sessionId != 0) input.setId(sessionId);
        return input;
    }
}
