package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import dev.kxki.keyapp.ime.SessionManager;
import dev.kxki.keyapp.mozc.NativeMozc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public final class MozcInstallationTest {
    @Test public void bundledNativeAndDataVersionMatchManifest() {
        Context context = ApplicationProvider.getApplicationContext();
        String status = MozcEngine.bundledAssetStatus(context);
        assertEquals("Offline Mozc data 24.11.oss", status);
        MozcEngine engine = new MozcEngine(context);
        assertTrue(engine.error(), engine.open());
        assertEquals(status.substring("Offline Mozc data ".length()), NativeMozc.version());
    }

    /** Mozc removed these in October 2026; an update of the engine would lose them silently. */
    @Test public void particlesAreOfferedAfterAWord() {
        MozcEngine engine = new MozcEngine(ApplicationProvider.getApplicationContext());
        SessionManager sessions = new SessionManager(engine);
        assertTrue(engine.error(), engine.open());
        assertTrue(sessions.ensureSession(1, true, Collections::emptyList));
        sessions.send(ProtoCommands.SessionCommand.CommandType.TURN_ON_IME);
        for (String kana : new String[] {"が", "っ", "こ", "う"}) sessions.insert(kana);
        sessions.press(ProtoCommands.KeyEvent.SpecialKey.SPACE);
        ProtoCommands.Output output =
                sessions.press(ProtoCommands.KeyEvent.SpecialKey.ENTER).getOutput();
        assertEquals("学校", output.getResult().getValue());
        List<String> offered = new ArrayList<>();
        for (ProtoCandidateWindow.CandidateWord word
                : output.getAllCandidateWords().getCandidatesList()) {
            offered.add(word.getValue());
        }
        assertTrue(offered.toString(), offered.containsAll(Arrays.asList("は", "に", "を")));
        sessions.deleteSession();
    }
}
