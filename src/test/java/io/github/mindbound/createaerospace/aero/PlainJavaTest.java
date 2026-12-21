package io.github.mindbound.createaerospace.aero;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The aerodynamics core stays plain Java: it imports only the JDK, Hipparchus and itself, and names no game or mod
 * package. The panel adapter, which the unit tests load, too. Gradle runs tests from the project directory.
 */
class PlainJavaTest {

    private static final String ALLOWED_IMPORT = "import (static )?(java\\.|org\\.hipparchus\\.|io\\.github\\.mindbound\\.createaerospace\\.aero\\.).*";
    private static final String GAME = ".*\\b(net\\.minecraft|net\\.neoforged|com\\.mojang|com\\.simibubi|dev\\.ryanhcode|"
            + "com\\.copycatsplus|org\\.joml|foundry\\.veil|dev\\.engine_room)\\b.*";

    @Test
    void theCoreImportsNoGameCode() throws IOException {
        Path core = Path.of("src/main/java/io/github/mindbound/createaerospace/aero");
        Path adapter = Path.of("src/main/java/io/github/mindbound/createaerospace/aeropanel/AeroPanelPatch.java");
        assertTrue(Files.isDirectory(core) && Files.isRegularFile(adapter), "run from the project directory");
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(core)) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
        }
        files.add(adapter);
        List<String> bad = new ArrayList<>();
        for (Path p : files) {
            boolean isAdapter = p.equals(adapter);
            try {
                for (String line : Files.readAllLines(p)) {
                    String l = line.trim();
                    boolean wrongImport = l.startsWith("import ") && !l.matches(ALLOWED_IMPORT)
                            && !(isAdapter && l.startsWith("import io.github.mindbound.createaerospace.aeropanel."));
                    if (wrongImport || l.matches(GAME)) {
                        bad.add(p.getFileName() + ": " + l);
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        assertEquals(List.of(), bad);
    }
}
