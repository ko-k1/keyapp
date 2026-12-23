package dev.kxki.keyapp.mozc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * The file in Mozc's profile that holds the user's words, a serialized
 * {@code UserDictionaryStorage}. Mozc has no command to import words; its
 * clients write this file and ask for a reload.
 */
public final class UserDictionaryFile {
    static final String NAME = "user_dictionary.db";

    private final File file;

    public UserDictionaryFile(File profile) {
        file = new File(profile, NAME);
    }

    /** Replaces the content as a whole; on failure the old content stays. */
    public synchronized boolean replace(byte[] content) {
        File temporary = new File(file.getPath() + ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(content);
                output.getFD().sync();
            }
            // Mozc does not read a file again whose time stamp is the one it knows.
            long known = file.lastModified();
            if (temporary.lastModified() <= known && !temporary.setLastModified(known + 1)) {
                throw new IOException("Cannot date the user dictionary");
            }
            Files.move(temporary.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException exception) {
            temporary.delete();
            return false;
        }
    }
}
