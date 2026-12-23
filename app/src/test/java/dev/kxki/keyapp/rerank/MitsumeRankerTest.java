package dev.kxki.keyapp.rerank;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Collections;

public final class MitsumeRankerTest {
    @Test public void theSettingAppliesAtOnce() {
        boolean[] isWanted = {false};
        MitsumeRanker ranker = new MitsumeRanker(null, () -> isWanted[0]);
        ranker.prepare(); // switched off: loads nothing, so nothing can fail
        assertFalse(ranker.isAvailable());
        isWanted[0] = true;
        assertTrue(ranker.isAvailable());
        ranker.close();
    }

    /** As on x86, where there is no library. */
    @Test public void withoutModelOrLibraryItSaysSoAndNeverAnswers() throws Exception {
        MitsumeRanker ranker = new MitsumeRanker(null, () -> true);
        ranker.rank("", Collections.singletonList(
                Phrase.of("はし", "箸", Collections.emptyList())), choice -> fail());
        for (int i = 0; i < 200 && ranker.isAvailable(); i++) Thread.sleep(10);
        assertFalse(ranker.isAvailable());
        ranker.forget();
        ranker.close();
        ranker.rank("", Collections.emptyList(), choice -> fail()); // closed: ignored
    }
}
