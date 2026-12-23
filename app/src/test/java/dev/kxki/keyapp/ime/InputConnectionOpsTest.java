package dev.kxki.keyapp.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.inputmethod.InputConnection;

import org.junit.Test;

import dev.kxki.keyapp.keyboard.DeleteRange;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * KAI-06 (unit layer): {@link InputConnectionOps} must place the in-preedit
 * cursor with code-point precision and delete editor ranges without crashing
 * on hostile connections. Real-InputConnection coverage still requires an
 * emulator/device run (see androidTest).
 */
public final class InputConnectionOpsTest {

    @Test public void setComposingTextRestoresMidPreeditCursor() {
        FakeConnection fake = new FakeConnection("そxて");
        InputConnection connection = fake.proxy();
        // Text "あいう", cursor 1 -> caret between あ and いう.
        InputConnectionOps.setComposingText(connection, "あいう", 1);
        assertEquals("あいう", fake.composingText);
        assertTrue(fake.began && fake.ended);
        // 2 code units trailing ("いう" = 2 chars) -> selection moved back by 2 UTF-16 units.
        assertTrue(fake.selectionSet);
    }

    @Test public void setComposingTextAtEndLeavesDefaultCaret() {
        FakeConnection fake = new FakeConnection("");
        InputConnection connection = fake.proxy();
        InputConnectionOps.setComposingText(connection, "か", 1);
        assertEquals("か", fake.composingText);
        assertTrue(!fake.selectionSet);
    }

    @Test public void deleteRangeDeletesWholeBuffer() {
        FakeConnection fake = new FakeConnection("hello");
        fake.after = "world";
        InputConnectionOps.deleteRange(fake.proxy(), DeleteRange.ALL);
        assertEquals(5, fake.deletedBefore);
        assertEquals(5, fake.deletedAfter);
        assertTrue(fake.began && fake.ended);
    }

    @Test public void deleteRangeAlsoRemovesSelection() {
        FakeConnection fake = new FakeConnection("hello");
        fake.selected = "big";
        fake.after = "world";
        InputConnectionOps.deleteRange(fake.proxy(), DeleteRange.TO_START);
        assertEquals("", fake.committed);
        assertEquals(5, fake.deletedBefore);
        assertEquals(0, fake.deletedAfter);
    }

    /** Editors add the requested length to the cursor position, which must not overflow. */
    @Test public void deleteRangeWorksWithTheCursorInsideTheText() {
        String[] left = {"hello|", "| world", "|"};
        DeleteRange[] ranges = {DeleteRange.TO_END, DeleteRange.TO_START, DeleteRange.ALL};
        for (int i = 0; i < ranges.length; i++) {
            FakeEditor editor = new FakeEditor("hello world");
            editor.moveTo(5);
            InputConnectionOps.deleteRange(editor.connection(), ranges[i]);
            assertEquals(left[i], editor.toString());
        }
    }

    @Test public void horizontalMoveStopsAtTextStart() {
        FakeConnection fake = new FakeConnection("ab");
        assertEquals(-2, InputConnectionOps.clampHorizontal(fake.proxy(), -5));
        assertEquals(0, InputConnectionOps.clampHorizontal(new FakeConnection("").proxy(), -1));
    }

    @Test public void horizontalMoveStopsAtTextEnd() {
        FakeConnection fake = new FakeConnection("abc");
        fake.after = "";
        assertEquals(0, InputConnectionOps.clampHorizontal(fake.proxy(), 3));
        fake.after = "x";
        assertEquals(1, InputConnectionOps.clampHorizontal(fake.proxy(), 3));
    }

    @Test public void horizontalMoveCountsSurrogatePairsAsOneStep() {
        FakeConnection fake = new FakeConnection("a\uD83D\uDE00");
        assertEquals(-2, InputConnectionOps.clampHorizontal(fake.proxy(), -4));
    }

    @Test public void horizontalMoveUnclampedWhenEditorReportsNothing() {
        FakeConnection fake = new FakeConnection(null);
        assertEquals(-3, InputConnectionOps.clampHorizontal(fake.proxy(), -3));
    }

    @Test public void verticalMoveDroppedInSingleLineAndAtEdges() {
        FakeConnection fake = new FakeConnection("abc");
        fake.after = "";
        assertEquals(0, InputConnectionOps.clampVertical(fake.proxy(), -1, false));
        assertEquals(-1, InputConnectionOps.clampVertical(fake.proxy(), -1, true));
        assertEquals(0, InputConnectionOps.clampVertical(fake.proxy(), 1, true));
    }

    private static final class FakeConnection {
        final String before;
        String after = "";
        String selected;
        String committed;
        String composingText = "";
        boolean began;
        boolean ended;
        boolean selectionSet;
        int deletedBefore = -1;
        int deletedAfter = -1;

        FakeConnection(String before) { this.before = before; }

        InputConnection proxy() {
            return (InputConnection) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] { InputConnection.class },
                    new InvocationHandler() {
                        @Override public Object invoke(Object proxy, Method method, Object[] args) {
                            switch (method.getName()) {
                                case "beginBatchEdit":
                                    began = true;
                                    return true;
                                case "endBatchEdit":
                                    ended = true;
                                    return true;
                                case "setComposingText":
                                    composingText = String.valueOf(args[0]);
                                    return true;
                                case "getTextBeforeCursor":
                                    return before;
                                case "getTextAfterCursor":
                                    return after;
                                case "getSelectedText":
                                    return selected;
                                case "commitText":
                                    committed = String.valueOf(args[0]);
                                    selected = null;
                                    return true;
                                case "setSelection":
                                    selectionSet = true;
                                    return true;
                                case "deleteSurroundingText":
                                    deletedBefore = (Integer) args[0];
                                    deletedAfter = (Integer) args[1];
                                    return true;
                                default:
                                    Class<?> type = method.getReturnType();
                                    if (type == boolean.class) return false;
                                    if (type == int.class) return 0;
                                    return null;
                            }
                        }
                    });
        }
    }
}
