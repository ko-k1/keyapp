package dev.kxki.keyapp.onboarding;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public final class ImeStatusTest {
    private static final String IME = "com.example/.KeyAppImeService";

    @Test public void detectsEnabledEntry() {
        assertTrue(ImeStatus.isEnabledInList(Arrays.asList("a", IME, "b"), IME));
        assertFalse(ImeStatus.isEnabledInList(Arrays.asList("a", "b"), IME));
        assertFalse(ImeStatus.isEnabledInList(Collections.emptyList(), IME));
        assertFalse(ImeStatus.isEnabledInList(Collections.singletonList(""), ""));
    }

    /** Android 14 throws when an app reads the list of enabled keyboards from there. */
    @Test public void enabledCheckReadsNoSettings() {
        Context context = new ContextWrapper(null) {
            @Override public String getPackageName() { return "com.example"; }
            @Override public Object getSystemService(String name) { return null; }
            @Override public ContentResolver getContentResolver() {
                throw new SecurityException("Settings key: <enabled_input_methods>");
            }
        };
        assertFalse(ImeStatus.isEnabled(context));
    }

    @Test public void detectsSelectedIme() {
        assertTrue(ImeStatus.isSelected(IME + "/extra", IME));
        assertFalse(ImeStatus.isSelected("com.other/.Ime", IME));
        assertFalse(ImeStatus.isSelected(null, IME));
    }
}
