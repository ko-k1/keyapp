package dev.kxki.keyapp.clipboard;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.FakeClipboardManager;
import android.content.SharedPreferences;

import org.junit.Test;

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
    private ClipboardCaptureController clipboard = start();

    private ClipboardCaptureController start() {
        ClipboardCaptureController next = new ClipboardCaptureController(context);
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

    @Test public void anUnknownTimeIgnoresNothing() {
        clipboard.clearHistory();
        system.copy("old", 0);
        clipboard.clearHistory();
        show(false);
        assertEquals(Collections.singletonList("old"), clipboard.history());
    }
}
