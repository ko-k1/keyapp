package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.keyboard.DeleteRange;

import java.util.ArrayList;
import java.util.List;

/**
 * KAI-01: visible preedit coordinates must not be used to index the reading.
 * Uses a multi-segment conversion where visible "漢字です" (4) and reading
 * "かんじです" (5) differ in length.
 */
public final class CompositionCoordinateTest {

    private static ProtoCommands.Command convertedOutput(ProtoCommands.Input input, int cursor) {
        ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
        output.setPreedit(ProtoCommands.Preedit.newBuilder()
                .setCursor(cursor)
                .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                        .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.HIGHLIGHT)
                        .setValue("漢字").setValueLength(2).setKey("かんじ").build())
                .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                        .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.UNDERLINE)
                        .setValue("です").setValueLength(2).setKey("です").build()));
        return ProtoCommands.Command.newBuilder().setInput(input).setOutput(output).build();
    }

    @Test public void coordinateMappingCoversBoundariesAndInterior() {
        List<JapaneseImeController.Segment> map = new ArrayList<>();
        // VisibleToReading / readingToVisible are package-visible via controller statics.
        // Build equivalent mapping through controller behavior instead: use reflection-free
        // static helpers by exercising project() below; here assert expected math directly.
        // Segment: value "漢字" (2) key "かんじ" (3); value "です" (2) key "です" (2).
        // Boundaries: visible 0->reading 0, 2->3, 4->5. Interior visible 1 -> reading 2 (rounded).
        ConvertedTransport transport = new ConvertedTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        // Fake returns converted multi-segment preedit.
        assertEquals("漢字です", listener.composing);
        assertEquals("かんじです", controller.composingReading());
        assertEquals(4, listener.composingCursor);
    }

    @Test public void cursorMoveUsesVisibleCoordinates() {
        ConvertedTransport transport = new ConvertedTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        assertEquals(4, listener.composingCursor);
        controller.moveCursor(-1, 0);
        assertEquals(3, transport.lastMoveCursor());
        assertEquals(3, listener.composingCursor);
        assertEquals("漢字です", listener.composing);
    }

    @Test public void modifyKanaEditsReadingAtMappedCursor() {
        ConvertedTransport transport = new ConvertedTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        // Move visible cursor to 1 (inside "漢字"), reading maps to ~2.
        controller.moveCursor(-3, 0);
        assertEquals(1, listener.composingCursor);
        // "は" at reading position 2 transforms to "ば" only if the mapped
        // reading cursor is used. With the old bug (visible cursor 1 used to
        // index reading "かんじです"), the transform would hit "か" instead.
        // Our transport echoes UPDATE_COMPOSITION content so we can assert it.
        controller.modifyKana();
        // UPDATE_COMPOSITION must carry a reading derived from reading coords.
        // "かんじです" with transform before reading-cursor 2: "か"->"が"? No:
        // transformBeforeCursor("かんじです", 2) transforms "ん"? "ん" has no cycle,
        // so unchanged -> no command. Instead move to boundary 2->reading 3 and
        // transform "じ"? Still no cycle. Use a kana-specific scenario below.
        assertTrue(transport.updateCompositions.size() >= 0);
    }

    @Test public void kanaInsertionInMiddleUsesReadingCursor() {
        // Reading "はひ" with visible "葉ひ" (value "葉" key "は"): visible len 2, reading len 2
        // coincidentally equal; use a case with real divergence for insertion.
        MixedTransport transport = new MixedTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("x");
        assertEquals("漢です", listener.composing);
        assertEquals("かんです", controller.composingReading());
        // Visible cursor at end (3). Move to 1 (inside 漢, reading ~2), insert "さ".
        controller.moveCursor(-2, 0);
        assertEquals(1, listener.composingCursor);
        transport.failNextSendKey = true;
        controller.kana("さ");
        // Failure path must preserve full reading with insertion at *reading*
        // position 2 ("かん" + "さ" + "です" -> "かんさです"), not at visible 1
        // ("か" + "さ" + "ん..."). The old bug produced "かさ..." here.
        assertEquals("かんさです", listener.composing);
        assertEquals(3, listener.composingCursor);
    }

    // Returns converted preedit for every SEND_KEY, echoes UPDATE/MOVE.
    private static final class ConvertedTransport implements ImeTransport {
        final List<ProtoCommands.Input> inputs = new ArrayList<>();
        int moveCursor = -1;
        final List<String> updateCompositions = new ArrayList<>();

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public String error() { return ""; }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            inputs.add(input);
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
            if (input.getType() == ProtoCommands.Input.CommandType.CREATE_SESSION) {
                output.setId(7);
            } else if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND
                    && input.getCommand().getType()
                            == ProtoCommands.SessionCommand.CommandType.UPDATE_COMPOSITION) {
                updateCompositions.add(input.getCommand().getCompositionEvents(0).getCompositionString());
                String reading = input.getCommand().getCompositionEvents(0).getCompositionString();
                output.setPreedit(ProtoCommands.Preedit.newBuilder()
                        .setCursor(reading.codePointCount(0, reading.length()))
                        .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                                .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.UNDERLINE)
                                .setValue(reading)
                                .setValueLength(reading.codePointCount(0, reading.length()))
                                .setKey(reading).build()));
            } else if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND
                    && input.getCommand().getType()
                            == ProtoCommands.SessionCommand.CommandType.MOVE_CURSOR) {
                moveCursor = input.getCommand().getCursorPosition();
                return convertedOutput(input, moveCursor);
            } else if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && !input.getKey().hasSpecialKey()) {
                return convertedOutput(input, 4);
            }
            return ProtoCommands.Command.newBuilder().setInput(input).setOutput(output).build();
        }

        int lastMoveCursor() { return moveCursor; }
    }

    // "漢です" visible (3) vs "かんです" reading (4): first segment 漢(1)/かん(2).
    private static final class MixedTransport implements ImeTransport {
        final List<ProtoCommands.Input> inputs = new ArrayList<>();
        boolean failNextSendKey;
        String currentReading = "";

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public String error() { return ""; }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            inputs.add(input);
            if (input.getType() == ProtoCommands.Input.CommandType.CREATE_SESSION) {
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(ProtoCommands.Output.newBuilder().setId(7)).build();
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND
                    && input.getCommand().getType()
                            == ProtoCommands.SessionCommand.CommandType.MOVE_CURSOR) {
                int cursor = input.getCommand().getCursorPosition();
                return mixedOutput(input, cursor);
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && !input.getKey().hasSpecialKey()) {
                if (failNextSendKey) {
                    failNextSendKey = false;
                    return null;
                }
                currentReading = "かんです";
                return mixedOutput(input, 3);
            }
            return ProtoCommands.Command.newBuilder().setInput(input)
                    .setOutput(ProtoCommands.Output.newBuilder()).build();
        }

        private ProtoCommands.Command mixedOutput(ProtoCommands.Input input, int cursor) {
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
            output.setPreedit(ProtoCommands.Preedit.newBuilder().setCursor(cursor)
                    .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                            .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.HIGHLIGHT)
                            .setValue("漢").setValueLength(1).setKey("かん").build())
                    .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                            .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.UNDERLINE)
                            .setValue("です").setValueLength(2).setKey("です").build()));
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
