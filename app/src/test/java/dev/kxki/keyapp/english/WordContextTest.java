package dev.kxki.keyapp.english;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public final class WordContextTest {
    private static void check(String text, String older, String newer, String typed) {
        WordContext context = WordContext.before(text);
        assertEquals(text, typed, context.typed);
        assertEquals(text, newer, context.newer);
        assertEquals(text, older, context.older);
    }

    @Test public void readsTheWordAndTwoBefore() {
        check("see you tomor", "see", "you", "tomor");
        check("see you ", "see", "you", "");
    }

    @Test public void sentencesStartFresh() {
        check("", null, WordContext.SENTENCE_START, "");
        check("Done. Th", null, WordContext.SENTENCE_START, "Th");
        check("line\nnext", null, WordContext.SENTENCE_START, "next");
        check("(Really?) y", null, WordContext.SENTENCE_START, "y");
    }

    @Test public void apostrophesBelongToTheirWord() {
        check("I don't kn", "I", "don't", "kn");
        check("don'", null, WordContext.SENTENCE_START, "don'");
        check("say 'hel", null, null, "hel"); // a quotation has its own context
    }

    @Test public void japaneseTextNeedsNoSpace() {
        assertEquals("hel", WordContext.before("これはhel").typed);
    }

    @Test public void codesLinksAndNumbersAreNotWords() {
        for (String text : new String[] {"abc1d", "user@exam", "https://exam", "a_b", "x.com/y"}) {
            assertNull(text, WordContext.before(text).typed);
        }
    }
}
