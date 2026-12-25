package dev.kxki.keyapp.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Input.CommandType;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoConfig;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionary;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage;

import dev.kxki.keyapp.userdict.UserDictionaryEntry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SessionManagerTest {
    private static final List<UserDictionaryEntry> WORDS =
            Collections.singletonList(new UserDictionaryEntry("きーあぷ", "KeyApp"));

    /**
     * Like Mozc, remembers only the request given to SET_REQUEST, and reads the
     * user dictionary, and the learned history with it, only on a reload.
     */
    private static final class Engine implements ImeTransport {
        final List<ProtoCommands.Input> inputs = new ArrayList<>();
        boolean refuseRequests;
        boolean incognito;
        boolean refuseDictionary;
        CommandType refused;
        UserDictionaryStorage written = UserDictionaryStorage.getDefaultInstance();
        UserDictionaryStorage loaded = written;
        int unsaved;
        int lost;
        ProtoConfig.Config config = ProtoConfig.Config.getDefaultInstance();

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public boolean writeUserDictionary(UserDictionaryStorage dictionary) {
            if (refuseDictionary) return false;
            written = dictionary;
            return true;
        }
        @Override public String error() { return ""; }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            inputs.add(input);
            if (input.getType() == refused) return null;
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
                case RELOAD_AND_WAIT:
                    loaded = written;
                    lost += unsaved;
                    unsaved = 0;
                    break;
                case SYNC_DATA:
                    unsaved = 0;
                    break;
                case SEND_KEY:
                    if (!incognito) unsaved++;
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

        List<UserDictionary.Entry> words() {
            List<UserDictionary.Entry> words = new ArrayList<>();
            for (UserDictionary dictionary : loaded.getDictionariesList()) {
                words.addAll(dictionary.getEntriesList());
            }
            return words;
        }
    }

    private final Engine engine = new Engine();
    private final SessionManager sessions = new SessionManager(engine);

    @Test public void aFieldThatStartsPrivateIsPrivateInTheEngine() {
        assertTrue(sessions.ensureSession(1, true, () -> WORDS));
        assertTrue(engine.incognito);
        assertTrue(engine.words().isEmpty());
    }

    @Test public void leftOutParticlesAreExpectedInEveryField() {
        assertTrue(sessions.ensureSession(1, false, () -> WORDS));
        assertTrue(sessions.applyPrivacy(true, WORDS));
        int requests = 0;
        for (ProtoCommands.Input input : engine.inputs) {
            if (input.getType() != CommandType.SET_REQUEST) continue;
            requests++;
            assertEquals(1000, input.getRequest().getDecoderExperimentParams()
                    .getParticleOmissionTransitionCostBonus());
        }
        assertEquals(2, requests);
    }

    @Test public void theNextNormalFieldLearnsAgain() {
        sessions.ensureSession(1, true, () -> WORDS);
        sessions.deleteSession();
        assertTrue(sessions.ensureSession(2, false, () -> WORDS));
        assertFalse(engine.incognito);
        assertEquals(1, engine.words().size());
        UserDictionary.Entry word = engine.words().get(0);
        assertEquals("きーあぷ", word.getKey());
        assertEquals("KeyApp", word.getValue());
        assertEquals(UserDictionary.PosType.NOUN, word.getPos());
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
        assertEquals(1, engine.count(CommandType.RELOAD_AND_WAIT));
        assertEquals(ProtoConfig.Config.SessionKeymap.MOBILE, engine.config.getSessionKeymap());
    }

    @Test public void settingsThatDidNotArriveAreSentAgain() {
        for (CommandType lost : Arrays.asList(CommandType.GET_CONFIG, CommandType.SET_CONFIG)) {
            engine.refused = lost;
            sessions.ensureSession(1, false, () -> WORDS);
            sessions.deleteSession();
            assertFalse(engine.config.hasSessionKeymap());
        }
        engine.refused = null;
        sessions.ensureSession(2, false, () -> WORDS);
        assertEquals(ProtoConfig.Config.SessionKeymap.MOBILE, engine.config.getSessionKeymap());
    }

    @Test public void turningPrivateTakesTheWordsAwayAndKeepsWhatWasLearned() {
        sessions.ensureSession(1, false, () -> WORDS);
        sessions.insert("か");
        assertTrue(sessions.applyPrivacy(true, WORDS));
        assertTrue(engine.words().isEmpty());
        assertEquals(0, engine.lost);

        sessions.applyPrivacy(false, WORDS);
        assertEquals(1, engine.words().size());
    }

    @Test public void wordsThatCouldNotBeWrittenAreTriedAgain() {
        engine.refuseDictionary = true;
        assertTrue(sessions.ensureSession(1, false, () -> WORDS));
        assertEquals(0, engine.count(CommandType.RELOAD_AND_WAIT));

        engine.refuseDictionary = false;
        sessions.applyPrivacy(false, WORDS);
        assertEquals(1, engine.words().size());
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
