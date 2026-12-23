package dev.kxki.keyapp.english;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Runs against the model that ships in the app. */
public final class EnglishPredictorTest {
    private static EnglishModel model;
    private final EnglishPredictor predictor = new EnglishPredictor(model);

    @BeforeClass public static void loadModel() throws IOException {
        try (InputStream in = new FileInputStream("src/main/assets/english/en_US.model")) {
            model = EnglishModel.read(in);
        }
    }

    private EnglishPredictor.Result predict(String before, PersonalLexicon personal) {
        WordContext context = WordContext.before(before);
        return predictor.predict(context.typed, context.older, context.newer, false, personal, 3);
    }

    private List<String> words(String before) { return words(predict(before, null)); }

    private static List<String> words(EnglishPredictor.Result result) {
        List<String> out = new ArrayList<>();
        for (EnglishPredictor.Prediction next : result.predictions) out.add(next.word);
        return out;
    }

    @Test public void completesTheWord() {
        assertTrue(words("I will see you tomor").contains("tomorrow"));
        assertTrue(words("hel").contains("hello"));
        assertTrue(words("I dont").contains("don't"));
    }

    @Test public void contextDecidesTheNextWord() {
        assertTrue(words("thank ").contains("you"));
        assertTrue(words("I am looking forward ").contains("to"));
    }

    @Test public void findsTheWordBehindATypo() {
        String[][] typos = {{"teh", "the"}, {"becuase", "because"},
                {"tomorow", "tomorrow"}, {"wprld", "world"}, {"recieve", "receive"}};
        for (String[] typo : typos) {
            assertTrue(typo[0] + " " + words(typo[0]), words(typo[0]).contains(typo[1]));
            assertEquals(typo[1], predict(typo[0], null).correction);
        }
    }

    @Test public void offersButDoesNotForceAnAmbiguousCorrection() {
        assertTrue(words("helo").contains("hello"));
        assertNull(predict("helo", null).correction); // "help" is just as likely
    }

    @Test public void leavesRealWordsNamesAndCodesAlone() {
        for (String word : new String[] {"form", "well", "its", "iOS", "NASA", "GitHub", "lol",
                "Koharu", "kubectl", "btw"}) {
            assertNull(word, predict(word, null).correction);
        }
    }

    @Test public void followsCapitals() {
        assertTrue(words("Hel").contains("Hello"));
        assertTrue(words("HEL").contains("HELLO"));
        assertTrue(words(predictor.predict("", null, "", true, null, 3)).stream()
                .allMatch(word -> Character.isUpperCase(word.charAt(0))));
        assertTrue(words("on mond").contains("Monday"));
    }

    @Test public void aSingleCapitalIsNotAllCaps() {
        assertTrue(words("I'") + "", words("I'").contains("I'm"));
        assertTrue(words("DON'") + "", words("DON'").contains("DON'T"));
    }

    @Test public void aWordTypedTwiceIsSuggestedAndNoLongerCorrected() {
        PersonalLexicon personal = new PersonalLexicon();
        personal.learn("hey", "kohari");
        assertFalse(words(predict("hey koh", personal)).contains("kohari"));
        personal.learn("hey", "kohari");
        assertTrue(words(predict("hey koh", personal)).contains("kohari"));
        assertTrue(words(predict("hey ", personal)).contains("kohari"));
        EnglishPredictor.Result typed = predict("hey kohari", personal);
        assertTrue(typed.known);
        assertNull(typed.correction);
    }

    @Test public void neverSuggestsWhatWasTypedOrTheSameWordTwice() {
        for (String text : new String[] {"the", "hello", "I'm", "We", "a", "s", "x"}) {
            List<String> shown = words(text);
            assertFalse(shown.contains(text));
            assertEquals(shown.size(), shown.stream().distinct().count());
        }
    }

    @Test public void hostileInputIsHarmless() {
        for (String typed : new String[] {"zzzzzzzzzzzzzzzzzzzzzzzz", "x".repeat(200), "ééé",
                "'''", "a-b-c", "ÆØÅ"}) {
            predictor.predict(typed, null, null, false, null, 3);
        }
    }
}
