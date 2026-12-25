package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.rerank.MitsumeRanker;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** KAI-16 with the bundled engine, dictionary and language model. */
@RunWith(AndroidJUnit4.class)
public final class RankedConversionTest {
    private static final String READING = "あめがふっているのでかさをもっていきます";
    private static final String MOZCS = "雨が振っているので傘を持っていきます";
    private static final String BETTER = "雨が降っているので傘を持っていきます";

    private final ExecutorService serial = Executors.newSingleThreadExecutor();
    private final Editor editor = new Editor();
    private JapaneseImeController controller;
    private volatile boolean isWanted = true;

    @Before public void openPrivateField() throws Exception {
        openPrivateField(ApplicationProvider.getApplicationContext());
    }

    /** @param models the context that the ranker takes its model from */
    private void openPrivateField(Context models) throws Exception {
        MozcEngine engine = new MozcEngine(ApplicationProvider.getApplicationContext());
        assertTrue(engine.error(), engine.open());
        controller = new JapaneseImeController(engine, editor, serial, Runnable::run,
                JapaneseImeController.emptyUserDictionary(),
                new MitsumeRanker(models, () -> isWanted));
        controller.begin(true); // nothing these tests type is learned
        controller.setJapanese(true);
        loadModel();
    }

    private void loadModel() throws Exception {
        type("あい");
        settle();
        controller.enter();
        settle();
        editor.text.setLength(0);
    }

    @After public void close() throws Exception {
        controller.close();
        serial.shutdown();
        assertTrue(serial.awaitTermination(5, TimeUnit.SECONDS));
    }

    private void type(String reading) {
        for (char kana : reading.toCharArray()) controller.kana(String.valueOf(kana));
    }

    /** Long enough for an answer that still counts, which is 200 ms. */
    private void settle() throws Exception {
        Thread.sleep(300);
        serial.submit(() -> {}).get(5, TimeUnit.SECONDS);
    }

    @Test public void theBetterSentenceLeadsAndIsCommittedAsShown() throws Exception {
        type(READING);
        settle();
        assertEquals(BETTER, editor.shown().get(0));
        assertTrue(editor.shown().toString(), editor.shown().contains(MOZCS));
        assertEquals(READING, editor.composing);
        controller.selectCandidate(editor.state.candidates.get(0).id);
        settle();
        assertEquals(BETTER, editor.text.toString());
        assertEquals("", editor.composing);
        assertFalse("Mozc took part: words that may follow are offered", editor.shown().isEmpty());
    }

    @Test public void spaceConvertsToTheBetterSentence() throws Exception {
        type(READING);
        settle();
        controller.space(true);
        settle();
        assertEquals(BETTER, editor.composing);
        assertEquals("the first phrase is in focus", "雨が", editor.shown().get(0));
        assertTrue(editor.state.candidates.get(0).focused);
        controller.enter();
        settle();
        assertEquals(BETTER, editor.text.toString());
    }

    @Test public void switchedOffTheOrderIsMozcs() throws Exception {
        isWanted = false;
        type(READING);
        settle();
        assertEquals(MOZCS, editor.shown().get(0));
        assertFalse(editor.shown().contains(BETTER));
        controller.space(true);
        settle();
        assertEquals(MOZCS, editor.composing);
    }

    @Test public void aModelThatDidNotLoadIsTriedAgain() throws Exception {
        controller.close();
        AtomicBoolean isBroken = new AtomicBoolean(true);
        openPrivateField(new ContextWrapper(ApplicationProvider.getApplicationContext()) {
            @Override public AssetManager getAssets() {
                if (isBroken.get()) throw new IllegalStateException("out of memory");
                return super.getAssets();
            }
        });
        type(READING);
        settle();
        assertEquals(MOZCS, editor.shown().get(0));
        controller.enter();

        isBroken.set(false);
        Thread.sleep(2000);
        loadModel();
        type(READING);
        settle();
        assertEquals(BETTER, editor.shown().get(0));
    }

    @Test public void everydayWordsKeepMozcsOrder() throws Exception {
        for (String[] word : new String[][] {{"がっこう", "学校"}, {"じかん", "時間"},
                {"てんき", "天気"}, {"れんらく", "連絡"}, {"ぜったい", "絶対"}}) {
            type(word[0]);
            settle();
            assertEquals(word[1], editor.shown().get(0));
            controller.space(true);
            settle();
            assertEquals(word[1], editor.composing);
            controller.enter();
            controller.rawText("。");
            settle();
        }
    }

    private static final class Editor implements ImeListener {
        final StringBuilder text = new StringBuilder();
        volatile String composing = "";
        volatile ImeState state;

        List<String> shown() {
            List<String> values = new ArrayList<>();
            for (ImeCandidate candidate : state.candidates) values.add(candidate.value);
            return values;
        }

        @Override public void onComposing(long token, String next, int cursor) { composing = next; }
        @Override public void onCommit(long token, String committed) { text.append(committed); }
        @Override public void onDeleteBefore(long token, int length) {}
        @Override public void onDeleteRange(long token, DeleteRange range) {}
        @Override public void onFinishComposing(long token) { composing = ""; }
        @Override public void onEditorAction(long token) {}
        @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {}
        @Override public void onState(long token, ImeState next) { state = next; }
    }
}
