package io.github.mindbound.createaerospace;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The manual's pages hold together: a broken link or a stray '<' shows only in game, on the page that has it. */
class ManualTest {

    private static final Path ASSETS = Path.of("src/main/resources/assets/create_aerospace"), ROOT = ASSETS.resolve("guides/create_aerospace/manual");
    private static final Pattern LINK = Pattern.compile("(!?)\\[[^\\]]*]\\(([^)#]+)[^)]*\\)"), ITEM = Pattern.compile("(?m)^ {2}- create_aerospace:(\\w+)$"),
            PARENT = Pattern.compile("(?m)^ {2}parent: (.+)$"), TAG = Pattern.compile("<(?!SubPages />)");

    private static Map<Path, String> pages() throws IOException {
        Map<Path, String> pages = new TreeMap<>();
        try (Stream<Path> files = Files.walk(ROOT)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                pages.put(p.normalize(), Files.readString(p));
            }
        }
        assertTrue(pages.size() > 20, "pages found: " + pages.size());
        return pages;
    }

    @Test
    void linksAndPicturesAreThere() throws IOException {
        Map<Path, String> pages = pages();
        Set<Path> shown = new HashSet<>();
        pages.forEach((page, text) -> {
            Matcher m = LINK.matcher(text);
            while (m.find()) {
                Path to = page.resolveSibling(m.group(2)).normalize();
                assertTrue(Files.isRegularFile(to), page + " names " + m.group(2));
                assertEquals(!m.group(1).isEmpty(), to.toString().endsWith(".png"), page + ": " + m.group());
                shown.add(to);
            }
        });
        try (Stream<Path> files = Files.walk(ROOT)) {
            List<Path> unused = files.map(Path::normalize).filter(f -> f.toString().endsWith(".png") && !shown.contains(f)).toList();
            assertTrue(unused.isEmpty(), "pictures no page shows: " + unused);
        }
    }

    @Test
    void everyPageHasItsPlaceInTheContents() throws IOException {
        pages().forEach((page, text) -> {
            assertTrue(text.startsWith("---\nnavigation:\n  title: "), page + " has no title");
            Matcher m = PARENT.matcher(text);
            if (m.find()) {
                assertTrue(Files.isRegularFile(ROOT.resolve(m.group(1))), page + " hangs under " + m.group(1));
            } else {
                assertEquals(ROOT.resolve("index.md").normalize(), page, "a page without a parent");
            }
        });
    }

    @Test
    void everyItemHasOnePage() throws IOException {
        Map<String, Path> of = new TreeMap<>();
        pages().forEach((page, text) -> {
            Matcher m = ITEM.matcher(text);
            while (m.find()) {
                assertEquals(null, of.put(m.group(1), page), m.group(1) + " has two pages");
            }
        });
        try (Stream<Path> models = Files.list(ASSETS.resolve("models/item"))) {
            assertEquals(models.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".json")).map(n -> n.replace(".json", "")).filter(n -> !n.equals("manual")).sorted().toList(), List.copyOf(of.keySet()));
        }
    }

    // GuideME reads '<' and '{' as the start of a tag or an expression, and shows an error in place of the page
    @Test
    void nothingIsTakenForATag() throws IOException {
        pages().forEach((page, text) -> {
            Matcher m = TAG.matcher(text);
            assertTrue(!m.find() && text.indexOf('{') < 0, page + " has a stray '<' or '{'");
        });
    }

    // GuideME 21.1.22 doesn't begin a line's width anew in a code block: a longer one falls apart into single words
    @Test
    void codeIsWrittenLineByLine() throws IOException {
        pages().forEach((page, text) -> assertTrue(!text.contains("```"), page + " has a code block: put each line in backticks and a backslash behind it"));
    }

    // what Create's wrench and keys of their own did until the Rigging Tool came
    @Test
    void nothingIsSaidOfWhatTheWrenchDid() throws IOException {
        Pattern old = Pattern.compile("(?i)left alt|wrench in (your|the) off hand|the keys? X|press \\**[XC]\\b");
        pages().forEach((page, text) -> assertTrue(!old.matcher(text).find(), page + " tells of the old way"));
        assertTrue(!old.matcher(Files.readString(ASSETS.resolve("lang/en_us.json"))).find(), "a message tells of the old way");
    }
}
