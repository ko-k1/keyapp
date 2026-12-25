package dev.kxki.keyapp.clipboard;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.FakeClipboardManager;
import android.content.SharedPreferences;

import org.junit.Test;

import dev.kxki.keyapp.ClipboardLogic;
import dev.kxki.keyapp.FakePreferences;

import java.util.Arrays;
import java.util.Collections;

public final class ClipboardCaptureControllerTest {
    private final FakePreferences preferences = new FakePreferences();
    private final FakeClipboardManager system = new FakeClipboardManager();
    private final Context context = new ContextWrapper(null) {
        @Override public Context getApplicationContext() { return this; }
        @Override public Object getSystemService(String name) { return system; }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return preferences.proxy;
        }
    };
    private long now = 10;
    private ClipboardCaptureController clipboard = start();

    private ClipboardCaptureController start() {
        ClipboardCaptureController next = new ClipboardCaptureController(context, () -> now);
        next.start();
        return next;
    }

    /** What the service does each time the keyboard appears. */
    private void show(boolean isPrivate) {
        clipboard.setPrivate(isPrivate);
        clipboard.capture();
    }

    @Test public void remembersWhatIsCopied() {
        system.copy("one", 1);
        system.copy("two", 2);
        assertEquals(Arrays.asList("two", "one"), clipboard.history());
    }

    /** The keyboard looks each time it appears; nothing is written when nothing was copied. */
    @Test public void aClipOfSeveralTextsIsNewsOnlyOnce() {
        int[] changes = {0};
        clipboard.setOnChanged(() -> changes[0]++);
        system.copyAll(5, "one", "two", "three");
        assertEquals(Arrays.asList("one", "two", "three"), clipboard.history());
        assertEquals(1, changes[0]);
        show(false);
        show(false);
        assertEquals(Arrays.asList("one", "two", "three"), clipboard.history());
        assertEquals(1, changes[0]);
    }

    @Test public void aClipCopiedInPrivateModeNeverTurnsUp() {
        show(true);
        system.copy("secret", 1);
        show(false);
        assertEquals(Collections.emptyList(), clipboard.history());
        clipboard.stop();
        clipboard = start();
        show(false);
        assertEquals("after a restart", Collections.emptyList(), clipboard.history());
        assertEquals(0, system.reads);

        system.copy("public", 2);
        assertEquals(Collections.singletonList("public"), clipboard.history());
    }

    @Test public void clearedHistoryStaysEmpty() {
        system.copy("old", 1);
        clipboard.clearHistory();
        show(false);
        assertEquals(Collections.emptyList(), clipboard.history());
    }

    /** Copying the same text again is a new decision, whatever the clock says. */
    @Test public void theSameTextCanBeCopiedAgainAfterClearing() {
        system.copy("old", 5);
        clipboard.clearHistory();
        system.copy("old", 3);
        assertEquals(Collections.singletonList("old"), clipboard.history());
    }

    /** Copied while the keyboard process was not running, so no listener ran. */
    @Test public void privateModeOnlyIgnoresWhatWasCopiedDuringIt() {
        clipboard.stop();
        system.copy("before", 1);
        clipboard = start();
        show(true);
        assertEquals(Collections.emptyList(), clipboard.history());
        show(false);
        assertEquals(Collections.singletonList("before"), clipboard.history());
    }

    private void restart() {
        clipboard.stop();
        clipboard = start();
    }

    private void assertStored(boolean expected, String text) {
        assertEquals(expected, preferences.proxy.getAll().containsValue(text));
    }

    /** The system still has the clip, which must not bring it back with a new time. */
    @Test public void aClipIsForgottenADayAfterItWasCopied() {
        system.copy("one", 10);
        now = 10 + ClipboardLogic.LIFETIME_MS - 1;
        restart();
        show(false);
        assertEquals(Collections.singletonList("one"), clipboard.history());
        assertStored(true, "one");

        int reads = system.reads;
        now++;
        show(false);
        assertEquals(Collections.emptyList(), clipboard.history());
        assertStored(false, "one");
        restart();
        show(false);
        assertEquals(Collections.emptyList(), clipboard.history());
        assertEquals("the system reports each read", reads, system.reads);
    }

    @Test public void onlyOldClipsAreForgottenAlsoInPrivateMode() {
        system.copy("old", 10);
        now = system.copy("new", 10 + ClipboardLogic.LIFETIME_MS / 2);
        now = 10 + ClipboardLogic.LIFETIME_MS;
        show(true);
        assertEquals(Collections.singletonList("new"), clipboard.history());
        assertStored(false, "old");
    }

    @Test public void copyingATextAgainKeepsItLonger() {
        system.copy("one", 10);
        now = system.copy("one", 10 + ClipboardLogic.LIFETIME_MS / 2);
        restart();
        now = 10 + ClipboardLogic.LIFETIME_MS;
        show(false);
        assertEquals(Collections.singletonList("one"), clipboard.history());
    }

    /** Otherwise an update would empty the history, or keep it for good. */
    @Test public void clipsOfAnOlderVersionGetOneMoreDay() {
        clipboard.stop();
        preferences.proxy.edit().putInt("clipboard_count", 2)
                .putString("clipboard_item_0", "one").putString("clipboard_item_1", tooLong()).apply();
        clipboard = start();
        assertEquals(Collections.singletonList("one"), clipboard.history());
        assertStored(false, tooLong());

        now += ClipboardLogic.LIFETIME_MS / 2;
        restart();
        assertEquals(Collections.singletonList("one"), clipboard.history());
        now += ClipboardLogic.LIFETIME_MS / 2;
        restart();
        assertEquals(Collections.emptyList(), clipboard.history());
        assertStored(false, "one");
    }

    private static String tooLong() {
        return String.join("", Collections.nCopies(ClipboardLogic.MAX_LENGTH + 1, "a"));
    }

    @Test public void aVeryLongTextStaysOut() {
        system.copy("one", 1);
        system.copy(tooLong(), 2);
        assertEquals(Collections.singletonList("one"), clipboard.history());
        String longest = tooLong().substring(1);
        system.copy(longest, 3);
        assertEquals(Arrays.asList(longest, "one"), clipboard.history());
    }

    @Test public void anUnknownTimeIgnoresNothing() {
        clipboard.clearHistory();
        system.copy("old", 0);
        clipboard.clearHistory();
        show(false);
        assertEquals(Collections.singletonList("old"), clipboard.history());
    }
}
