package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow.CandidateWord;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import dev.kxki.keyapp.rerank.Phrase;
import dev.kxki.keyapp.rerank.SentenceRanker;

/**
 * Asks Mozc how it would convert a reading, phrase by phrase, in a session of
 * its own. The one the user types in is not touched, and as nothing is ever
 * committed here, nothing is learned.
 */
public final class PhraseReader {
    private final SessionManager sessions;
    private long sessionId;

    PhraseReader(SessionManager sessions) { this.sessions = sessions; }

    /** @return the phrases, or an empty list when they cannot be judged */
    public List<Phrase> read(String reading) {
        ProtoCommands.Output output = type(reading, false);
        if (output != null) output = press(ProtoCommands.KeyEvent.SpecialKey.SPACE);
        int count = output == null ? 0 : output.getPreedit().getSegmentCount();
        List<Phrase> phrases = new ArrayList<>(count);
        for (int i = 0; i < count && count <= SentenceRanker.MAX_PHRASES; i++) {
            if (i > 0) output = press(ProtoCommands.KeyEvent.SpecialKey.RIGHT);
            if (output == null || output.getPreedit().getSegmentCount() != count) break;
            ProtoCommands.Preedit.Segment segment = output.getPreedit().getSegment(i);
            Phrase phrase = Phrase.of(segment.getKey(), segment.getValue(),
                    output.getAllCandidateWords().getCandidatesList());
            if (phrase == null) break;
            phrases.add(phrase);
        }
        clear();
        return phrases.size() == count ? phrases : new ArrayList<>();
    }

    /** What the user typed before for this reading, or put into the user dictionary. */
    public Set<String> usersWords(String reading) {
        ProtoCommands.Output output = type(reading, true);
        Set<String> words = new HashSet<>();
        if (output != null) {
            for (CandidateWord word : output.getAllCandidateWords().getCandidatesList()) {
                if (CandidateReader.isUsers(word)) words.add(word.getValue());
            }
        }
        clear();
        return words;
    }

    void close() {
        if (sessionId != 0 && sessions.isAvailable()) {
            sessions.evaluate(input(ProtoCommands.Input.CommandType.DELETE_SESSION));
        }
        sessionId = 0;
    }

    /**
     * The whole reading as one key. Suggestions for it take Mozc longer than
     * everything else here, so they are made only when somebody looks at them.
     */
    private ProtoCommands.Output type(String reading, boolean withSuggestions) {
        if (sessionId == 0 && !open()) return null;
        return output(input(ProtoCommands.Input.CommandType.SEND_KEY)
                .setRequestSuggestion(withSuggestions)
                .setKey(ProtoCommands.KeyEvent.newBuilder()
                        .setKeyString(reading)
                        .setInputStyle(ProtoCommands.KeyEvent.InputStyle.AS_IS)
                        .setMode(ProtoCommands.CompositionMode.HIRAGANA)
                        .setActivated(true)));
    }

    private boolean open() {
        ProtoCommands.Output created =
                output(sessions.input(ProtoCommands.Input.CommandType.CREATE_SESSION).clearId());
        if (created == null || created.getId() == 0) return false;
        sessionId = created.getId();
        return send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.TURN_ON_IME)
                .setCompositionMode(ProtoCommands.CompositionMode.HIRAGANA)) != null;
    }

    private void clear() {
        if (sessionId == 0) return;
        send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.REVERT));
        send(ProtoCommands.SessionCommand.newBuilder()
                .setType(ProtoCommands.SessionCommand.CommandType.RESET_CONTEXT));
    }

    private ProtoCommands.Output press(ProtoCommands.KeyEvent.SpecialKey key) {
        return output(input(ProtoCommands.Input.CommandType.SEND_KEY)
                .setKey(ProtoCommands.KeyEvent.newBuilder().setSpecialKey(key)));
    }

    private ProtoCommands.Output send(ProtoCommands.SessionCommand.Builder command) {
        return output(input(ProtoCommands.Input.CommandType.SEND_COMMAND).setCommand(command));
    }

    private ProtoCommands.Input.Builder input(ProtoCommands.Input.CommandType type) {
        return sessions.input(type).setId(sessionId);
    }

    /** After a failure the next reading starts with a new session. */
    private ProtoCommands.Output output(ProtoCommands.Input.Builder input) {
        ProtoCommands.Command command = sessions.evaluate(input);
        if (SessionManager.succeeded(command)) return command.getOutput();
        sessionId = 0;
        return null;
    }
}
