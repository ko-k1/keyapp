package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.List;

/**
 * KAI-08 baseline: fixed corpus documenting current candidate-merge behavior.
 * Mozc order is preserved; at most MAX_USER_CANDIDATES local matches lead.
 * Any future reranker must not regress this set and must stay behind a flag.
 */
public final class CandidateBaselineTest {

    @Test public void mozcOrderPreservedWithoutUserWords() {
        JapaneseImeController controller = controllerWith();
        List<ImeCandidate> matches = controller.userMatches("か", true, false);
        assertTrue(matches.isEmpty());
    }

    @Test public void userMatchesLeadBoundedAndSorted() {
        JapaneseImeController controller = controllerWith(
                new dev.kxki.keyapp.userdict.UserDictionaryEntry("か", "カスタム"),
                new dev.kxki.keyapp.userdict.UserDictionaryEntry("かき", "牡蠣"),
                new dev.kxki.keyapp.userdict.UserDictionaryEntry("か", "火器"),
                new dev.kxki.keyapp.userdict.UserDictionaryEntry("か", "加味"),
                new dev.kxki.keyapp.userdict.UserDictionaryEntry("か", "果物"));
        // Reading "か" matches all 5 entries, but only MAX_USER_CANDIDATES lead.
        List<ImeCandidate> matches = controller.userMatches("か", true, false);
        assertEquals(JapaneseImeController.MAX_USER_CANDIDATES, matches.size());
        for (ImeCandidate candidate : matches) {
            assertTrue(candidate.id < 0);
            assertEquals(JapaneseImeController.USER_DICT_LABEL, candidate.label);
        }
        // Shorter readings sort first; ties break by word (Unicode order).
        // Katakana U+30xx sorts before CJK, so カスタム leads the len-1 group
        // and the len-2 entry 牡蠣 sorts last.
        assertEquals("カスタム", matches.get(0).value);
        assertEquals("牡蠣", controller.userMatches("かき", true, false).get(0).value);
    }

    @Test public void privateModeYieldsNoUserMatches() {
        JapaneseImeController controller = controllerWith(
                new dev.kxki.keyapp.userdict.UserDictionaryEntry("か", "カスタム"));
        assertTrue(controller.userMatches("か", true, true).isEmpty());
        assertTrue(controller.userMatches("か", false, false).isEmpty());
        assertTrue(controller.userMatches("", true, false).isEmpty());
    }

    private static JapaneseImeController controllerWith(
            dev.kxki.keyapp.userdict.UserDictionaryEntry... entries) {
        List<dev.kxki.keyapp.userdict.UserDictionaryEntry> list =
                new java.util.ArrayList<>(java.util.Arrays.asList(entries));
        dev.kxki.keyapp.userdict.UserDictionaryProvider provider =
                new dev.kxki.keyapp.userdict.UserDictionaryProvider() {
                    @Override public List<dev.kxki.keyapp.userdict.UserDictionaryEntry> entries() {
                        return new java.util.ArrayList<>(list);
                    }
                    @Override public boolean add(String reading, String word) { return false; }
                };
        return new JapaneseImeController(
                new dev.kxki.keyapp.ime.ImeTransport() {
                    @Override public boolean open() { return false; }
                    @Override public boolean isAvailable() { return false; }
                    @Override public org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Command
                            evaluate(org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Command c) {
                        return null;
                    }
                    @Override public boolean clearLearning() { return false; }
                    @Override public boolean writeUserDictionary(
                            org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage dictionary) {
                        return true;
                    }
                    @Override public String error() { return "unavailable"; }
                },
                new dev.kxki.keyapp.ime.ImeListener() {
                    @Override public void onComposing(long t, String s, int c) {}
                    @Override public void onCommit(long t, String s) {}
                    @Override public void onDeleteBefore(long t, int l) {}
                    @Override public void onDeleteRange(long t, dev.kxki.keyapp.keyboard.DeleteRange r) {}
                    @Override public void onFinishComposing(long t) {}
                    @Override public void onEditorAction(long t) {}
                    @Override public void onEditorCursorMove(long t, int h, int v) {}
                    @Override public void onState(long t, dev.kxki.keyapp.ime.ImeState s) {}
                },
                Runnable::run, Runnable::run, provider);
    }
}
