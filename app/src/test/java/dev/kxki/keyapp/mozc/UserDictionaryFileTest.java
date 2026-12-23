package dev.kxki.keyapp.mozc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

public final class UserDictionaryFileTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void everyReplacementHasANewTimeStamp() throws Exception {
        File profile = folder.newFolder();
        File file = new File(profile, UserDictionaryFile.NAME);
        UserDictionaryFile dictionary = new UserDictionaryFile(profile);
        assertTrue(dictionary.replace(new byte[] {1}));
        // As after a clock that was set back: the new file must still count as new.
        long future = System.currentTimeMillis() + 60_000;
        assertTrue(file.setLastModified(future));
        assertTrue(dictionary.replace(new byte[] {2}));
        assertTrue(file.lastModified() > future);
        assertArrayEquals(new byte[] {2}, Files.readAllBytes(file.toPath()));
        assertEquals(1, profile.list().length);
    }

    @Test public void aMissingProfileIsReportedNotThrown() {
        assertFalse(new UserDictionaryFile(new File(folder.getRoot(), "none")).replace(new byte[] {1}));
    }
}
