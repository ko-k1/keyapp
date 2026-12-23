package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.keyboard.DeleteRange;

import java.util.ArrayList;
import java.util.List;

/** KAI-02: session creation and recovery must never silently lose entered text. */
public final class SessionRecoveryTest {

    @Test public void turnOnImeFailureFallsBackToKanaOnly() {
        FailTurnOnTransport transport = new FailTurnOnTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("は");
        // Session creation failed, so kana-only fallback preserves the text.
        assertEquals("は", listener.composing);
        assertEquals(1, listener.composingCursor);
        assertEquals("は", controller.composingReading());
    }

    @Test public void failedSendKeyPreservesReadingWithReadingCursor() {
        FlakyTransport transport = new FlakyTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        assertEquals("か", listener.composing);
        transport.failNextSendKey = true;
        // Inject a conversion so visible != reading, then fail the next key.
        transport.nextPreeditValue = "漢";
        transport.nextPreeditKey = "かん";
        controller.space(true);
        // space succeeded and produced converted preedit; now fail next kana.
        transport.failNextSendKey = true;
        controller.kana("さ");
        // Fallback must show the full reading, not a truncated visible string.
        assertTrue(listener.composing.contains("さ"));
        assertTrue(controller.composingReading().contains("さ"));
    }

    @Test public void recreatedSessionRestoresFullReading() {
        RestoringTransport transport = new RestoringTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        controller.kana("な");
        assertEquals("かな", listener.composing);
        // Simulate session loss: next command fails and invalidates the session.
        transport.failNextSendKey = true;
        controller.kana("さ");
        // First failure falls back optimistically to "かさな"/"かなさ"? Insertion at end.
        assertEquals("かなさ", listener.composing);
        // Next keystroke recreates the session; controller must restore the full
        // reading via UPDATE_COMPOSITION rather than sending only the new key.
        controller.kana("き");
        assertTrue(transport.sawUpdateComposition);
        assertEquals("かなさき", transport.lastRestoredReading);
        assertEquals("かなさき", listener.composing);
        assertEquals("かなさき", controller.composingReading());
    }

    @Test public void backspaceOnFreshSessionDoesNotDropHistory() {
        RestoringTransport transport = new RestoringTransport();
        RecordingListener listener = new RecordingListener();
        JapaneseImeController controller =
                new JapaneseImeController(transport, listener, Runnable::run, Runnable::run);
        controller.begin(false);
        controller.setJapanese(true);
        controller.kana("か");
        controller.kana("な");
        transport.invalidateSession();
        // Backspace with no live session must delete from the preserved reading
        // and restore the remainder, not send BACKSPACE to an empty session.
        controller.backspace(true);
        assertEquals("か", listener.composing);
        assertEquals("か", controller.composingReading());
    }

    private static ProtoCommands.Command preeditCommand(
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

    private static final class FailTurnOnTransport implements ImeTransport {
        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public boolean writeUserDictionary(
                org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage dictionary) {
            return true;
        }
        @Override public String error() { return ""; }
        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            if (input.getType() == ProtoCommands.Input.CommandType.CREATE_SESSION) {
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(ProtoCommands.Output.newBuilder().setId(7)).build();
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND) {
                // Fail TURN_ON_IME with a session error.
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(ProtoCommands.Output.newBuilder()
                                .setErrorCode(ProtoCommands.Output.ErrorCode.SESSION_FAILURE))
                        .build();
            }
            return null;
        }
    }

    private static final class FlakyTransport implements ImeTransport {
        boolean failNextSendKey;
        String nextPreeditValue = "か";
        String nextPreeditKey = "か";
        String current = "";
        int cursor;

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public boolean writeUserDictionary(
                org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage dictionary) {
            return true;
        }
        @Override public String error() { return ""; }
        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            if (input.getType() == ProtoCommands.Input.CommandType.CREATE_SESSION) {
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(ProtoCommands.Output.newBuilder().setId(7)).build();
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && !input.getKey().hasSpecialKey()) {
                if (failNextSendKey) {
                    failNextSendKey = false;
                    return null;
                }
                current = current + input.getKey().getKeyString();
                cursor = current.codePointCount(0, current.length());
                return preeditCommand(input, nextPreeditValue, nextPreeditKey, 1);
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && input.getKey().getSpecialKey()
                            == ProtoCommands.KeyEvent.SpecialKey.SPACE) {
                current = "かん";
                return preeditCommand(input, nextPreeditValue, nextPreeditKey, 1);
            }
            return ProtoCommands.Command.newBuilder().setInput(input)
                    .setOutput(ProtoCommands.Output.newBuilder()).build();
        }
    }

    private static final class RestoringTransport implements ImeTransport {
        final List<ProtoCommands.Input> inputs = new ArrayList<>();
        boolean failNextSendKey;
        boolean invalidated;
        boolean sawUpdateComposition;
        String lastRestoredReading = "";
        String current = "";
        int sessionId = 7;

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public boolean writeUserDictionary(
                org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage dictionary) {
            return true;
        }
        @Override public String error() { return ""; }

        void invalidateSession() { invalidated = true; }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            inputs.add(input);
            if (input.getType() == ProtoCommands.Input.CommandType.CREATE_SESSION) {
                invalidated = false;
                sessionId++;
                return ProtoCommands.Command.newBuilder().setInput(input)
                        .setOutput(ProtoCommands.Output.newBuilder().setId(sessionId)).build();
            }
            if (invalidated
                    && input.getType() == ProtoCommands.Input.CommandType.SEND_KEY) {
                // Simulate a dead session id: fail once, then mark for recreation.
                // Controller invalidates and recreates on the next ensureSession.
                return null;
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND
                    && input.getCommand().getType()
                            == ProtoCommands.SessionCommand.CommandType.UPDATE_COMPOSITION) {
                sawUpdateComposition = true;
                lastRestoredReading =
                        input.getCommand().getCompositionEvents(0).getCompositionString();
                current = lastRestoredReading;
                int cursor = current.codePointCount(0, current.length());
                // After UPDATE, Mozc cursor goes to end; honor MOVE_CURSOR later.
                return preeditCommand(input, current, current, cursor);
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_COMMAND
                    && input.getCommand().getType()
                            == ProtoCommands.SessionCommand.CommandType.MOVE_CURSOR) {
                int cursor = input.getCommand().getCursorPosition();
                return preeditCommand(input, current, current, cursor);
            }
            if (input.getType() == ProtoCommands.Input.CommandType.SEND_KEY
                    && !input.getKey().hasSpecialKey()) {
                if (failNextSendKey) {
                    failNextSendKey = false;
                    invalidated = true;
                    return null;
                }
                current = current + input.getKey().getKeyString();
                int cursor = current.codePointCount(0, current.length());
                return preeditCommand(input, current, current, cursor);
            }
            return ProtoCommands.Command.newBuilder().setInput(input)
                    .setOutput(ProtoCommands.Output.newBuilder()).build();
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
