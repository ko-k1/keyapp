package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.Parcelable;
import android.util.SparseArray;
import android.widget.EditText;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import dev.kxki.keyapp.ui.Page;

@RunWith(AndroidJUnit4.class)
public final class PageTest {
    /** A rotation builds the screen again and gives it the state of the old one. */
    @Test public void typedTextSurvivesARotation() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = ApplicationProvider.getApplicationContext();
            Page before = new Page(context);
            before.field(R.string.reading_hint).setText("きょうと");
            before.field(R.string.word_hint).setText("京都");
            SparseArray<Parcelable> state = new SparseArray<>();
            before.view().saveHierarchyState(state);

            Page after = new Page(context);
            EditText reading = after.field(R.string.reading_hint);
            reading.setText("preset");
            EditText word = after.field(R.string.word_hint);
            after.view().restoreHierarchyState(state);
            assertEquals("きょうと", reading.getText().toString());
            assertEquals("京都", word.getText().toString());
        });
    }
}
