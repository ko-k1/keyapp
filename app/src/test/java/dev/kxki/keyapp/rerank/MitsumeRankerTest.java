package dev.kxki.keyapp.rerank;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.ContextWrapper;
import android.content.res.AssetManager;

import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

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

    @Test public void aModelThatDidNotLoadIsTriedAgainAfterAWait() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        AtomicLong seconds = new AtomicLong(5);
        ExecutorService thread = Executors.newSingleThreadExecutor();
        MitsumeRanker ranker = new MitsumeRanker(new ContextWrapper(null) {
            @Override public AssetManager getAssets() {
                attempts.incrementAndGet();
                throw new IllegalStateException("out of memory");
            }
        }, () -> true, thread, () -> seconds.get() * 1_000_000_000L);
        List<Phrase> phrases =
                Collections.singletonList(Phrase.of("はし", "箸", Collections.emptyList()));

        ranker.prepare();
        ranker.rank("", phrases, choice -> fail()); // was already waiting for the thread
        thread.submit(() -> {}).get();
        assertEquals("one attempt for both", 1, attempts.get());
        assertFalse("Mozc need not prepare a question", ranker.isAvailable());

        seconds.addAndGet(2);
        assertTrue(ranker.isAvailable());
        ranker.rank("", phrases, choice -> fail());
        thread.submit(() -> {}).get();
        assertEquals(2, attempts.get());
        assertFalse(ranker.isAvailable());

        ranker.close();
        seconds.addAndGet(1000);
        assertFalse("closed for good", ranker.isAvailable());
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
