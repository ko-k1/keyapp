package dev.kxki.keyapp.english;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.inputmethod.InputConnection;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import dev.kxki.keyapp.ime.EditorTextCache;
import dev.kxki.keyapp.ime.FakeEditor;
import dev.kxki.keyapp.ime.ImeCandidate;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Typing through the real suggester and the shipped model into a fake editor. */
public final class EnglishTyperTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final EditorTextCache cache = new EditorTextCache();
    private final EnglishTyper.Options options = new EnglishTyper.Options();
    private FakeEditor editor;
    private EnglishTyper typer;
    private File learned;
    private List<ImeCandidate> bar = Collections.emptyList();
    private boolean latin = true;
    private boolean shifted;
    private long now = 10_000;

    private void open(String before) throws IOException {
        if (learned == null) learned = new File(folder.getRoot(), "learned.tsv");
        editor = new FakeEditor(before);
        cache.reset(editor.selectionStart, editor.selectionEnd);
        EnglishTyper[] self = new EnglishTyper[1];
        EnglishSuggester suggester = new EnglishSuggester(() -> {
            try (InputStream in = new FileInputStream("src/main/assets/english/en_US.model")) {
                return EnglishModel.read(in);
            }
        }, learned, (context, result) -> self[0].onSuggestions(context, result),
                Runnable::run, Runnable::run);
        typer = self[0] = new EnglishTyper(new EnglishTyper.Host() {
            @Override public InputConnection connection() { return editor.connection(); }
            @Override public boolean isLatinPanel() { return latin; }
            @Override public boolean isShifted() { return shifted; }
            @Override public void releaseShift() { shifted = false; }
            @Override public void showSuggestions(List<ImeCandidate> next) { bar = next; }
            @Override public void onTextChanged() {}
        }, cache, suggester);
        options.suggestions = true;
        typer.start(options);
        typer.onEditorMoved();
    }

    private void type(String text) {
        for (char c : text.toCharArray()) {
            now += 1000;
            if (c == ' ') typer.space(now); else typer.type(String.valueOf(c));
            cache.onSelectionChanged(editor.selectionStart, editor.selectionEnd);
        }
        assertEquals(0, editor.batchDepth);
    }

    private void pick(String word) {
        for (ImeCandidate candidate : bar) {
            if (!candidate.value.equals(word)) continue;
            typer.pick(candidate.id);
            cache.onSelectionChanged(editor.selectionStart, editor.selectionEnd);
            return;
        }
        throw new AssertionError(word + " is not offered: " + shown());
    }

    private String shown() {
        StringBuilder out = new StringBuilder();
        for (ImeCandidate candidate : bar) out.append(candidate.value).append(' ');
        return out.toString();
    }

    @Test public void pickingCompletesTheWordAndPredictsTheNext() throws IOException {
        open("");
        type("see you tomor");
        pick("tomorrow");
        assertEquals("see you tomorrow |", editor.toString());
        assertEquals(3, bar.size());
    }

    @Test public void pickingUsesUpOneShift() throws IOException {
        open("");
        shifted = true;
        typer.refresh();
        String first = bar.get(0).value;
        assertTrue(first, Character.isUpperCase(first.charAt(0)));
        pick(first);
        assertFalse(shifted);
        assertTrue(shown(), shown().chars().anyMatch(Character::isLowerCase)
                && bar.stream().anyMatch(word -> Character.isLowerCase(word.value.charAt(0))));
    }

    @Test public void typingNeverWaitsForTheApp() throws IOException {
        open("");
        type("h");
        int reads = editor.reads;
        type("ello there my friend");
        assertEquals(reads, editor.reads);
    }

    @Test public void theSpaceAfterAPickedWordMakesRoomForPunctuation() throws IOException {
        open("");
        type("tomor");
        pick("tomorrow");
        type(".");
        assertEquals("tomorrow.|", editor.toString());
    }

    @Test public void spaceAfterAPickedWordIsNotDoubled() throws IOException {
        open("");
        type("tomor");
        pick("tomorrow");
        type(" ");
        assertEquals("tomorrow |", editor.toString());
        type("x");
        assertEquals("tomorrow x|", editor.toString());
    }

    @Test public void pickingInFrontOfASpaceAddsNone() throws IOException {
        open("");
        editor.text.append(" next");
        type("tomor");
        pick("tomorrow");
        assertEquals("tomorrow| next", editor.toString());
    }

    @Test public void doubleSpaceMakesAPeriodOnlyWhenEnabled() throws IOException {
        open("done");
        typer.space(100);
        typer.space(250);
        assertEquals("done  |", editor.toString());
        options.doubleSpacePeriod = true;
        open("done");
        typer.space(100);
        typer.space(250);
        assertEquals("done. |", editor.toString());
    }

    @Test public void typosStayUnlessCorrectionIsOn() throws IOException {
        open("");
        type("teh cat");
        assertEquals("teh cat|", editor.toString());
    }

    @Test public void backspaceUndoesACorrectionForGood() throws IOException {
        options.autoCorrect = true;
        open("");
        type("teh");
        assertTrue(shown(), bar.get(1).focused && bar.get(1).value.equals("the"));
        assertEquals("“teh”", bar.get(0).value);
        type(" ");
        assertEquals("the |", editor.toString());
        typer.backspace();
        assertEquals("teh |", editor.toString());
        type("teh ");
        assertEquals("teh teh |", editor.toString());
    }

    @Test public void aTypoMadeOftenIsStillCorrected() throws IOException {
        open("");
        type("teh teh teh ");
        options.autoCorrect = true;
        type("teh ");
        assertEquals("teh teh teh the |", editor.toString());
    }

    @Test public void theTypedTextCanBeKeptWithOneTap() throws IOException {
        options.autoCorrect = true;
        open("");
        type("teh");
        pick("“teh”");
        assertEquals("teh |", editor.toString());
    }

    @Test public void addressesAndCodesAreNeverCorrected() throws IOException {
        options.autoCorrect = true;
        open("");
        for (String text : new String[] {"teh@mail.com ", "teh/teh ", "teh_teh ", "teh1 "}) {
            type(text);
        }
        assertEquals("teh@mail.com teh/teh teh_teh teh1 |", editor.toString());
    }

    @Test public void privateTypingIsNeitherLearnedNorRecalled() throws IOException {
        options.isPrivate = true;
        open("");
        type("kohari kohari kohari ");
        typer.beforeEnter();
        typer.save();
        assertFalse(learned.exists());

        options.isPrivate = false;
        open("");
        type("kohari kohari ");
        typer.save();
        assertTrue(learned.exists());
        type("koha");
        assertTrue(shown(), shown().contains("kohari"));

        options.isPrivate = true;
        open("");
        type("koha");
        assertFalse(shown(), shown().contains("kohari"));
    }

    /** How often {@code word} was learned, according to the file. */
    private int uses(String word) throws IOException {
        typer.save();
        if (!learned.exists()) return 0;
        for (String line : Files.readAllLines(learned.toPath(), StandardCharsets.UTF_8)) {
            String[] parts = line.split("\t");
            if (parts[0].equals("w") && parts[2].equals(word)) return Integer.parseInt(parts[1]);
        }
        return 0;
    }

    @Test public void aWordIsLearnedOnceHoweverItEnds() throws IOException {
        open("");
        type("see you tomor");
        pick("tomorrow");
        type(". ");
        assertEquals("see you tomorrow. |", editor.toString());
        assertEquals(1, uses("tomorrow"));
        assertEquals(1, uses("you"));

        // The space of a finished word is taken back for a comma.
        type("see");
        typer.space(now += 1000);
        typer.backspace();
        type(",");
        assertEquals(2, uses("see"));

        // Picked in front of a space, so that none was added.
        open(" and");
        editor.moveTo(0);
        cache.onSelectionChanged(0, 0);
        typer.onEditorMoved();
        type("tomor");
        pick("tomorrow");
        type(",");
        assertEquals("tomorrow,| and", editor.toString());
        assertEquals(2, uses("tomorrow"));
    }

    @Test public void theNextWordAndAChangedOneAreLearned() throws IOException {
        open("");
        type("tomor");
        pick("tomorrow");
        type("morning ");
        assertEquals(1, uses("morning"));
        type("mornings");
        type(" ");
        typer.backspace();
        typer.backspace();
        type(" ");
        assertEquals("tomorrow morning morning |", editor.toString());
        assertEquals(2, uses("morning"));
    }

    @Test public void theRestOfAReplacedWordIsNotLearned() throws IOException {
        open("the keyboard");
        editor.select(8, 12);
        cache.onSelectionChanged(8, 12);
        typer.onEditorMoved();
        type(" ");
        assertEquals("the keyb |", editor.toString());
        assertEquals(0, uses("keyb"));
    }

    @Test public void clearingForgetsWordsInMemoryAndOnDisk() throws IOException {
        open("");
        type("kohari kohari ");
        typer.save();
        EnglishSuggester.clearLearned(learned);
        type("koha");
        assertFalse(shown(), shown().contains("kohari"));
        typer.save();
        assertEquals(0, learned.length());
    }

    /** The copy written aside holds the same words as the file it was meant to replace. */
    @Test public void clearingAlsoForgetsAnUnfinishedSave() throws IOException {
        learned = folder.newFolder("learned.tsv"); // cannot be replaced by a file
        Files.createFile(new File(learned, "in-the-way").toPath());
        open("");
        type("kohari kohari ");
        typer.save();
        File aside = new File(learned.getPath() + ".new");
        assertFalse(aside.exists());
        Files.createFile(aside.toPath()); // as after a kill halfway
        EnglishSuggester.clearLearned(learned);
        assertFalse(aside.exists());
    }

    @Test public void learnedWordsSurviveARestart() throws IOException {
        open("");
        type("kohari kohari ");
        typer.save();
        open("");
        type("koha");
        assertTrue(shown(), shown().contains("kohari"));
    }

    @Test public void nothingIsOfferedInsideAWordOrOnJapanesePanels() throws IOException {
        open("hello");
        editor.moveTo(2);
        cache.onSelectionChanged(2, 2);
        typer.onEditorMoved();
        assertTrue(bar.isEmpty());
        latin = false;
        open("hel");
        assertTrue(bar.isEmpty());
    }

    /** The lock key and the settings start the typer anew while the cursor stays. */
    @Test public void nothingIsOfferedInsideAWordAfterARestart() throws IOException {
        open("hello");
        editor.moveTo(2);
        cache.onSelectionChanged(2, 2);
        typer.onEditorMoved();
        typer.start(options);
        typer.refresh();
        assertTrue(shown(), bar.isEmpty());
        assertEquals("he|llo", editor.toString());
    }

    /** Kana panels ask for no English words, so nobody looked behind the cursor yet. */
    @Test public void nothingIsOfferedInsideAWordThatWasTappedOnAnotherPanel() throws IOException {
        open("hello");
        latin = false;
        editor.moveTo(2);
        cache.onSelectionChanged(2, 2);
        typer.onEditorMoved();
        latin = true;
        typer.refresh();
        assertTrue(shown(), bar.isEmpty());

        editor.moveTo(5);
        cache.onSelectionChanged(5, 5);
        typer.onEditorMoved();
        assertFalse(bar.isEmpty());
    }

    @Test public void nothingIsOfferedWhenTheAppHidesItsText() throws IOException {
        open("hel");
        editor.mute = true;
        cache.reset(3, 3);
        typer.refresh();
        assertTrue(shown(), bar.isEmpty());
    }

    @Test public void aBarThatIsOutOfDateNeverReplacesText() throws IOException {
        open("");
        type("tomor");
        // The app rewrote its text without telling the keyboard yet.
        editor.text.setLength(0);
        editor.text.append("cleared");
        editor.moveTo(7);
        pick("tomorrow");
        assertEquals("cleared|", editor.toString());
    }

    @Test public void aMissingModelOnlyMeansNoSuggestions() throws IOException {
        open("");
        FakeEditor plain = editor;
        EnglishTyper[] self = new EnglishTyper[1];
        EnglishSuggester broken = new EnglishSuggester(() -> { throw new IOException("gone"); },
                learned, (context, result) -> self[0].onSuggestions(context, result),
                Runnable::run, Runnable::run);
        self[0] = new EnglishTyper(new EnglishTyper.Host() {
            @Override public InputConnection connection() { return plain.connection(); }
            @Override public boolean isLatinPanel() { return true; }
            @Override public boolean isShifted() { return false; }
            @Override public void releaseShift() {}
            @Override public void showSuggestions(List<ImeCandidate> next) { bar = next; }
            @Override public void onTextChanged() {}
        }, cache, broken);
        self[0].start(options);
        self[0].type("h");
        self[0].type("i");
        assertEquals("hi|", plain.toString());
        assertTrue(bar.isEmpty());
    }

    @Test public void aModelThatDidNotLoadIsTriedAgainWithTheLearnedWords() throws IOException {
        open("");
        type("kohari ");
        type("kohari ");
        typer.save();
        long[] seconds = {5};
        boolean[] isBroken = {true};
        int[] attempts = {0};
        List<String> offered = new ArrayList<>();
        EnglishSuggester suggester = new EnglishSuggester(() -> {
            attempts[0]++;
            if (isBroken[0]) throw new IOException("gone");
            try (InputStream in = new FileInputStream("src/main/assets/english/en_US.model")) {
                return EnglishModel.read(in);
            }
        }, learned, (context, result) -> {
            offered.clear();
            for (EnglishPredictor.Prediction word : result.predictions) offered.add(word.word);
        }, Runnable::run, Runnable::run, () -> seconds[0] * 1_000_000_000L);
        WordContext typed = WordContext.before("koha");

        suggester.request(typed, false, true);
        suggester.request(typed, false, true);
        assertEquals("not at every key", 1, attempts[0]);
        assertTrue(offered.toString(), offered.isEmpty());
        suggester.save(); // must not replace the words that nobody has read

        isBroken[0] = false;
        seconds[0] += 2;
        suggester.request(typed, false, true);
        assertEquals(2, attempts[0]);
        assertTrue(offered.toString(), offered.contains("kohari"));
        suggester.request(typed, false, true);
        assertEquals("loaded once", 2, attempts[0]);
    }
}
