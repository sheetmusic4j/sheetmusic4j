package com.sheetmusic4j.fxdemo.musescore;

import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.musicxml.MusicXmlReader;
import com.sheetmusic4j.render.awt.HeadlessScoreImage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares the Sheetmusic4J engraving of each {@code rendertest-*} fixture with MuseScore's.
 *
 * <p>The goal is {@link #TARGET}. Until a fixture reaches it, its floor in {@code baseline.csv}
 * guards against regressions. After an improvement, raise the floors with
 * {@code -Dsheetmusic4j.musescore.update=true}. Overlays and a summary are written to
 * {@code target/musescore-compare/}.
 */
class MuseScoreComparisonTest {

    private static final double TARGET = 0.95;
    /** Slack for anti-aliasing and text font differences between platforms. */
    private static final double TOLERANCE = 0.01;
    private static final int WIDTH = 1000;

    private static final Path FIXTURES = Path.of("src", "test", "resources", "musescore");
    private static final Path BASELINE = FIXTURES.resolve("baseline.csv");
    private static final Path REPORT = Path.of("target", "musescore-compare");
    private static final boolean UPDATE = Boolean.getBoolean("sheetmusic4j.musescore.update");

    private record Scores(double symbols, double full) {
    }

    private static final Map<String, Scores> baseline = new TreeMap<>();
    private static final Map<String, Scores> measured = new TreeMap<>();

    @BeforeAll
    static void setUp() throws IOException {
        System.setProperty("java.awt.headless", "true");
        Files.createDirectories(REPORT);
        if (Files.exists(BASELINE)) {
            for (String line : Files.readAllLines(BASELINE)) {
                String[] f = line.split(",");
                if (!line.startsWith("#") && f.length == 3) {
                    baseline.put(f[0], new Scores(Double.parseDouble(f[1]), Double.parseDouble(f[2])));
                }
            }
        }
    }

    static Stream<String> fixtures() throws IOException {
        try (Stream<Path> files = Files.list(FIXTURES)) {
            return files.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".musicxml"))
                    .map(n -> n.substring(0, n.length() - ".musicxml".length()))
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void matchesMuseScore(String name) throws Exception {
        Score score;
        try (InputStream in = Files.newInputStream(FIXTURES.resolve(name + ".musicxml"))) {
            score = new MusicXmlReader().read(in);
        }
        BufferedImage reference = ImageIO.read(FIXTURES.resolve(name + ".png").toFile());
        assertNotNull(reference, "unreadable reference for " + name);
        BufferedImage ours = HeadlessScoreImage.renderWithLayout(score, WIDTH).image();

        InkSimilarity.Result result = InkSimilarity.compare(ours, reference);
        measured.put(name, new Scores(result.symbols(), result.full()));
        ImageIO.write(ours, "png", REPORT.resolve(name + "-sheetmusic4j.png").toFile());
        ImageIO.write(result.overlay(), "png", REPORT.resolve(name + "-overlay.png").toFile());

        if (UPDATE) {
            return;
        }
        Scores floor = baseline.get(name);
        assertNotNull(floor, name + " has no entry in " + BASELINE);
        // A fixture at the target stays green even if it was once measured higher.
        assertAtLeast(name, "symbols", result.symbols(), Math.min(TARGET, floor.symbols() - TOLERANCE));
        assertAtLeast(name, "full", result.full(), Math.min(TARGET, floor.full() - TOLERANCE));
    }

    private static void assertAtLeast(String name, String metric, double actual, double floor) {
        assertTrue(actual >= floor, () -> String.format(Locale.ROOT,
                "%s: %s similarity %.3f < %.3f, see %s", name, metric, actual, floor,
                REPORT.resolve(name + "-overlay.png").toAbsolutePath()));
    }

    @AfterAll
    static void report() {
        StringBuilder md = new StringBuilder("| fixture | symbols | full | target met |\n|---|---|---|---|\n");
        StringBuilder csv = new StringBuilder("# fixture,symbols,full - regression floors, see MuseScoreComparisonTest\n");
        measured.forEach((name, s) -> {
            md.append(String.format(Locale.ROOT, "| %s | %.1f%% | %.1f%% | %s |\n", name,
                    100 * s.symbols(), 100 * s.full(), s.symbols() >= TARGET && s.full() >= TARGET ? "yes" : ""));
            // Rounded down, so a floor is never above what was measured.
            csv.append(String.format(Locale.ROOT, "%s,%.3f,%.3f\n", name,
                    Math.floor(s.symbols() * 1000) / 1000, Math.floor(s.full() * 1000) / 1000));
        });
        try {
            Files.writeString(REPORT.resolve("summary.md"), md);
            if (UPDATE) {
                Files.writeString(BASELINE, csv);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
