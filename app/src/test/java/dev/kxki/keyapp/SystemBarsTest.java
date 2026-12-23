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
    @Test public void everyScreenLeavesRoomForTheSystemBars() throws IOException {
        List<Path> screens;
        try (Stream<Path> files = Files.walk(Paths.get("src/main/java"))) {
            screens = files.filter(file -> file.toString().endsWith("Activity.java"))
                    .collect(Collectors.toList());
        }
        assertTrue(screens.toString(), screens.size() >= 4);
        List<String> covered = new ArrayList<>();
        for (Path screen : screens) {
            String source = new String(Files.readAllBytes(screen), StandardCharsets.UTF_8);
            if (source.contains("setContentView(")
                    && !source.contains("setFitsSystemWindows(true)")) {
                covered.add(screen.getFileName().toString());
            }
        }
        assertEquals(Collections.emptyList(), covered);
    }
}
