package com.sheetmusic4j.fxdemo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Keeps the layering of CLAUDE.md honest by reading the import statements of the sources: which modules and
 * packages may use JavaFX or AWT, which may depend on which. See {@code .claude/tasks/architecture-review.md}.
 */
class ArchitectureTest {

    private static final Path ROOT = Path.of("..");
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?([\\w.]+?)(?:\\.\\*)?;",
            Pattern.MULTILINE);
    private static final String BASE = "com.sheetmusic4j.";

    /** Every import of every main source file under {@code module/src/main/java/<packagePath>}. */
    private static Map<Path, Set<String>> importsOf(String module, String packagePath) throws IOException {
        Path dir = ROOT.resolve(module).resolve("src/main/java").resolve(packagePath);
        Map<Path, Set<String>> result = new java.util.TreeMap<>();
        if (!Files.exists(dir)) {
            return result;
        }
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Set<String> imports = new TreeSet<>();
                Matcher m = IMPORT.matcher(Files.readString(file));
                while (m.find()) {
                    imports.add(m.group(1));
                }
                result.put(file, imports);
            }
        }
        return result;
    }

    private static List<String> violations(String module, String packagePath, String forbiddenPrefix)
            throws IOException {
        List<String> found = new ArrayList<>();
        importsOf(module, packagePath).forEach((file, imports) -> imports.stream()
                .filter(i -> i.startsWith(forbiddenPrefix))
                .forEach(i -> found.add(file.getFileName() + " imports " + i)));
        return found;
    }

    @Test
    void onlyTheFxModulesUseJavaFx() throws IOException {
        for (String module : List.of("core", "engraving", "render", "render-awt")) {
            assertEquals(List.of(), violations(module, "", "javafx."), module + " must stay JavaFX-free");
        }
    }

    @Test
    void awtIsOnlyUsedByTheAwtBinding() throws IOException {
        for (String module : List.of("core", "engraving", "render", "fxviewer")) {
            assertEquals(List.of(), violations(module, "", "java.awt."), module + " must stay AWT-free");
            assertEquals(List.of(), violations(module, "", "javax.swing."), module + " must stay Swing-free");
        }
    }

    @Test
    void modulesOnlyDependDownTheBuildOrder() throws IOException {
        Map<String, List<String>> forbidden = Map.of(
                "core", List.of("engraving", "render", "fxviewer", "fxdemo"),
                "engraving", List.of("render", "fxviewer", "fxdemo"),
                "render", List.of("fxviewer", "fxdemo"),
                "render-awt", List.of("fxviewer", "fxdemo"),
                "fxviewer", List.of("fxdemo"));
        for (var entry : forbidden.entrySet()) {
            for (String upper : entry.getValue()) {
                assertEquals(List.of(), violations(entry.getKey(), "", BASE + upper.replace("-", ".") + "."),
                        entry.getKey() + " must not use " + upper);
            }
        }
        assertEquals(List.of(), violations("render", "", BASE + "render.awt."), "render must not use render-awt");
        assertEquals(List.of(), violations("fxviewer", "", BASE + "render.awt."),
                "fxviewer must not use render-awt");
    }

    @Test
    void theEngravingPackagesPointOneWay() throws IOException {
        Map<String, Set<String>> allowed = Map.of(
                "glyph", Set.of(),
                "placement", Set.of("glyph"),
                "layout", Set.of("glyph", "placement"),
                "text", Set.of("layout", "glyph", "placement"),
                "analysis", Set.of("glyph", "layout", "placement", "text"),
                "spacing", Set.of("analysis", "glyph", "layout", "placement", "text"),
                "staff", Set.of("analysis", "glyph", "layout", "placement", "spacing", "text"),
                "page", Set.of("analysis", "glyph", "layout", "placement", "spacing", "staff", "text"));
        List<String> found = new ArrayList<>();
        for (var entry : allowed.entrySet()) {
            importsOf("engraving", "com/sheetmusic4j/engraving/" + entry.getKey()).forEach((file, imports) ->
                    imports.stream().filter(i -> i.startsWith(BASE + "engraving."))
                            .map(i -> i.substring((BASE + "engraving.").length()).split("\\.")[0])
                            .filter(p -> !p.equals(entry.getKey()) && !entry.getValue().contains(p)
                                    && Character.isLowerCase(p.charAt(0)))
                            .forEach(p -> found.add(entry.getKey() + ": " + file.getFileName() + " -> " + p)));
        }
        assertEquals(List.of(), found);
    }

    @Test
    void theFxViewerPackagesPointOneWay() throws IOException {
        // The controls (view) use the surfaces and the shared helpers (support), never the other way round.
        Map<String, Set<String>> allowed = Map.of(
                "support", Set.of(),
                "surface", Set.of("support"),
                "view", Set.of("support", "surface"));
        List<String> found = new ArrayList<>();
        for (var entry : allowed.entrySet()) {
            importsOf("fxviewer", "com/sheetmusic4j/fxviewer/" + entry.getKey()).forEach((file, imports) ->
                    imports.stream().filter(i -> i.startsWith(BASE + "fxviewer."))
                            .map(i -> i.substring((BASE + "fxviewer.").length()).split("\\.")[0])
                            .filter(p -> !p.equals(entry.getKey()) && !entry.getValue().contains(p))
                            .forEach(p -> found.add(entry.getKey() + ": " + file.getFileName() + " -> " + p)));
        }
        assertEquals(List.of(), found);
    }

    @Test
    void onlyTheEngraverLivesInTheEngravingRootPackage() throws IOException {
        try (Stream<Path> files = Files.list(ROOT.resolve("engraving/src/main/java/com/sheetmusic4j/engraving"))) {
            assertEquals(List.of("Engraver.java"), files.filter(f -> f.toString().endsWith(".java"))
                    .map(f -> f.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void theFormatPackagesOnlyShareTheModelAndIo() throws IOException {
        List<String> formats = List.of("musicxml", "midi", "abc", "lilypond", "guitarpro", "musescore");
        List<String> found = new ArrayList<>();
        for (String format : formats) {
            importsOf("core", "com/sheetmusic4j/core/" + format).forEach((file, imports) -> imports.stream()
                    .filter(i -> i.startsWith(BASE + "core."))
                    .map(i -> i.substring((BASE + "core.").length()).split("\\.")[0])
                    .filter(p -> !p.equals(format) && !Set.of("model", "io", "internal").contains(p))
                    .forEach(p -> found.add(format + ": " + file.getFileName() + " -> " + p)));
        }
        assertEquals(List.of(), found);
        assertEquals(List.of(), violations("core", "com/sheetmusic4j/core/model", BASE + "core.io."),
                "the model knows nothing of formats");
        assertTrue(importsOf("core", "com/sheetmusic4j/core/io").values().stream().flatMap(Set::stream)
                .noneMatch(i -> formats.stream().anyMatch(f -> i.startsWith(BASE + "core." + f + "."))),
                "io finds formats through ServiceLoader, never by import");
    }

    @Test
    void theDemosJavaFxFreeToolingStaysApartFromItsUi() throws IOException {
        for (String pkg : List.of("image", "inspector", "reference", "sibling")) {
            assertEquals(List.of(), violations("fxdemo", "com/sheetmusic4j/fxdemo/" + pkg, "javafx."),
                    pkg + " must stay JavaFX-free");
            assertEquals(List.of(), violations("fxdemo", "com/sheetmusic4j/fxdemo/" + pkg, BASE + "fxdemo.ui."),
                    pkg + " must not depend on the UI package");
        }
    }
}
