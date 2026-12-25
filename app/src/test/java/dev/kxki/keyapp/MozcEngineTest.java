package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.protobuf.InvalidProtocolBufferException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Input.CommandType;

import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.keyboard.DeleteRange;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A failure of Mozc must not last until Android restarts the keyboard. */
public final class MozcEngineTest {
    private static final long SECOND = 1_000_000_000L;
    private static final ProtoCommands.Command COMMAND = ProtoCommands.Command.newBuilder()
            .setInput(ProtoCommands.Input.newBuilder().setType(CommandType.NO_OPERATION)).build();

    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final FakeMozc mozc = new FakeMozc();
    private long seconds = 5;
    private final MozcEngine engine = new MozcEngine(mozc, () -> seconds * SECOND);
    private final Editor editor = new Editor();
    private final JapaneseImeController controller =
            new JapaneseImeController(engine, editor, Runnable::run, Runnable::run);

    @Test public void aFailedSetUpIsTriedAgain() {
        mozc.startFailure = "disk full";
        assertFalse(engine.open());
        assertEquals("disk full", engine.error());

        mozc.startFailure = null;
        assertFalse("not at the very next key", engine.open());
        seconds += 2;
        assertTrue(engine.open());
        assertTrue(engine.isAvailable());
        assertEquals("", engine.error());
        assertNotNull(engine.evaluate(COMMAND));
    }

    @Test public void aFailureThatLastsIsTriedLessAndLessOften() {
        mozc.startFailure = "disk full";
        long first = seconds;
        for (; seconds < first + 200; seconds++) assertFalse(engine.open());
        List<Long> after = new ArrayList<>();
        for (long start : mozc.starts) after.add(start - first);
        assertEquals(Arrays.asList(0L, 2L, 6L, 14L, 30L, 62L, 122L, 182L), after);
    }

    @Test public void aFailedCommandClosesTheEngineOnlyUntilItIsOpenedAgain() {
        assertTrue(engine.open());
        mozc.failures = 1;
        assertNull(engine.evaluate(COMMAND));
        assertFalse(engine.isAvailable());
        assertEquals("no answer", engine.error());
        // Mozc would answer again, but nobody knows the state of its sessions.
        assertNull(engine.evaluate(COMMAND));

        assertTrue("without a wait", engine.open());
        assertEquals("", engine.error());
        assertNotNull(engine.evaluate(COMMAND));
        assertEquals("the set-up is not repeated", 1, mozc.starts.size());
    }

    @Test public void typingGoesOnWithMozcAfterAFailedCommand() {
        type("か");
        assertEquals("<か>", editor.composing);
        mozc.failures = 1;
        type("な");
        assertEquals("plain kana, nothing is lost", "かな", editor.composing);
        type("さ");
        assertEquals("<かなさ>", editor.composing);
        assertTrue(editor.state.available);
    }

    @Test public void typingGoesOnWithMozcOnceItCanBeSetUp() {
        mozc.startFailure = "disk full";
        type("か");
        assertEquals("か", editor.composing);
        assertFalse(editor.state.available);
        mozc.startFailure = null;
        seconds += 2;
        type("な");
        assertEquals("<かな>", editor.composing);
        assertTrue(editor.state.available);
    }

    /** The session still holds the text when the command to drop it fails. */
    @Test public void droppedTextDoesNotComeBackAfterAFailure() {
        type("か");
        mozc.failures = 1;
        controller.resetComposition();
        type("な");
        assertEquals("<な>", editor.composing);
    }

    private void type(String kana) {
        controller.setJapanese(true);
        controller.kana(kana);
    }

    /** Shows what it composes in brackets, so that plain kana look different. */
    private final class FakeMozc implements MozcEngine.Mozc {
        final List<Long> starts = new ArrayList<>();
        final Map<Long, String> sessions = new HashMap<>();
        String startFailure;
        /** How many of the next commands get no answer. */
        int failures;

        @Override public File start() throws IOException {
            starts.add(seconds);
            if (startFailure != null) throw new IOException(startFailure);
            return folder.getRoot();
        }

        @Override public byte[] evaluate(byte[] command) {
            if (failures > 0) {
                failures--;
                throw new IllegalStateException("no answer");
            }
            try {
                ProtoCommands.Input input = ProtoCommands.Command.parseFrom(command).getInput();
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(answer(input)).build().toByteArray();
            } catch (InvalidProtocolBufferException broken) {
                throw new AssertionError(broken);
            }
        }

        private ProtoCommands.Output.Builder answer(ProtoCommands.Input input) {
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
            long id = input.getId();
            if (input.getType() == CommandType.CREATE_SESSION) {
                id = sessions.size() + 1;
                sessions.put(id, "");
                return output.setId(id);
            }
            if (input.getType() == CommandType.SEND_KEY) {
                sessions.merge(id, input.getKey().getKeyString(), String::concat);
            } else if (input.getType() == CommandType.SEND_COMMAND) {
                switch (input.getCommand().getType()) {
                    case UPDATE_COMPOSITION:
                        sessions.put(id, input.getCommand().getCompositionEvents(0)
                                .getCompositionString());
                        break;
                    case REVERT:
                        sessions.put(id, "");
                        break;
                    default:
                        break;
                }
            }
            String reading = sessions.getOrDefault(id, "");
            if (reading.isEmpty()) return output;
            String shown = "<" + reading + ">";
            return output.setPreedit(ProtoCommands.Preedit.newBuilder().setCursor(shown.length())
                    .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                            .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.UNDERLINE)
                            .setValue(shown).setValueLength(shown.length()).setKey(reading)));
        }
    }

    private static final class Editor implements ImeListener {
        String composing = "";
        ImeState state;

        @Override public void onComposing(long token, String text, int cursor) { composing = text; }
        @Override public void onState(long token, ImeState next) { state = next; }
        @Override public void onCommit(long token, String text) {}
        @Override public void onFinishComposing(long token) {}
        @Override public void onBackspace(long token) {}
        @Override public void onDeleteBefore(long token, int length) {}
        @Override public void onDeleteRange(long token, DeleteRange range) {}
        @Override public void onEditorAction(long token) {}
        @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {}
    }
}
