package com.sheetmusic4j.fxdemo.musescore;

import java.util.Set;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.core.io.ScoreFile;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.Engraver;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.fxviewer.ScoreRenderer;
import com.sheetmusic4j.render.ScorePainter;
import com.sheetmusic4j.render.awt.AwtRenderSurface;
import com.sheetmusic4j.render.awt.HeadlessScoreImage;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.canvas.Canvas;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Draws the real music samples, in every format, and compares them with MuseScore's engraving.
 *
 * <p>The references under {@code realmusic/} are written by {@code tools/generate_realmusic_references.py}
 * (for ABC and LilyPond from Sheetmusic4J's own MusicXML export, so only the drawing is checked). Only the
 * top of long scores is compared. Each sample has a floor per renderer in {@code realmusic/baseline.csv},
 * just below what was last measured, so that a drawing regression fails the build; raise them with
 * {@code -Dsheetmusic4j.musescore.update=true}. Run one sample with {@code -Dsheetmusic4j.file=<name part>}.
 * Renderings and overlays are written to {@code target/musescore-compare/realmusic/}.
 */
class RealMusicComparisonTest {

    /** AWT draws text a little differently on Linux (CI) than on macOS, where the floors are recorded. */
    private static final double TOLERANCE = 0.015;
    /** The floors are recorded on macOS; JavaFX on Linux (CI) rasterises up to 0.033 lower. */
    private static final double JAVAFX_TOLERANCE = 0.04;
    private static final int WIDTH = 1000;
    private static final int HEIGHT = 3000;

    private static final Path RESOURCES = Path.of("src", "test", "resources");
    private static final Path REFERENCES = RESOURCES.resolve("realmusic");
    private static final Path BASELINE = REFERENCES.resolve("baseline.csv");
    private static final Path REPORT = Path.of("target", "musescore-compare", "realmusic");
    private static final boolean UPDATE = Boolean.getBoolean("sheetmusic4j.musescore.update");

    private record Scores(double symbols, double full) {
    }

    private static final Map<String, Scores> baseline = new TreeMap<>();
    private static final Map<String, Scores> measured = new TreeMap<>();
    private static boolean javaFx;

    @BeforeAll
    static void setUp() throws Exception {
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
        javaFx = FxToolkit.available();
    }

    /** Sample paths relative to the test resources, one per reference image. */
    static Stream<String> samples() throws IOException {
        String only = System.getProperty("sheetmusic4j.file", "");
        try (Stream<Path> files = Files.walk(RESOURCES)) {
            return files.filter(Files::isRegularFile)
                    .map(p -> RESOURCES.relativize(p).toString().replace('\\', '/'))
                    .filter(s -> !s.startsWith("realmusic/") && !s.startsWith("musescore/") && s.contains(only))
                    .filter(s -> Files.exists(reference(s)))
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    /** The reference image of a sample; the generator writes folder separators as {@code -}. */
    private static Path reference(String sample) {
        return REFERENCES.resolve(sample.replace('/', '-') + ".png");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void awtDrawingMatchesMuseScore(String sample) throws Exception {
        LayoutResult layout = layout(sample);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        new ScorePainter().paint(new AwtRenderSurface(g), layout, WIDTH, HEIGHT);
        g.dispose();
        compare(sample, "awt", image);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void javaFxDrawingMatchesMuseScore(String sample) throws Exception {
        Assumptions.assumeTrue(javaFx, "JavaFX toolkit unavailable");
        LayoutResult layout = layout(sample);
        FutureTask<BufferedImage> task = new FutureTask<>(() -> {
            Canvas canvas = new Canvas(WIDTH, HEIGHT);
            new ScoreRenderer().render(canvas.getGraphicsContext2D(), layout, WIDTH, HEIGHT);
            return SwingFXUtils.fromFXImage(canvas.snapshot(null, null), null);
        });
        Platform.runLater(task);
        compare(sample, "javafx", task.get(60, TimeUnit.SECONDS));
    }

    private static LayoutResult layout(String sample) {
        Score score = ScoreFile.load(RESOURCES.resolve(sample));
        // The references are engraved from our MusicXML, which carries no tablature staff, so ours is left out too.
        return new Engraver().layout(score, LayoutOptions.builder()
                .systemWidth(WIDTH)
                .hiddenCategories(Set.of(MarkingCategory.TABLATURE))
                .build());
    }

    private static void compare(String sample, String renderer, BufferedImage ours) throws IOException {
        String name = sample.replace('/', '-');
        BufferedImage reference = ImageIO.read(reference(sample).toFile());
        assertNotNull(reference, "unreadable reference for " + sample);
        InkSimilarity.Result result = InkSimilarity.compare(ours, reference);
        String output = name + "-" + renderer;
        ImageIO.write(ours, "png", REPORT.resolve(output + ".png").toFile());
        ImageIO.write(result.overlay(), "png", REPORT.resolve(output + "-overlay.png").toFile());

        String key = sample + "|" + renderer;
        measured.put(key, new Scores(result.symbols(), result.full()));
        if (UPDATE) {
            return;
        }
        Scores floor = baseline.get(key);
        assertNotNull(floor, key + " has no entry in " + BASELINE);
        double tolerance = renderer.equals("javafx") ? JAVAFX_TOLERANCE : TOLERANCE;
        assertAtLeast(output, "symbols", result.symbols(), floor.symbols() - tolerance);
        assertAtLeast(output, "full", result.full(), floor.full() - tolerance);
    }

    private static void assertAtLeast(String name, String metric, double actual, double floor) {
        assertTrue(actual >= floor, () -> String.format(Locale.ROOT, "%s: %s similarity %.3f < %.3f, see %s",
                name, metric, actual, floor, REPORT.resolve(name + "-overlay.png").toAbsolutePath()));
    }

    @AfterAll
    static void report() {
        StringBuilder csv = new StringBuilder("# sample|renderer,symbols,full - see RealMusicComparisonTest\n");
        // A run of selected samples keeps the floors of the others.
        Map<String, Scores> all = new TreeMap<>(baseline);
        all.putAll(measured);
        all.forEach((name, s) -> csv.append(String.format(Locale.ROOT, "%s,%.3f,%.3f\n", name,
                Math.floor(s.symbols() * 1000) / 1000, Math.floor(s.full() * 1000) / 1000)));
        try {
            Files.writeString(REPORT.resolve("summary.csv"), csv);
            if (UPDATE) {
                Files.writeString(BASELINE, csv);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
