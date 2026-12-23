package dev.kxki.keyapp.rerank;

import java.util.List;
import java.util.function.Consumer;

/**
 * Judges which of Mozc's options make the best sentence together. It only ever
 * chooses among those options, and typing never waits for it.
 */
public interface SentenceRanker {
    /** Most phrases one request may have. */
    int MAX_PHRASES = 32;

    /** Loads what is needed, in the background. */
    void prepare();

    /** False when no request will be answered: switched off, or it does not work here. */
    boolean isAvailable();

    /**
     * Drops an earlier request that has no answer yet.
     *
     * @param context what stands in front of the sentence; may be empty
     * @param answer  gets the index of the chosen option for each phrase, on
     *                any thread; not called when there is no answer
     */
    void rank(String context, List<Phrase> phrases, Consumer<int[]> answer);

    /** Drops the request and every trace of typed text. */
    void forget();

    void close();

    /** Leaves every choice to Mozc. */
    SentenceRanker NONE = new SentenceRanker() {
        @Override public void prepare() {}
        @Override public boolean isAvailable() { return false; }
        @Override public void rank(String context, List<Phrase> phrases, Consumer<int[]> answer) {}
        @Override public void forget() {}
        @Override public void close() {}
    };
}
