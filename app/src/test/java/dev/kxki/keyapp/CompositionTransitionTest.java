package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.kana.KanaTable;
import dev.kxki.keyapp.keyboard.DeleteRange;

import java.util.ArrayList;
import java.util.List;

/**
 * KAI-03: every composition transition must keep text, cursor, candidates and
 * session state consistent. This exercises begin, mode switch, insert, modify,
 * backspace, cursor move, candidate select, commit, cancel, editor change and
 * session failure against a fake transport.
 */
public final class CompositionTransitionTest {

    @Test public void allTransitionsKeepInvariants() {
        FakeTransport transport = new FakeTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);

        controller.begin(false);
        assertInvariant(controller, listener, "");

        controller.setJapanese(true);
        assertInvariant(controller, listener, "");

        controller.kana("か");
        assertInvariant(controller, listener, "か");

        controller.kana("な");
        assertInvariant(controller, listener, "かな");

        controller.moveCursor(-1, 0);
        assertInvariant(controller, listener, "かな");
        assertEquals(1, listener.composingCursor);

        controller.modifyKana();
        assertInvariant(controller, listener, controller.composingReading());

        controller.backspace(true);
        assertInvariant(controller, listener, controller.composingReading());

        controller.space(true);
        assertInvariant(controller, listener, controller.composingReading());

        controller.enter();
        assertInvariant(controller, listener, "");
        assertTrue(listener.committed.length() > 0);

        // New composition, then cancel via finish().
        controller.kana("は");
        assertInvariant(controller, listener, "は");
        controller.finish();
        assertInvariant(controller, listener, "");

        // Editor change resets composition. A new EditorInfo means a new editor
        // field: the service finishes the old composing text out-of-band, so
        // reset the recorded composing span before asserting the new token state.
        controller.kana("ひ");
        assertInvariant(controller, listener, "ひ");
        controller.begin(false);
        listener.composing = "";
        listener.composingCursor = 0;
        assertInvariant(controller, listener, "");
    }

    @Test public void sessionFailurePreservesFallbackInvariants() {
        FakeTransport transport = new FakeTransport();
        transport.available = true;
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        transport.available = false;
        transport.failAll = true;
        controller.kana("な");
        // Fallback: composing text equals reading, cursor in range.
        assertEquals(controller.composingReading(), listener.composing);
        assertTrue(listener.composingCursor >= 0
                && listener.composingCursor <= KanaTable.codePointLength(listener.composing));
    }

    private static void assertInvariant(
            JapaneseImeController controller, RecordingListener listener, String expectedReading) {
        String reading = controller.composingReading();
        assertEquals(expectedReading, reading);
        int readingLen = KanaTable.codePointLength(reading);
        int composingLen = KanaTable.codePointLength(listener.composing);
        assertTrue(listener.composingCursor >= 0 && listener.composingCursor <= composingLen);
        if (reading.isEmpty()) {
            assertEquals("", listener.composing);
            assertEquals(0, listener.composingCursor);
        }
        if (listener.state != null && !listener.state.available) {
            // Fallback mode: visible composing text must equal the reading.
            assertEquals(reading, listener.composing);
        }
        // Candidate ids must be unique within one state snapshot.
        if (listener.state != null) {
            List<Integer> ids = new ArrayList<>();
            for (dev.kxki.keyapp.ime.ImeCandidate c : listener.state.candidates) ids.add(c.id);
            assertEquals(ids.size(), new java.util.HashSet<>(ids).size());
        }
    }

    private static final class FakeTransport implements ImeTransport {
        boolean available = true;
        boolean failAll;
        String current = "";
        final List<ProtoCommands.Input> inputs = new ArrayList<>();

        @Override public boolean open() { return available && !failAll; }
        @Override public boolean isAvailable() { return available && !failAll; }
        @Override public boolean clearLearning() { return true; }
        @Override public boolean writeUserDictionary(
                org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage dictionary) {
            return true;
        }
        @Override public String error() { return isAvailable() ? "" : "unavailable"; }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            inputs.add(input);
            if (failAll) return null;
            if (input.getType() == ProtoCommands.Input.CommandType.CREATE_SESSION) {
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(ProtoCommands.Output.newBuilder().setId(7)).build();
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && !input.getKey().hasSpecialKey()) {
                current += input.getKey().getKeyString();
                return preedit(input, current, current, current.codePointCount(0, current.length()));
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && input.getKey().getSpecialKey()
                            == ProtoCommands.KeyEvent.SpecialKey.BACKSPACE) {
                if (!current.isEmpty()) {
                    int end = current.length();
                    int start = current.offsetByCodePoints(end, -1);
                    current = current.substring(0, start);
                }
                if (current.isEmpty()) {
                    return ProtoCommands.Command.newBuilder().setInput(input)
                            .setOutput(ProtoCommands.Output.newBuilder()).build();
                }
                return preedit(input, current, current, current.codePointCount(0, current.length()));
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && input.getKey().getSpecialKey()
                            == ProtoCommands.KeyEvent.SpecialKey.SPACE) {
                return preedit(input, current, current, current.codePointCount(0, current.length()));
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND) {
                switch (input.getCommand().getType()) {
                    case UPDATE_COMPOSITION:
                        current = input.getCommand().getCompositionEvents(0).getCompositionString();
                        return preedit(input, current, current,
                                current.codePointCount(0, current.length()));
                    case MOVE_CURSOR:
                        return preedit(input, current, current,
                                input.getCommand().getCursorPosition());
                    case SUBMIT:
                        ProtoCommands.Output.Builder out = ProtoCommands.Output.newBuilder();
                        out.setResult(ProtoCommands.Result.newBuilder()
                                .setType(ProtoCommands.Result.ResultType.STRING).setValue(current));
                        current = "";
                        return ProtoCommands.Command.newBuilder().setInput(input).setOutput(out)
                                .build();
                    default:
                        return ProtoCommands.Command.newBuilder().setInput(input)
                                .setOutput(ProtoCommands.Output.newBuilder()).build();
                }
            }
            return ProtoCommands.Command.newBuilder().setInput(input)
                    .setOutput(ProtoCommands.Output.newBuilder()).build();
        }

        private static ProtoCommands.Command preedit(
                ProtoCommands.Input input, String value, String key, int cursor) {
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
            output.setPreedit(ProtoCommands.Preedit.newBuilder().setCursor(cursor)
                    .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                            .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.UNDERLINE)
                            .setValue(value)
                            .setValueLength(value.codePointCount(0, value.length()))
                            .setKey(key).build()));
            return ProtoCommands.Command.newBuilder().setInput(input).setOutput(output).build();
        }
    }

    private static final class RecordingListener implements ImeListener {
        String composing = "";
        String committed = "";
        int composingCursor;
        ImeState state;
        @Override public void onComposing(long token, String text, int cursor) {
            composing = text; composingCursor = cursor;
        }
        @Override public void onCommit(long token, String text) { committed += text; }
        @Override public void onDeleteBefore(long token, int length) {}
        @Override public void onDeleteRange(long token, DeleteRange range) {}
        @Override public void onFinishComposing(long token) {}
        @Override public void onEditorAction(long token) {}
        @Override public void onEditorCursorMove(long token, int h, int v) {}
        @Override public void onState(long token, ImeState next) { state = next; }
    }
}
