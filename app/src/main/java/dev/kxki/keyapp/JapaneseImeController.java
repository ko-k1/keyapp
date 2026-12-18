package dev.kxki.keyapp;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import dev.kxki.keyapp.ime.CandidateReader;
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.ime.SessionManager;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.kana.KanaTable;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.userdict.SharedPreferencesUserDictionary;
import dev.kxki.keyapp.userdict.UserDictionaryEntry;
import dev.kxki.keyapp.userdict.UserDictionaryProvider;

import java.util.ArrayList;

/**
 * Serializes Mozc and projects its protocol output into Android edit operations.
 *
 * <p>Coordinate model (KAI-01): Mozc's {@code Preedit.cursor} and {@code MOVE_CURSOR}
 * are expressed in <em>visible</em> code points (concatenated segment values).
 * The reading ({@code rawKana}) is the concatenated segment keys and usually has
 * a different length once conversion produces kanji. This controller therefore
 * keeps two cursors:
 * <ul>
 *   <li>{@code preeditCursor}/{@code preeditLength} — visible coordinates, shown
 *       in the editor and sent to Mozc.</li>
 *   <li>{@code readingCursor} — code-point offset inside {@code rawKana}.</li>
 * </ul>
 * They are related by {@link #visibleToReading} / {@link #readingToVisible}
 * using the last segment map. Segment boundaries map exactly; positions inside
 * a converted segment map proportionally (rounded) because value and key have
 * no character-level alignment. When Mozc is unavailable the composition is
 * kana-only, so visible == reading and both cursors coincide.
 *
 * <p>Session recovery (KAI-02): a recreated Mozc session starts empty. Callers
 * detect a fresh session ({@code hadSession == false}) and restore the full
 * reading with {@code UPDATE_COMPOSITION} instead of sending an incremental
 * key that would drop the prior text. If restoration is impossible the
 * controller falls back to kana-only mode and never silently discards text.
 */
public final class JapaneseImeController implements TextEngine {

    private final SessionManager sessions;
    private final ImeListener listener;
    private final Executor serial;
    private final Executor callbacks;
    private final ExecutorService ownedExecutor;
    private final AtomicLong currentToken = new AtomicLong();
    private final UserDictionaryProvider userDictionary;

    /** Negative ids for locally injected user-dictionary candidates. */
    static final int USER_DICT_ID_BASE = -1000000;
    static final int MAX_USER_CANDIDATES = 3;
    static final String USER_DICT_LABEL = "辞書";

    /** One Mozc preedit segment: visible value and its reading key. */
    static final class Segment {
        final String value;
        final String key;
        Segment(String value, String key) {
            this.value = value == null ? "" : value;
            this.key = key == null ? "" : key;
        }
    }

    // Accessed only by serial.
    private boolean japanese;
    private boolean privateMode;
    private volatile String rawKana = "";
    /** Visible preedit text (concatenated segment values, or rawKana in fallback). */
    private String visiblePreedit = "";
    /** Visible cursor in code points of visiblePreedit; unit of Mozc cursor. */
    private int preeditLength;
    private int preeditCursor;
    /** Reading cursor in code points of rawKana. */
    private int readingCursor;
    /** Last segment map from Mozc; empty in kana-only fallback mode. */
    private List<Segment> segments = Collections.emptyList();
    private List<ImeCandidate> candidates = Collections.emptyList();
    private List<ImeCandidate> lastUserCandidates = Collections.emptyList();

    public JapaneseImeController(Context context, ImeListener listener) {
        this.sessions = new SessionManager(new MozcEngine(context));
        this.listener = listener;
        this.userDictionary = new SharedPreferencesUserDictionary(context);
        this.ownedExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "KeyApp-Mozc");
            thread.setDaemon(true);
            return thread;
        });
        this.serial = ownedExecutor;
        Handler main = new Handler(Looper.getMainLooper());
        this.callbacks = runnable -> main.post(runnable);
    }

    public JapaneseImeController(ImeTransport transport, ImeListener listener, Executor serial, Executor callbacks) {
        this(transport, listener, serial, callbacks, emptyUserDictionary());
    }

    public JapaneseImeController(ImeTransport transport, ImeListener listener, Executor serial,
            Executor callbacks, UserDictionaryProvider userDictionary) {
        this.sessions = new SessionManager(transport);
        this.listener = listener;
        this.serial = serial;
        this.callbacks = callbacks;
        this.userDictionary = userDictionary == null ? emptyUserDictionary() : userDictionary;
        this.ownedExecutor = null;
    }

    static UserDictionaryProvider emptyUserDictionary() {
        return new UserDictionaryProvider() {
            @Override public java.util.List<UserDictionaryEntry> entries() {
                return Collections.emptyList();
            }
            @Override public boolean add(String reading, String word) { return false; }
        };
    }

    @Override public long begin(boolean isPrivate) {
        long token = currentToken.incrementAndGet();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            sessions.deleteSession();
            japanese = false;
            privateMode = isPrivate;
            clearComposition();
            sessions.open();
            emitState(token);
        });
        return token;
    }

    @Override public void setJapanese(boolean enabled) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token) || japanese == enabled) return;
            if (!enabled) finishCurrent(token, true);
            japanese = enabled;
            if (enabled) ensureSession(token);
            emitState(token);
        });
    }

    @Override public void setPrivateMode(boolean enabled) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            privateMode = enabled;
            if (sessions.hasSession() && sessions.isAvailable()) {
                sessions.updateRequest(token, privateMode);
            }
            emitState(token);
        });
    }

    @Override public void kana(String kana) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token) || !japanese || kana.isEmpty()) return;
            String readingBefore = rawKana;
            boolean hadPriorText = !readingBefore.isEmpty();
            boolean hadSession = sessions.hasSession() && sessions.isAvailable();
            // Optimistic kana-only state: insert in *reading* coordinates.
            String updated = KanaTable.insertCodePoints(rawKana, readingCursor, kana);
            int updatedCursor = readingCursor + KanaTable.codePointLength(kana);
            rawKana = updated;
            readingCursor = updatedCursor;
            setFallbackVisible(updated, updatedCursor);
            if (!ensureSession(token)) {
                emitComposing(token, rawKana, readingCursor);
                emitState(token);
                return;
            }
            boolean isNewSession = !hadSession;
            if (isNewSession && hadPriorText) {
                // Fresh session is empty; restore the full reading (including the
                // new kana) instead of an incremental key that would lose history.
                restoreComposition(token, updated, updatedCursor);
                return;
            }
            ProtoCommands.KeyEvent key = ProtoCommands.KeyEvent.newBuilder()
                    .setKeyString(kana)
                    .setInputStyle(ProtoCommands.KeyEvent.InputStyle.AS_IS)
                    .setMode(ProtoCommands.CompositionMode.HIRAGANA)
                    .setActivated(true)
                    .build();
            project(token, sessions.sendKey(key, token, privateMode));
        });
    }

    @Override public void modifyKana() {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token) || !japanese || rawKana.isEmpty() || readingCursor == 0) return;
            String changed = KanaTable.transformBeforeCursor(rawKana, readingCursor);
            if (changed.equals(rawKana)) return;
            rawKana = changed;
            if (!ensureSession(token)) {
                setFallbackVisible(changed, readingCursor);
                emitComposing(token, rawKana, readingCursor);
                emitState(token);
                return;
            }
            int targetReading = readingCursor;
            ProtoCommands.SessionCommand.CompositionEvent event =
                    ProtoCommands.SessionCommand.CompositionEvent.newBuilder()
                            .setCompositionString(rawKana)
                            .setProbability(1)
                            .build();
            project(token, sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                    .setType(ProtoCommands.SessionCommand.CommandType.UPDATE_COMPOSITION)
                    .addCompositionEvents(event)
                    .build(), token, privateMode));
            // UPDATE_COMPOSITION resets Mozc's cursor to the end; restore the
            // reading position mapped back to visible coordinates.
            if (sessions.hasSession() && preeditLength > 0) {
                int targetVisible = readingToVisible(segments, targetReading);
                targetVisible = KanaTable.clamp(targetVisible, 0, preeditLength);
                if (preeditCursor != targetVisible) {
                    project(token, sessions.moveMozcCursor(targetVisible, token, privateMode));
                }
            }
        });
    }

    @Override public void backspace(boolean inJapaneseMode) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            if (!inJapaneseMode || !japanese) {
                finishCurrent(token, true);
                emitDelete(token, 1);
                return;
            }
            if (rawKana.isEmpty()) {
                // Nothing is composing (at most post-commit suggestions are
                // shown): Mozc would only dismiss them and the editor would
                // never see the delete.
                finishCurrent(token, true);
                emitDelete(token, 1);
                return;
            }
            boolean hadSession = sessions.hasSession() && sessions.isAvailable();
            if (!ensureSession(token)) {
                if (readingCursor == 0) return;
                rawKana = KanaTable.removeCodePointBefore(rawKana, readingCursor);
                readingCursor--;
                setFallbackVisible(rawKana, readingCursor);
                if (rawKana.isEmpty()) emitFinish(token);
                else emitComposing(token, rawKana, readingCursor);
                emitState(token);
                return;
            }
            if (!hadSession && !rawKana.isEmpty()) {
                // Fresh session is empty; a BACKSPACE key would be a no-op and
                // the next project would drop the prior reading. Delete locally
                // and restore the remainder instead.
                if (readingCursor == 0) {
                    restoreComposition(token, rawKana, readingCursor);
                    return;
                }
                String updated = KanaTable.removeCodePointBefore(rawKana, readingCursor);
                int updatedCursor = readingCursor - 1;
                rawKana = updated;
                readingCursor = updatedCursor;
                if (updated.isEmpty()) {
                    clearComposition();
                    sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                            .setType(ProtoCommands.SessionCommand.CommandType.RESET_CONTEXT)
                            .build(), token, privateMode);
                    emitFinish(token);
                    emitState(token);
                    return;
                }
                restoreComposition(token, updated, updatedCursor);
                return;
            }
            ProtoCommands.KeyEvent key = ProtoCommands.KeyEvent.newBuilder()
                    .setSpecialKey(ProtoCommands.KeyEvent.SpecialKey.BACKSPACE)
                    .build();
            project(token, sessions.sendKey(key, token, privateMode));
            if (!sessions.hasSession() && !rawKana.isEmpty() && readingCursor > 0) {
                // The BACKSPACE never reached Mozc (session died). Apply the
                // deletion locally and restore the remainder so one keypress
                // always deletes exactly one kana instead of doing nothing.
                String updated = KanaTable.removeCodePointBefore(rawKana, readingCursor);
                int updatedCursor = readingCursor - 1;
                rawKana = updated;
                readingCursor = updatedCursor;
                if (updated.isEmpty()) {
                    clearComposition();
                    emitFinish(token);
                    emitState(token);
                    return;
                }
                restoreComposition(token, updated, updatedCursor);
            }
        });
    }

    @Override public void moveCursor(int horizontal, int vertical) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token) || (horizontal == 0 && vertical == 0)) return;
            if (preeditLength == 0) {
                emitEditorCursorMove(token, horizontal, vertical);
                return;
            }
            int target = KanaTable.clamp(preeditCursor + horizontal, 0, preeditLength);
            if (target == preeditCursor) return;
            if (sessions.hasSession() && sessions.isAvailable()) {
                project(token, sessions.moveMozcCursor(target, token, privateMode));
            } else {
                // Kana-only fallback: visible == reading, move in reading coords.
                int readingLength = KanaTable.codePointLength(rawKana);
                int targetReading = KanaTable.clamp(readingCursor + horizontal, 0, readingLength);
                readingCursor = targetReading;
                setFallbackVisible(rawKana, targetReading);
                emitComposing(token, rawKana, readingCursor);
            }
        });
    }

    @Override public void deleteRange(DeleteRange range) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            finishCurrent(token, true);
            emitFinish(token);
            emitDeleteRange(token, range);
        });
    }

    @Override public void space(boolean inJapaneseMode) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            if (!inJapaneseMode || !japanese || rawKana.isEmpty()) {
                // With nothing composing, space is always a plain half-width
                // space; sending SPACE to Mozc while only suggestions were
                // visible produced a full-width one instead.
                finishCurrent(token, true);
                emitCommit(token, " ");
                return;
            }
            boolean hadSession = sessions.hasSession() && sessions.isAvailable();
            if (!ensureSession(token)) {
                finishCurrent(token, true);
                emitCommit(token, " ");
                return;
            }
            if (!hadSession && !rawKana.isEmpty()) {
                // Restore the composition on the fresh session before converting.
                ProtoCommands.SessionCommand.CompositionEvent event =
                        ProtoCommands.SessionCommand.CompositionEvent.newBuilder()
                                .setCompositionString(rawKana)
                                .setProbability(1)
                                .build();
                ProtoCommands.Command restored = sessions.sendCommand(
                        ProtoCommands.SessionCommand.newBuilder()
                                .setType(ProtoCommands.SessionCommand.CommandType.UPDATE_COMPOSITION)
                                .addCompositionEvents(event)
                                .build(), token, privateMode);
                // If restoration fails, preserve text via kana-only fallback.
                if (restored == null || !restored.hasOutput()
                        || restored.getOutput().getErrorCode()
                                != ProtoCommands.Output.ErrorCode.SESSION_SUCCESS) {
                    project(token, restored);
                    return;
                }
                project(token, restored);
                if (!sessions.hasSession()) {
                    return;
                }
                // Restore cursor to the reading position before converting.
                int targetVisible = readingToVisible(segments, readingCursor);
                targetVisible = KanaTable.clamp(targetVisible, 0, preeditLength);
                if (preeditCursor != targetVisible) {
                    project(token, sessions.moveMozcCursor(targetVisible, token, privateMode));
                    if (!sessions.hasSession()) return;
                }
            }
            ProtoCommands.KeyEvent key = ProtoCommands.KeyEvent.newBuilder()
                    .setSpecialKey(ProtoCommands.KeyEvent.SpecialKey.SPACE)
                    .build();
            project(token, sessions.sendKey(key, token, privateMode));
        });
    }

    @Override public void selectCandidate(int candidateId) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            if (candidateId < 0) {
                commitUserCandidate(token, candidateId);
                return;
            }
            if (!sessions.hasSession() || !sessions.isAvailable()) return;
            project(token, sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                    .setType(ProtoCommands.SessionCommand.CommandType.SUBMIT_CANDIDATE)
                    .setId(candidateId)
                    .build(), token, privateMode));
        });
    }

    @Override public String composingReading() {
        return japanese ? rawKana : "";
    }

    @Override public boolean addUserWord(String reading, String word) {
        if (privateMode) return false;
        boolean added = userDictionary.add(reading, word);
        if (added) {
            long token = currentToken.get();
            serial.execute(() -> {
                if (isCurrent(token)) emitState(token);
            });
        }
        return added;
    }

    private void commitUserCandidate(long token, int candidateId) {
        String word = null;
        for (ImeCandidate candidate : lastUserCandidates) {
            if (candidate.id == candidateId) {
                word = candidate.value;
                break;
            }
        }
        if (word == null || word.isEmpty()) return;
        if (sessions.hasSession() && sessions.isAvailable()) {
            sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                    .setType(ProtoCommands.SessionCommand.CommandType.REVERT)
                    .build(), token, privateMode);
            sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                    .setType(ProtoCommands.SessionCommand.CommandType.RESET_CONTEXT)
                    .build(), token, privateMode);
        }
        final String committed = word;
        clearComposition();
        lastUserCandidates = Collections.emptyList();
        emitCommit(token, committed);
        emitFinish(token);
        emitState(token);
    }

    @Override public void rawText(String text) {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token) || text.isEmpty()) return;
            finishCurrent(token, true);
            emitCommit(token, text);
        });
    }

    @Override public void enter() {
        long token = currentToken.get();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            if (!rawKana.isEmpty()) {
                finishCurrent(token, true);
                return;
            }
            finishCurrent(token, true); // dismiss post-commit suggestions
            emitEditorAction(token);
        });
    }

    @Override public void finish() {
        long token = currentToken.get();
        serial.execute(() -> {
            if (isCurrent(token)) finishCurrent(token, true);
        });
    }

    @Override public long resetComposition() {
        long token = currentToken.incrementAndGet();
        serial.execute(() -> {
            if (!isCurrent(token)) return;
            if ((!rawKana.isEmpty() || !candidates.isEmpty())
                    && sessions.hasSession() && sessions.isAvailable()) {
                sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                        .setType(ProtoCommands.SessionCommand.CommandType.REVERT)
                        .build(), token, privateMode);
                sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                        .setType(ProtoCommands.SessionCommand.CommandType.RESET_CONTEXT)
                        .build(), token, privateMode);
            }
            clearComposition();
            lastUserCandidates = Collections.emptyList();
            emitState(token);
        });
        return token;
    }

    @Override public void abandon() {
        currentToken.incrementAndGet();
        serial.execute(() -> {
            sessions.deleteSession();
            japanese = false;
            clearComposition();
        });
    }

    @Override public void close() {
        abandon();
        if (ownedExecutor != null) ownedExecutor.shutdown();
    }

    private boolean ensureSession(long token) {
        return sessions.ensureSession(token, privateMode);
    }

    /**
     * Restores a kana-only reading on a fresh session and projects the result.
     * Used after session recreation so prior text is never silently dropped.
     * Falls back to kana-only display when Mozc reports failure.
     */
    private void restoreComposition(long token, String reading, int cursor) {
        ProtoCommands.SessionCommand.CompositionEvent event =
                ProtoCommands.SessionCommand.CompositionEvent.newBuilder()
                        .setCompositionString(reading)
                        .setProbability(1)
                        .build();
        project(token, sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.UPDATE_COMPOSITION)
                .addCompositionEvents(event)
                .build(), token, privateMode));
        if (sessions.hasSession() && preeditLength > 0) {
            int targetVisible = readingToVisible(segments, cursor);
            targetVisible = KanaTable.clamp(targetVisible, 0, preeditLength);
            if (preeditCursor != targetVisible) {
                project(token, sessions.moveMozcCursor(targetVisible, token, privateMode));
            }
        }
    }

    private void project(long token, ProtoCommands.Command command) {
        if (command == null || !command.hasOutput()
                || command.getOutput().getErrorCode() != ProtoCommands.Output.ErrorCode.SESSION_SUCCESS) {
            // Mozc state is no longer trustworthy. Keep the reading in
            // kana-only fallback coordinates instead of a stale visible cursor.
            sessions.invalidate();
            segments = Collections.emptyList();
            setFallbackVisible(rawKana, readingCursor);
            candidates = Collections.emptyList();
            emitComposing(token, rawKana, readingCursor);
            emitState(token);
            return;
        }
        ProtoCommands.Output output = command.getOutput();
        if (output.hasDeletionRange() && output.getDeletionRange().getLength() > 0) {
            emitFinish(token);
            emitDelete(token, output.getDeletionRange().getLength());
        }
        if (output.hasResult() && !output.getResult().getValue().isEmpty()) {
            emitCommit(token, output.getResult().getValue());
            clearComposition();
        }

        if (output.hasPreedit()) {
            StringBuilder visible = new StringBuilder();
            StringBuilder reading = new StringBuilder();
            List<Segment> nextSegments = new ArrayList<>();
            for (ProtoCommands.Preedit.Segment segment : output.getPreedit().getSegmentList()) {
                String value = segment.getValue();
                String key = segment.hasKey() ? segment.getKey() : segment.getValue();
                visible.append(value);
                reading.append(key);
                nextSegments.add(new Segment(value, key));
            }
            rawKana = reading.toString();
            visiblePreedit = visible.toString();
            segments = Collections.unmodifiableList(nextSegments);
            preeditLength = KanaTable.codePointLength(visiblePreedit);
            // Mozc cursor is in visible coordinates.
            preeditCursor = KanaTable.clamp(output.getPreedit().getCursor(), 0, preeditLength);
            readingCursor = visibleToReading(segments, preeditCursor);
            emitComposing(token, visiblePreedit, preeditCursor);
        } else {
            clearComposition();
            emitFinish(token);
        }
        if (CandidateReader.hasCandidateList(output, privateMode)) {
            candidates = CandidateReader.read(output, privateMode);
        } else if (!output.hasCandidateWindow()) {
            candidates = Collections.emptyList();
        }
        if (output.hasCandidateWindow()) {
            candidates = CandidateReader.updateFocus(candidates, output.getCandidateWindow());
        }
        emitState(token);
    }

    private void finishCurrent(long token, boolean submit) {
        if (rawKana.isEmpty() && candidates.isEmpty()) return;
        String fallback = rawKana;
        if (sessions.hasSession() && sessions.isAvailable()) {
            ProtoCommands.Command result = sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                    .setType(submit ? ProtoCommands.SessionCommand.CommandType.SUBMIT
                            : ProtoCommands.SessionCommand.CommandType.REVERT)
                    .build(), token, privateMode);
            if (result != null) {
                project(token, result);
                sessions.sendCommand(ProtoCommands.SessionCommand.newBuilder()
                        .setType(ProtoCommands.SessionCommand.CommandType.RESET_CONTEXT)
                        .build(), token, privateMode);
                clearComposition();
                emitState(token);
                return;
            }
        }
        if (submit && !fallback.isEmpty()) emitCommit(token, fallback); else emitFinish(token);
        clearComposition();
        emitState(token);
    }

    /** Single source of truth reset for composition state (KAI-03). */
    private void clearComposition() {
        rawKana = "";
        visiblePreedit = "";
        preeditLength = 0;
        preeditCursor = 0;
        readingCursor = 0;
        segments = Collections.emptyList();
        candidates = Collections.emptyList();
    }

    /** Sets kana-only fallback state where visible == reading. */
    private void setFallbackVisible(String reading, int cursor) {
        String text = reading == null ? "" : reading;
        visiblePreedit = text;
        preeditLength = KanaTable.codePointLength(text);
        int clamped = KanaTable.clamp(cursor, 0, preeditLength);
        preeditCursor = clamped;
        readingCursor = clamped;
        segments = Collections.emptyList();
    }

    /**
     * Maps a visible preedit cursor to a reading cursor using segment boundaries.
     * Boundaries map exactly; interior positions scale proportionally (rounded).
     */
    static int visibleToReading(List<Segment> map, int visibleCursor) {
        if (map == null || map.isEmpty()) return Math.max(0, visibleCursor);
        int clamped = Math.max(0, visibleCursor);
        int visiblePos = 0;
        int readingPos = 0;
        for (Segment segment : map) {
            int valueLen = KanaTable.codePointLength(segment.value);
            int keyLen = KanaTable.codePointLength(segment.key);
            if (clamped <= visiblePos + valueLen) {
                int offset = clamped - visiblePos;
                if (offset <= 0) return readingPos;
                if (offset >= valueLen) return readingPos + keyLen;
                if (valueLen == 0) return readingPos;
                long scaled = (long) offset * (long) keyLen + (valueLen / 2);
                return readingPos + (int) (scaled / valueLen);
            }
            visiblePos += valueLen;
            readingPos += keyLen;
        }
        return readingPos;
    }

    /** Inverse of {@link #visibleToReading}. */
    static int readingToVisible(List<Segment> map, int readingCursor) {
        if (map == null || map.isEmpty()) return Math.max(0, readingCursor);
        int clamped = Math.max(0, readingCursor);
        int visiblePos = 0;
        int readingPos = 0;
        for (Segment segment : map) {
            int valueLen = KanaTable.codePointLength(segment.value);
            int keyLen = KanaTable.codePointLength(segment.key);
            if (clamped <= readingPos + keyLen) {
                int offset = clamped - readingPos;
                if (offset <= 0) return visiblePos;
                if (offset >= keyLen) return visiblePos + valueLen;
                if (keyLen == 0) return visiblePos;
                long scaled = (long) offset * (long) valueLen + (keyLen / 2);
                return visiblePos + (int) (scaled / keyLen);
            }
            visiblePos += valueLen;
            readingPos += keyLen;
        }
        return visiblePos;
    }

    private boolean isCurrent(long token) { return currentToken.get() == token; }

    private void emitState(long token) {
        List<ImeCandidate> displayed = displayedCandidates();
        ImeState state = new ImeState(sessions.isAvailable(), privateMode, displayed, sessions.error());
        post(token, () -> listener.onState(token, state));
    }

    /** Merges local user-dictionary matches ahead of Mozc candidates. */
    private List<ImeCandidate> displayedCandidates() {
        List<ImeCandidate> userMatches = userMatches(rawKana, japanese, privateMode);
        lastUserCandidates = userMatches;
        if (userMatches.isEmpty()) return candidates;
        List<ImeCandidate> merged = new ArrayList<>(userMatches.size() + candidates.size());
        merged.addAll(userMatches);
        merged.addAll(candidates);
        return merged;
    }

    List<ImeCandidate> userMatches(String reading, boolean japaneseMode, boolean incognito) {
        if (!japaneseMode || incognito || reading == null || reading.isEmpty()) {
            return Collections.emptyList();
        }
        List<UserDictionaryEntry> all;
        try {
            all = userDictionary.entries();
        } catch (RuntimeException ignored) {
            return Collections.emptyList();
        }
        if (all == null || all.isEmpty()) return Collections.emptyList();
        List<UserDictionaryEntry> matches = new ArrayList<>();
        for (UserDictionaryEntry entry : all) {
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

    private void emitComposing(long token, String text, int cursor) {
        post(token, () -> listener.onComposing(token, text, cursor));
    }
    private void emitCommit(long token, String text) { post(token, () -> listener.onCommit(token, text)); }
    private void emitDelete(long token, int length) { post(token, () -> listener.onDeleteBefore(token, length)); }
    private void emitDeleteRange(long token, DeleteRange range) {
        post(token, () -> listener.onDeleteRange(token, range));
    }
    private void emitFinish(long token) {
        post(token, () -> {
            listener.onComposing(token, "", 0);
            listener.onFinishComposing(token);
        });
    }
    private void emitEditorAction(long token) { post(token, () -> listener.onEditorAction(token)); }
    private void emitEditorCursorMove(long token, int horizontal, int vertical) {
        post(token, () -> listener.onEditorCursorMove(token, horizontal, vertical));
    }

    private void post(long token, Runnable callback) {
        callbacks.execute(() -> {
            if (isCurrent(token)) callback.run();
        });
    }
}
