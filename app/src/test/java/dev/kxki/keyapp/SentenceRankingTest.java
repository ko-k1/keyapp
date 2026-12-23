package dev.kxki.keyapp;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage;

import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.rerank.Phrase;
import dev.kxki.keyapp.rerank.SentenceRanker;
import dev.kxki.keyapp.userdict.UserDictionaryEntry;
import dev.kxki.keyapp.userdict.UserDictionaryProvider;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** KAI-16: a better choice among Mozc's phrases, without getting in the way of typing. */
public final class SentenceRankingTest {
    private static final String READING = "はしをわたる";
    private static final int[] BRIDGE = {1, 0};

    private final Mozc mozc = new Mozc();
    private final Ranker ranker = new Ranker();
    private final Listener listener = new Listener();
    private JapaneseImeController controller = controller(Runnable::run);

    private JapaneseImeController controller(Executor serial, UserDictionaryEntry... words) {
        return new JapaneseImeController(mozc, listener, serial, Runnable::run,
                new UserDictionaryProvider() {
                    @Override public List<UserDictionaryEntry> entries() { return Arrays.asList(words); }
                    @Override public boolean add(String reading, String word) { return false; }
                }, ranker);
    }

    private void type(String reading) {
        for (char kana : reading.toCharArray()) controller.kana(String.valueOf(kana));
    }

    private void open(boolean isPrivate) {
        controller.begin(isPrivate);
        controller.setJapanese(true);
    }

    @Test public void betterSentenceLeadsAndIsCommittedThroughMozc() {
        open(false);
        type(READING);
        assertEquals(Arrays.asList("箸を渡る", READING), listener.shown());
        ranker.answer(BRIDGE);
        assertEquals(Arrays.asList("橋を渡る", "箸を渡る", READING), listener.shown());
        assertEquals("the text itself is not touched", READING, listener.composing);

        controller.selectCandidate(listener.state.candidates.get(0).id);
        assertEquals("橋を渡る", listener.committed);
        assertEquals("Mozc learns it", Arrays.asList("橋を渡る"), mozc.submitted);
    }

    @Test public void spaceStartsWithTheBetterChoice() {
        open(false);
        type(READING);
        ranker.answer(BRIDGE);
        controller.space(true);
        assertEquals("橋を渡る", listener.composing);
        assertEquals("first phrase in focus", Arrays.asList("箸を", "橋を", "端を"), listener.shown());
        assertTrue(listener.state.candidates.get(1).focused);
        controller.enter();
        assertEquals("橋を渡る", listener.committed);
    }

    @Test public void focusReturnsAfterAChangeFurtherBack() {
        open(false);
        type(READING);
        ranker.answer(0, 1);
        controller.space(true);
        assertEquals("箸を渉る", listener.composing);
        assertEquals(Arrays.asList("箸を", "橋を", "端を"), listener.shown());
    }

    @Test public void agreementChangesNothing() {
        open(false);
        type(READING);
        int states = listener.states;
        ranker.answer(0, 0);
        assertEquals(states, listener.states);
        controller.space(true);
        assertEquals("箸を渡る", listener.composing);
    }

    @Test public void answersForAnotherTextOrDuringConversionAreDropped() {
        open(false);
        type(READING);
        Consumer<int[]> outdated = ranker.answer;
        controller.kana("と");
        outdated.accept(BRIDGE);
        assertFalse(listener.shown().contains("橋を渡る"));

        controller.backspace(true);
        Consumer<int[]> late = ranker.answer;
        controller.space(true);
        List<String> converting = listener.shown();
        late.accept(BRIDGE);
        assertEquals(converting, listener.shown());
        assertEquals("箸を渡る", listener.composing);
    }

    @Test public void aListThatIsAlreadyInUseDoesNotChange() throws Exception {
        open(false);
        type(READING);
        Thread.sleep(220);
        ranker.answer(BRIDGE);
        assertEquals(Arrays.asList("箸を渡る", READING), listener.shown());
    }

    @Test public void aWordOfTheUserIsNotReplacedByOneTheyNeverUsed() {
        mozc.history.add("箸を");
        open(false);
        type(READING);
        int asked = ranker.requests;
        ranker.answer(BRIDGE);
        assertEquals("nothing shown yet", Arrays.asList("箸を渡る", READING), listener.shown());
        assertEquals(asked + 1, ranker.requests);
        assertEquals("the other phrase is still open", 1, ranker.phrases.get(0).size());
        assertEquals(3, ranker.phrases.get(1).size() + 1);
        ranker.answer(0, 1);
        assertEquals("箸を渉る", listener.shown().get(0));
    }

    @Test public void amongWordsOfTheUserTheContextDecides() {
        mozc.history.addAll(Arrays.asList("箸を", "橋を"));
        mozc.typed.put("はしを", Arrays.asList("箸を", "橋を"));
        open(false);
        type(READING);
        ranker.answer(BRIDGE);
        assertEquals("端を is out", 2, ranker.phrases.get(0).size());
        ranker.answer(BRIDGE);
        assertEquals("橋を渡る", listener.shown().get(0));
    }

    /** 規久知さん must not turn into 菊池さん. */
    @Test public void registeredWordsAreNeverReplaced() {
        controller = controller(Runnable::run, new UserDictionaryEntry("はし", "箸"));
        open(false);
        type(READING);
        assertEquals(1, ranker.phrases.get(0).size());
        assertEquals(2, ranker.phrases.get(1).size());

        controller = controller(Runnable::run, new UserDictionaryEntry("はし", "箸"),
                new UserDictionaryEntry("わたる", "渡る"));
        open(false);
        int asked = ranker.requests;
        type(READING);
        assertEquals("nothing left to choose", asked, ranker.requests);

        controller = controller(Runnable::run, new UserDictionaryEntry("はし", "端"));
        open(false);
        type(READING);
        assertEquals("Mozc did not take the word itself", 3, ranker.phrases.get(0).size());
        open(true);
        type(READING);
        assertEquals("private fields know no user words", 3, ranker.phrases.get(0).size());
    }

    @Test public void aSentenceTheUserTypedBeforeStaysInFront() {
        mozc.history.add("箸を渡る");
        open(false);
        type(READING);
        ranker.answer(BRIDGE);
        assertEquals(Arrays.asList("箸を渡る", "橋を渡る", READING), listener.shown());
    }

    @Test public void completionsOfASingleWordStay() {
        mozc.typed.put("わたる", Arrays.asList("渡る世間", "わたる"));
        open(false);
        type("わたる");
        ranker.answer(1);
        assertEquals(Arrays.asList("渡る世間", "わたる"), listener.shown());
    }

    @Test public void whatWasShownIsCommittedEvenIfMozcSplitsDifferentlyNow() {
        open(false);
        type(READING);
        ranker.answer(BRIDGE);
        mozc.phrases.put(READING, new String[][] {{READING, "箸を渡る"}});
        controller.selectCandidate(listener.state.candidates.get(0).id);
        assertEquals("橋を渡る", listener.committed);
        assertEquals("", listener.composing);
        type("わたる");
        assertEquals("わたる", listener.composing);
    }

    @Test public void onlyOwnTextOfThisFieldIsContextAndNoneInPrivate() {
        open(false);
        type(READING);
        controller.enter();
        type(READING);
        assertEquals(READING, ranker.context);

        controller.moveCursor(1, 0); // composing: the cursor stays inside
        assertEquals(READING, ranker.context);
        controller.enter();
        controller.moveCursor(-1, 0);
        type(READING);
        assertEquals("another place in the text", "", ranker.context);
        controller.enter();

        controller.begin(false);
        controller.setJapanese(true);
        type(READING);
        assertEquals("another field", "", ranker.context);

        open(true);
        type(READING);
        controller.enter();
        type(READING);
        assertEquals("private field", "", ranker.context);
    }

    @Test public void leavingAFieldDropsTypedText() {
        open(false);
        type(READING);
        ranker.isForgotten = false;
        controller.abandon();
        assertTrue(ranker.isForgotten);
    }

    @Test public void waitingKeysComeFirst() {
        ArrayDeque<Runnable> queued = new ArrayDeque<>();
        controller = controller(queued::add);
        open(false);
        type(READING);
        while (!queued.isEmpty()) queued.poll().run();
        assertEquals("only the last of the waiting keys", 1, ranker.requests);
    }

    @Test public void aBrokenReaderDoesNotDisturbTyping() {
        mozc.refusesSecondSession = true;
        open(false);
        type(READING);
        assertEquals(0, ranker.requests);
        assertEquals(READING, listener.composing);
        controller.space(true);
        assertEquals("箸を渡る", listener.composing);
    }

    @Test public void readingAheadLeavesTheCompositionAndLearningAlone() {
        open(false);
        type(READING);
        ranker.answer(0, 0);
        assertEquals(READING, mozc.sessions.get(1L).reading);
        assertFalse(mozc.sessions.get(1L).isConverting);
        assertTrue(mozc.submitted.isEmpty());
        assertArrayEquals(new Object[] {"はしを", "わたる"},
                new Object[] {ranker.phrases.get(0).reading, ranker.phrases.get(1).reading});
    }

    /** Answers when told to. */
    private static final class Ranker implements SentenceRanker {
        int requests;
        String context;
        List<Phrase> phrases;
        Consumer<int[]> answer;
        boolean isForgotten;

        @Override public void prepare() {}
        @Override public boolean isAvailable() { return true; }
        @Override public void rank(String context, List<Phrase> phrases, Consumer<int[]> answer) {
            requests++;
            this.context = context;
            this.phrases = phrases;
            this.answer = answer;
        }
        @Override public void forget() { isForgotten = true; }
        @Override public void close() {}
        void answer(int... choice) { answer.accept(choice); }
    }

    /** As much of Mozc as conversion by phrase needs. */
    private static final class Mozc implements ImeTransport {
        static final class Session {
            String reading = "";
            boolean isConverting;
            int focus;
            int[] choice;
        }

        /** Reading to phrases; each phrase is its reading and what it may become. */
        final Map<String, String[][]> phrases = new HashMap<>();
        final Map<String, List<String>> typed = new HashMap<>();
        final Set<String> history = new HashSet<>();
        final Map<Long, Session> sessions = new HashMap<>();
        final List<String> submitted = new ArrayList<>();
        boolean refusesSecondSession;

        Mozc() {
            String[] bridge = {"はしを", "箸を", "橋を", "端を"};
            String[] cross = {"わたる", "渡る", "渉る"};
            phrases.put(READING, new String[][] {bridge, cross});
            phrases.put("わたる", new String[][] {cross});
            phrases.put("はしを", new String[][] {bridge});
        }

        private String[][] split(String reading) {
            return phrases.getOrDefault(reading, new String[][] {{reading, reading}});
        }

        private String text(Session session) {
            StringBuilder text = new StringBuilder();
            String[][] split = split(session.reading);
            for (int i = 0; i < split.length; i++) text.append(split[i][1 + session.choice[i]]);
            return text.toString();
        }

        private void convert(Session session) {
            session.isConverting = true;
            session.focus = 0;
            session.choice = new int[split(session.reading).length];
        }

        @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
            ProtoCommands.Input input = command.getInput();
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
            Session session = sessions.get(input.getId());
            switch (input.getType()) {
                case CREATE_SESSION:
                    if (refusesSecondSession && !sessions.isEmpty()) return failed(input);
                    long id = sessions.size() + 1;
                    sessions.put(id, new Session());
                    output.setId(id);
                    break;
                case DELETE_SESSION:
                    sessions.remove(input.getId());
                    if (sessions.isEmpty()) submitted.clear();
                    break;
                case SEND_KEY:
                    if (session == null) return failed(input);
                    key(session, input.getKey());
                    show(session, output);
                    break;
                case SEND_COMMAND:
                    if (session == null) return failed(input);
                    if (!command(session, input.getCommand(), output)) show(session, output);
                    break;
                default:
                    break;
            }
            return ProtoCommands.Command.newBuilder().setInput(input).setOutput(output).build();
        }

        private static ProtoCommands.Command failed(ProtoCommands.Input input) {
            return ProtoCommands.Command.newBuilder().setInput(input)
                    .setOutput(ProtoCommands.Output.newBuilder()
                            .setErrorCode(ProtoCommands.Output.ErrorCode.SESSION_FAILURE)).build();
        }

        private void key(Session session, ProtoCommands.KeyEvent key) {
            if (!key.hasSpecialKey()) {
                session.reading += key.getKeyString();
                return;
            }
            switch (key.getSpecialKey()) {
                case SPACE:
                    if (!session.isConverting) convert(session);
                    else session.choice[session.focus]++;
                    break;
                case RIGHT: session.focus++; break;
                case LEFT: session.focus--; break;
                case BACKSPACE:
                    session.reading = session.reading.substring(0, session.reading.length() - 1);
                    break;
                default: throw new AssertionError(key);
            }
        }

        /** @return true when the composition is over */
        private boolean command(Session session, ProtoCommands.SessionCommand command,
                ProtoCommands.Output.Builder output) {
            switch (command.getType()) {
                case UPDATE_COMPOSITION:
                    session.reading = command.getCompositionEvents(0).getCompositionString();
                    session.isConverting = false;
                    return false;
                case HIGHLIGHT_CANDIDATE:
                    session.choice[session.focus] = command.getId();
                    return false;
                case SUBMIT:
                    String text = session.isConverting ? text(session) : session.reading;
                    submitted.add(text);
                    output.setResult(ProtoCommands.Result.newBuilder().setValue(text)
                            .setType(ProtoCommands.Result.ResultType.STRING));
                    // fall through
                case REVERT:
                    session.reading = "";
                    session.isConverting = false;
                    return true;
                default:
                    return false;
            }
        }

        private void show(Session session, ProtoCommands.Output.Builder output) {
            if (session.reading.isEmpty()) return;
            ProtoCommands.Preedit.Builder preedit = ProtoCommands.Preedit.newBuilder();
            ProtoCandidateWindow.CandidateList.Builder list =
                    ProtoCandidateWindow.CandidateList.newBuilder();
            String[][] split = split(session.reading);
            if (session.isConverting) {
                for (int i = 0; i < split.length; i++) {
                    preedit.addSegment(segment(split[i][0], split[i][1 + session.choice[i]]));
                }
                preedit.setCursor(text(session).length());
                String[] focused = split[session.focus];
                for (int i = 1; i < focused.length; i++) list.addCandidates(word(i - 1, focused[i]));
                list.setFocusedIndex(session.choice[session.focus]);
            } else {
                preedit.addSegment(segment(session.reading, session.reading))
                        .setCursor(session.reading.length());
                StringBuilder first = new StringBuilder();
                for (String[] phrase : split) first.append(phrase[1]);
                List<String> words = typed.getOrDefault(session.reading,
                        Arrays.asList(first.toString(), session.reading));
                for (int i = 0; i < words.size(); i++) list.addCandidates(word(i, words.get(i)));
            }
            output.setPreedit(preedit).setAllCandidateWords(list);
        }

        private ProtoCandidateWindow.CandidateWord word(int id, String value) {
            ProtoCandidateWindow.CandidateWord.Builder word =
                    ProtoCandidateWindow.CandidateWord.newBuilder().setId(id).setIndex(id).setValue(value);
            if (history.contains(value)) {
                word.addAttributes(ProtoCandidateWindow.CandidateAttribute.USER_HISTORY);
            }
            return word.build();
        }

        private static ProtoCommands.Preedit.Segment segment(String key, String value) {
            return ProtoCommands.Preedit.Segment.newBuilder().setKey(key).setValue(value)
                    .setValueLength(value.length())
                    .setAnnotation(ProtoCommands.Preedit.Segment.Annotation.UNDERLINE).build();
        }

        @Override public boolean open() { return true; }
        @Override public boolean isAvailable() { return true; }
        @Override public boolean clearLearning() { return true; }
        @Override public boolean writeUserDictionary(UserDictionaryStorage dictionary) { return true; }
        @Override public String error() { return ""; }
    }

    private static final class Listener implements ImeListener {
        String composing = "";
        String committed = "";
        ImeState state;
        int states;

        List<String> shown() {
            List<String> values = new ArrayList<>();
            for (ImeCandidate candidate : state.candidates) values.add(candidate.value);
            return values;
        }

        @Override public void onCommit(long token, String text) { committed = text; }
        @Override public void onComposing(long token, String text, int cursor) { composing = text; }
        @Override public void onFinishComposing(long token) { composing = ""; }
        @Override public void onDeleteBefore(long token, int length) {}
        @Override public void onDeleteRange(long token, DeleteRange range) {}
        @Override public void onBackspace(long token) {}
        @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {}
        @Override public void onEditorAction(long token) {}
        @Override public void onState(long token, ImeState next) { state = next; states++; }
    }
}
