package dev.kxki.keyapp.ime;

import android.view.inputmethod.InputConnection;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** A text field with a cursor, a selection and composing text, that counts round trips. */
public final class FakeEditor {
    public final StringBuilder text = new StringBuilder();
    public int selectionStart;
    public int selectionEnd;
    /** Calls that wait for an answer from the app. */
    public int reads;
    /** The app does not expose its text. */
    public boolean mute;
    /** Presses and releases of keys. */
    public int keyEvents;
    public int batchDepth;
    private int composingStart = -1;
    private int composingEnd = -1;
    private final InputConnection connection = (InputConnection) Proxy.newProxyInstance(
            FakeEditor.class.getClassLoader(), new Class<?>[] {InputConnection.class},
            (proxy, method, arguments) -> call(method, arguments));

    public FakeEditor(String before) { moveTo(text.append(before).length()); }

    public InputConnection connection() { return connection; }

    /** The user or the app moves the cursor. */
    public void moveTo(int position) { select(position, position); }

    public void select(int start, int end) {
        selectionStart = start;
        selectionEnd = end;
    }

    public String composing() {
        return composingStart < 0 ? "" : text.substring(composingStart, composingEnd);
    }

    @Override public String toString() {
        return text.substring(0, selectionStart) + "|" + text.substring(selectionEnd);
    }

    private Object call(Method method, Object[] arguments) {
        switch (method.getName()) {
            case "getTextBeforeCursor":
                reads++;
                return mute ? null : text.substring(
                        Math.max(0, selectionStart - (int) arguments[0]), selectionStart);
            case "getTextAfterCursor":
                reads++;
                return mute ? null : text.substring(selectionEnd,
                        Math.min(text.length(), selectionEnd + (int) arguments[0]));
            case "commitText":
                replace(arguments[0].toString());
                composingStart = composingEnd = -1;
                return true;
            case "setComposingText":
                replace(arguments[0].toString());
                composingEnd = selectionStart;
                composingStart = composingEnd - arguments[0].toString().length();
                if (composingStart == composingEnd) composingStart = composingEnd = -1;
                return true;
            case "finishComposingText":
                composingStart = composingEnd = -1;
                return true;
            case "deleteSurroundingText":
                int from = Math.max(0, selectionStart - (int) arguments[0]);
                text.delete(selectionEnd, Math.min(text.length(), selectionEnd + (int) arguments[1]));
                text.delete(from, selectionStart);
                selectionEnd -= selectionStart - from;
                selectionStart = from;
                return true;
            case "setSelection":
                select((int) arguments[0], (int) arguments[1]);
                return true;
            case "sendKeyEvent":
                keyEvents++;
                return true;
            case "beginBatchEdit":
                batchDepth++;
                return true;
            case "endBatchEdit":
                batchDepth--;
                return true;
            default:
                Class<?> type = method.getReturnType();
                return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : null;
        }
    }

    private void replace(String next) {
        int start = composingStart >= 0 ? composingStart : selectionStart;
        int end = composingStart >= 0 ? composingEnd : selectionEnd;
        text.replace(start, end, next);
        moveTo(start + next.length());
    }
}
