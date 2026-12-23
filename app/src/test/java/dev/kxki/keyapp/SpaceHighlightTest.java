package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.userdict.UserDictionaryEntry;
import dev.kxki.keyapp.userdict.UserDictionaryProvider;

import java.util.Arrays;
import java.util.List;

/** Space steps through the candidates; the highlighted one has to be the word in the text. */
public final class SpaceHighlightTest {
    private final Engine engine = new Engine();
    private final Recorder editor = new Recorder();

    @Test public void highlightFollowsSpace() {
        JapaneseImeController controller = typed(false);
        assertEquals(-1, focusedIndex());
        assertHighlightStepsThroughEveryWord(controller);
    }

    @Test public void highlightFollowsSpaceInPrivateMode() {
        JapaneseImeController controller = typed(true);
        assertEquals(-1, focusedIndex());
        assertHighlightStepsThroughEveryWord(controller);
    }

    @Test public void tappingAWordInPrivateModeCommitsThatWord() {
        assertTapCommitsTheTappedWord(typed(true), 1);

        JapaneseImeController controller = typed(true);
        controller.space(true);
        assertTapCommitsTheTappedWord(controller, 2);
    }

    @Test public void tappingATransliterationCommitsIt() {
        for (boolean isPrivate : new boolean[] {false, true}) {
            JapaneseImeController controller = typed(isPrivate);
            controller.space(true);
            assertTapCommitsTheTappedWord(controller, Engine.CONVERTED.length - 1);
        }
    }

    @Test public void highlightDoesNotJumpAroundAUserWord() {
        // Listed first while typing, but only third in the order that space follows.
        JapaneseImeController controller = typed(false, new UserDictionaryEntry("かんじ", "幹事"));
        assertEquals("幹事", editor.state.candidates.get(0).value);

        assertHighlightStepsThroughEveryWord(controller);
        assertEquals("辞書", editor.state.candidates.get(2).label);
        assertEquals("", editor.state.candidates.get(1).label);
    }

    @Test public void aUserWordThatSpaceCannotReachStaysSelectable() {
        JapaneseImeController controller = typed(false, new UserDictionaryEntry("かんじる", "KANJIRU"));
        assertEquals("KANJIRU", editor.state.candidates.get(0).value);

        controller.space(true);
        assertEquals(0, focusedIndex());
        List<ImeCandidate> shown = editor.state.candidates;
        assertEquals(Engine.CONVERTED.length + 1, shown.size());
        ImeCandidate last = shown.get(shown.size() - 1);
        assertEquals("KANJIRU", last.value);
        controller.selectCandidate(last.id);
        assertEquals("KANJIRU", editor.committed);
    }

    private void assertHighlightStepsThroughEveryWord(JapaneseImeController controller) {
        for (int press = 0; press <= Engine.CONVERTED.length; press++) {
            controller.space(true);
            int focused = focusedIndex();
            assertEquals("chip after space " + (press + 1),
                    press % Engine.CONVERTED.length, focused);
            assertEquals(editor.composing, editor.state.candidates.get(focused).value);
        }
    }

    private void assertTapCommitsTheTappedWord(JapaneseImeController controller, int index) {
        ImeCandidate tapped = editor.state.candidates.get(index);
        controller.selectCandidate(tapped.id);
        assertEquals(tapped.value, editor.committed);
    }

    private int focusedIndex() {
        int focused = -1;
        for (int i = 0; i < editor.state.candidates.size(); i++) {
            if (!editor.state.candidates.get(i).focused) continue;
            assertEquals("two highlighted words", -1, focused);
            focused = i;
        }
        return focused;
    }

    private JapaneseImeController typed(boolean isPrivate, UserDictionaryEntry... words) {
        JapaneseImeController controller = new JapaneseImeController(
                engine, editor, Runnable::run, Runnable::run, dictionary(words));
        controller.begin(isPrivate);
        controller.setJapanese(true);
        controller.kana("かんじ");
        assertTrue(editor.state.candidates.size() >= Engine.SUGGESTED.length);
        return controller;
    }

    private static UserDictionaryProvider dictionary(UserDictionaryEntry... words) {
        return new UserDictionaryProvider() {
            @Override public List<UserDictionaryEntry> entries() { return Arrays.asList(words); }
            @Override public boolean add(String reading, String word) { return false; }
        };
    }

    /**
     * Answers like the bundled Mozc: nothing is focused while typing; space
     * converts to another list with other ids and focuses a word of it; the
     * candidate window is missing after the first space; the incognito list
     * keeps the words of the last typed key and knows no focus.
     */
    private static final class Engine implements ImeTransport {
        static final String[] SUGGESTED = {"感じ", "漢字", "幹事", "感じる", "かんじ"};
        static final String[] CONVERTED = {"感じ", "漢字", "幹事", "監事", "ｶﾝｼﾞ"};
        /** Transliterations have negative ids. */
        private static final int[] CONVERTED_IDS = {0, 2, 3, 4, -11};
        private static final String[] INCOGNITO = {"感じ", "感じる", "漢字", "幹事", "かんじ"};

        /** Index in {@link #CONVERTED}, or -1 while typing. */
        private int focused = -1;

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
            ProtoCommands.Output.Builder output = ProtoCommands.Output.newBuilder();
            switch (input.getType()) {
                case CREATE_SESSION:
                    output.setId(7);
                    break;
                case SEND_KEY:
                    boolean space = input.getKey().getSpecialKey()
                            == ProtoCommands.KeyEvent.SpecialKey.SPACE;
                    focused = space ? (focused + 1) % CONVERTED.length : -1;
                    compose(output, input.getRequest().getIsIncognitoMode());
                    break;
                case SEND_COMMAND:
                    if (input.getCommand().getType()
                            == ProtoCommands.SessionCommand.CommandType.SUBMIT_CANDIDATE) {
                        output.setResult(ProtoCommands.Result.newBuilder()
                                .setType(ProtoCommands.Result.ResultType.STRING)
                                .setValue(word(input.getCommand().getId())));
                    }
                    break;
                default:
                    break;
            }
            return ProtoCommands.Command.newBuilder().setInput(input).setOutput(output).build();
        }

        private String word(int id) {
            if (focused < 0) return SUGGESTED[id];
            for (int i = 0; i < CONVERTED.length; i++) {
                if (CONVERTED_IDS[i] == id) return CONVERTED[i];
            }
            throw new AssertionError("Not a converted word: " + id);
        }

        private void compose(ProtoCommands.Output.Builder output, boolean incognito) {
            boolean converting = focused >= 0;
            String visible = converting ? CONVERTED[focused] : "かんじ";
            output.setPreedit(ProtoCommands.Preedit.newBuilder()
                    .setCursor(visible.length())
                    .addSegment(ProtoCommands.Preedit.Segment.newBuilder()
                            .setAnnotation(converting
                                    ? ProtoCommands.Preedit.Segment.Annotation.HIGHLIGHT
                                    : ProtoCommands.Preedit.Segment.Annotation.UNDERLINE)
                            .setKey("かんじ").setValue(visible).setValueLength(visible.length())));

            String[] words = converting ? CONVERTED : SUGGESTED;
            ProtoCandidateWindow.CandidateList.Builder all =
                    ProtoCandidateWindow.CandidateList.newBuilder();
            for (int i = 0; i < words.length; i++) {
                all.addCandidates(candidate(converting ? CONVERTED_IDS[i] : i, i, words[i]));
            }
            if (converting) all.setFocusedIndex(focused);
            output.setAllCandidateWords(all);
            if (incognito) {
                ProtoCandidateWindow.CandidateList.Builder typed =
                        ProtoCandidateWindow.CandidateList.newBuilder();
                for (int i = 0; i < INCOGNITO.length; i++) {
                    typed.addCandidates(candidate(i, i, INCOGNITO[i]));
                }
                output.setIncognitoCandidateWords(typed);
            }
            if (focused == 0) return;
            ProtoCandidateWindow.CandidateWindow.Builder window =
                    ProtoCandidateWindow.CandidateWindow.newBuilder()
                            .setSize(words.length).setPosition(0);
            for (int i = 0; i < words.length; i++) {
                window.addCandidate(ProtoCandidateWindow.CandidateWindow.Candidate.newBuilder()
                        .setIndex(i).setId(converting ? CONVERTED_IDS[i] : i).setValue(words[i]));
            }
            if (converting) window.setFocusedIndex(focused);
            output.setCandidateWindow(window);
        }

        private static ProtoCandidateWindow.CandidateWord.Builder candidate(
                int id, int index, String value) {
            return ProtoCandidateWindow.CandidateWord.newBuilder()
                    .setId(id).setIndex(index).setKey("かんじ").setValue(value);
        }
    }

    private static final class Recorder implements ImeListener {
        String composing = "";
        String committed = "";
        ImeState state;

        @Override public void onComposing(long token, String text, int cursor) { composing = text; }
        @Override public void onCommit(long token, String text) { committed = text; }
        @Override public void onDeleteBefore(long token, int length) {}
        @Override public void onDeleteRange(long token, DeleteRange range) {}
        @Override public void onFinishComposing(long token) {}
        @Override public void onEditorAction(long token) {}
        @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {}
        @Override public void onState(long token, ImeState next) { state = next; }
    }
}
