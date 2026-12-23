package dev.kxki.keyapp.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Input.CommandType;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoConfig;

import dev.kxki.keyapp.userdict.UserDictionaryEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SessionManagerTest {
    private static final List<UserDictionaryEntry> WORDS =
            Collections.singletonList(new UserDictionaryEntry("きーあぷ", "KeyApp"));

    /** Like Mozc, remembers only the request given to SET_REQUEST. */
    private static final class Engine implements ImeTransport {
        final List<ProtoCommands.Input> inputs = new ArrayList<>();
        boolean refuseRequests;
        boolean incognito;
        ProtoConfig.Config config = ProtoConfig.Config.getDefaultInstance();

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public String error() { return ""; }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            inputs.add(input);
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder().setId(5);
            switch (input.getType()) {
                case SET_REQUEST:
                    if (refuseRequests) {
                        output.setErrorCode(ProtoCommands.Output.ErrorCode.SESSION_FAILURE);
                    } else {
                        incognito = input.getRequest().getIsIncognitoMode();
                    }
                    break;
                case GET_CONFIG:
                    output.setConfig(config);
                    break;
                case SET_CONFIG:
                    config = input.getConfig();
                    break;
                case SEND_KEY:
                    output.setResult(ProtoCommands.Result.newBuilder()
                            .setType(ProtoCommands.Result.ResultType.STRING).setValue("x"));
                    break;
                default:
                    break;
            }
            return ProtoCommands.Command.newBuilder().setInput(input).setOutput(output).build();
        }

        int count(CommandType type) {
            int count = 0;
            for (ProtoCommands.Input input : inputs) if (input.getType() == type) count++;
            return count;
        }

        ProtoCommands.Input last(CommandType type) {
            for (int i = inputs.size() - 1; i >= 0; i--) {
                if (inputs.get(i).getType() == type) return inputs.get(i);
            }
            throw new AssertionError("Missing " + type);
        }
    }

    private final Engine engine = new Engine();
    private final SessionManager sessions = new SessionManager(engine);

    @Test public void aFieldThatStartsPrivateIsPrivateInTheEngine() {
        assertTrue(sessions.ensureSession(1, true, () -> WORDS));
        assertTrue(engine.incognito);
        assertEquals("", engine.last(CommandType.IMPORT_USER_DICTIONARY)
                .getUserDictionaryImportData().getData());
    }

    @Test public void theNextNormalFieldLearnsAgain() {
        sessions.ensureSession(1, true, () -> WORDS);
        sessions.deleteSession();
        assertTrue(sessions.ensureSession(2, false, () -> WORDS));
        assertFalse(engine.incognito);
        assertTrue(engine.last(CommandType.IMPORT_USER_DICTIONARY)
                .getUserDictionaryImportData().getData().contains("きーあぷ\tKeyApp\t"));
    }

    @Test public void withoutConfirmedPrivacyThereIsNoSession() {
        engine.refuseRequests = true;
        assertFalse(sessions.ensureSession(1, true, () -> WORDS));
        assertEquals(0, engine.count(CommandType.CREATE_SESSION));
        assertTrue(sessions.ensureSession(1, false, () -> WORDS));
    }

    @Test public void settingsAreSentOnceNotPerField() {
        for (int field = 1; field <= 5; field++) {
            sessions.ensureSession(field, false, () -> WORDS);
            sessions.deleteSession();
        }
        assertEquals(1, engine.count(CommandType.GET_CONFIG));
        assertEquals(1, engine.count(CommandType.SET_CONFIG));
        assertEquals(1, engine.count(CommandType.SET_REQUEST));
        assertEquals(1, engine.count(CommandType.IMPORT_USER_DICTIONARY));
        assertEquals(ProtoConfig.Config.SessionKeymap.MOBILE, engine.config.getSessionKeymap());
    }

    @Test public void learningIsSavedOnlyAfterNormalTyping() {
        sessions.ensureSession(1, true, () -> WORDS);
        sessions.insert("か");
        sessions.saveLearning();
        assertEquals(0, engine.count(CommandType.SYNC_DATA));

        sessions.applyPrivacy(false, WORDS);
        sessions.insert("か");
        sessions.saveLearning();
        sessions.saveLearning();
        assertEquals(1, engine.count(CommandType.SYNC_DATA));
    }
}
