package dev.kxki.keyapp.ime;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import dev.kxki.keyapp.keyboard.DeleteRange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class EditBatchTest {
    private final List<String> log = new ArrayList<>();
    private final ImeListener listener = new ImeListener() {
        @Override public void onEdits(long token, Runnable edits) {
            log.add("begin");
            edits.run();
            log.add("end");
        }
        @Override public void onComposing(long token, String text, int cursor) {}
        @Override public void onCommit(long token, String text) {}
        @Override public void onDeleteBefore(long token, int length) {}
        @Override public void onDeleteRange(long token, DeleteRange range) {}
        @Override public void onFinishComposing(long token) {}
        @Override public void onEditorAction(long token) {}
        @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {}
        @Override public void onState(long token, ImeState state) { log.add("state"); }
    };

    @Test public void onlyTheLastOfConsecutiveComposingTextsIsSent() {
        EditBatch batch = new EditBatch();
        batch.addComposing(() -> log.add("か"));
        batch.addComposing(() -> log.add("かな"));
        batch.add(() -> log.add("commit"));
        batch.addComposing(() -> log.add("さ"));
        batch.setState(new ImeState(true, false, Collections.emptyList(), ""));
        batch.deliver(listener, 1, () -> true);
        assertEquals(Arrays.asList("begin", "かな", "commit", "さ", "end", "state"), log);
    }

    @Test public void anEditorThatIsGoneGetsNothing() {
        EditBatch batch = new EditBatch();
        batch.add(() -> log.add("commit"));
        batch.deliver(listener, 1, () -> false);
        assertEquals(Collections.emptyList(), log);
    }

    @Test public void stateAloneNeedsNoEdit() {
        EditBatch batch = new EditBatch();
        batch.setState(new ImeState(true, false, Collections.emptyList(), ""));
        batch.deliver(listener, 1, () -> true);
        assertEquals(Collections.singletonList("state"), log);
    }
}
