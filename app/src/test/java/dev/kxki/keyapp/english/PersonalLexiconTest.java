package dev.kxki.keyapp.english;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;

public final class PersonalLexiconTest {
    private final PersonalLexicon lexicon = new PersonalLexicon();

    @Test public void survivesSavingAndLoading() throws IOException {
        lexicon.learn("hey", "koharu");
        lexicon.learn("hey", "koharu");
        lexicon.learn("koharu", "there");
        StringWriter saved = new StringWriter();
        lexicon.save(saved);

        PersonalLexicon loaded = new PersonalLexicon();
        loaded.load(new StringReader(saved.toString()));
        assertFalse(loaded.isChanged());
        assertEquals(2, loaded.count("koharu"));
        assertEquals(Integer.valueOf(2), loaded.followersOf("hey").get("koharu"));
        assertEquals(3, loaded.total());
    }

    @Test public void damagedLinesAreSkipped() throws IOException {
        lexicon.load(new StringReader("w\t3\tfine\nw\tx\tbad\nw\t-4\tnegative\ngarbage\n\nw\t1\n"
                + "p\t1\tfine\nw\t1\ta1b2\n"));
        assertEquals(3, lexicon.total());
        assertEquals(1, lexicon.words().size());
    }

    @Test public void neverLearnsNumbersCodesOrLinks() {
        for (String text : new String[] {"1234", "a1", "me@example", "x/y", "", "'", "b", null}) {
            lexicon.learn(null, text);
        }
        assertTrue(lexicon.isEmpty());
        assertFalse(lexicon.isChanged());
    }

    @Test public void oldestWordsMakeRoom() {
        for (int i = 0; i < PersonalLexicon.MAX_WORDS + 50; i++) lexicon.learn(null, name(i));
        assertEquals(PersonalLexicon.MAX_WORDS, lexicon.words().size());
        assertEquals(0, lexicon.count(name(0)));
        assertEquals(1, lexicon.count(name(PersonalLexicon.MAX_WORDS + 49)));
    }

    private static String name(int number) {
        StringBuilder out = new StringBuilder("w");
        for (int rest = number, i = 0; i < 4; i++, rest /= 26) out.append((char) ('a' + rest % 26));
        return out.toString();
    }
}
