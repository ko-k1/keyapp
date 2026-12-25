package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Android 15 draws every activity under the status and navigation bars. */
public final class SystemBarsTest {
    private static final String ROOM = "setFitsSystemWindows(true)";

    @Test public void everyScreenLeavesRoomForTheSystemBars() throws IOException {
        List<String> covered = new ArrayList<>();
        int screens = 0;
        try (Stream<Path> files = Files.walk(Paths.get("src/main/java"))) {
            for (Path file : files.filter(Files::isRegularFile).collect(Collectors.toList())) {
                String source = source(file);
                if (!source.contains("setContentView(")) continue;
                screens++;
                // Either the screen is a Page, or it takes care of that itself.
                if (!source.contains("setContentView(page.view())") && !source.contains(ROOM)) {
                    covered.add(file.getFileName().toString());
                }
            }
        }
        assertTrue("screens " + screens, screens >= 4);
        assertEquals(Collections.emptyList(), covered);
        assertTrue(source(Paths.get("src/main/java/dev/kxki/keyapp/ui/Page.java")).contains(ROOM));
    }

    private static String source(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
