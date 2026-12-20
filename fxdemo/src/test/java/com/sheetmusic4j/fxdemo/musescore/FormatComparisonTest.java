package com.sheetmusic4j.fxdemo.musescore;

import com.sheetmusic4j.core.io.ScoreFile;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.Engraver;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.fxviewer.ScoreRenderer;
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
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The MuseScore comparison cases in every other supported format.
 *
 * <p>Each file under {@code formats/<format>/} (written by {@code tools/generate_format_fixtures.py})
 * holds the same music as the MusicXML fixture of the same name. Two things are checked: that it reads
 * into the same notes, and how close its drawing is to MuseScore's picture of that music, both with
 * the AWT renderer and on a JavaFX canvas (skipped where no JavaFX toolkit can start). The floors in
 * {@code formats/baseline.csv} guard against regressions; raise them with
 * {@code -Dsheetmusic4j.musescore.update=true}.
 */
class FormatComparisonTest {

    private static final double TARGET = 0.95;
    private static final double TOLERANCE = 0.01;
    private static final int WIDTH = 1000;

    private static final Path EXPECTED = Path.of("src", "test", "resources", "musescore");
    private static final Path FORMATS = Path.of("src", "test", "resources", "formats");
    private static final Path BASELINE = FORMATS.resolve("baseline.csv");
    private static final Path REPORT = Path.of("target", "musescore-compare", "formats");
    private static final boolean UPDATE = Boolean.getBoolean("sheetmusic4j.musescore.update");

    private record Floor(double symbols, double full, boolean sameNotes) {
    }

    /** A note as sounded: which measure, when in it, which pitch and for how long. */
    private record Sound(int measure, Fraction onset, int midi, Fraction length) implements Comparable<Sound> {
        @Override
        public int compareTo(Sound o) {
            int c = Integer.compare(measure, o.measure);
            c = c != 0 ? c : onset.compareTo(o.onset);
            c = c != 0 ? c : Integer.compare(midi, o.midi);
            return c != 0 ? c : length.compareTo(o.length);
        }

        @Override
        public String toString() {
            return "m" + (measure + 1) + "@" + onset + ":" + midi + "x" + length;
        }
    }

    private static final Map<String, Floor> baseline = new TreeMap<>();
    private static final Map<String, Floor> measured = new TreeMap<>();
    private static boolean javaFx;

    @BeforeAll
    static void setUp() throws Exception {
        Files.createDirectories(REPORT);
        if (Files.exists(BASELINE)) {
            for (String line : Files.readAllLines(BASELINE)) {
                String[] f = line.split(",");
                if (!line.startsWith("#") && f.length == 4) {
                    baseline.put(f[0], new Floor(Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                            Boolean.parseBoolean(f[3])));
                }
            }
        }
        javaFx = startJavaFx();
    }

    private static boolean startJavaFx() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            return true;
        } catch (Throwable unavailable) {
            return false;
        }
        return started.await(10, TimeUnit.SECONDS);
    }

    static Stream<String> fixtures() throws IOException {
        try (Stream<Path> files = Files.walk(FORMATS, 2)) {
            return files.filter(p -> p.getFileName().toString().startsWith("rendertest-"))
                    .map(p -> FORMATS.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void readsTheSameNotes(String file) {
        List<Sound> expected = sounds(ScoreFile.load(EXPECTED.resolve(baseName(file) + ".musicxml")));
        List<Sound> actual = sounds(ScoreFile.load(FORMATS.resolve(file)));
        Floor floor = baseline.get(file);
        measured.merge(file, new Floor(1, 1, expected.equals(actual)),
                (a, b) -> new Floor(a.symbols(), a.full(), b.sameNotes()));
        if (!UPDATE && (floor == null || floor.sameNotes())) {
            assertEquals(expected, actual, file);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void awtDrawingMatchesMuseScore(String file) throws Exception {
        Score score = ScoreFile.load(FORMATS.resolve(file));
        compare(file, "awt", HeadlessScoreImage.renderWithLayout(score, WIDTH).image());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void javaFxDrawingMatchesMuseScore(String file) throws Exception {
        Assumptions.assumeTrue(javaFx, "JavaFX toolkit unavailable");
        Score score = ScoreFile.load(FORMATS.resolve(file));
        LayoutResult layout = new Engraver().layout(score, HeadlessScoreImage.layoutOptions(WIDTH));
        double height = Math.ceil(layout.height()) + 40;
        FutureTask<BufferedImage> task = new FutureTask<>(() -> {
            Canvas canvas = new Canvas(WIDTH, height);
            new ScoreRenderer().render(canvas.getGraphicsContext2D(), layout, WIDTH, height);
            return SwingFXUtils.fromFXImage(canvas.snapshot(null, null), null);
        });
        Platform.runLater(task);
        compare(file, "javafx", task.get(30, TimeUnit.SECONDS));
    }

    private static void compare(String file, String renderer, BufferedImage ours) throws IOException {
        BufferedImage reference = ImageIO.read(EXPECTED.resolve(baseName(file) + ".png").toFile());
        InkSimilarity.Result result = InkSimilarity.compare(ours, reference);
        String output = file.replace('/', '-') + "-" + renderer;
        ImageIO.write(ours, "png", REPORT.resolve(output + ".png").toFile());
        ImageIO.write(result.overlay(), "png", REPORT.resolve(output + "-overlay.png").toFile());

        // The recorded floor is the worse of the two renderers.
        measured.merge(file, new Floor(result.symbols(), result.full(), true), (a, b) -> new Floor(
                Math.min(a.symbols(), b.symbols()), Math.min(a.full(), b.full()), a.sameNotes()));
        if (UPDATE) {
            return;
        }
        Floor floor = baseline.get(file);
        assertNotNull(floor, file + " has no entry in " + BASELINE);
        assertAtLeast(output, "symbols", result.symbols(), Math.min(TARGET, floor.symbols() - TOLERANCE));
        assertAtLeast(output, "full", result.full(), Math.min(TARGET, floor.full() - TOLERANCE));
    }

    private static void assertAtLeast(String name, String metric, double actual, double floor) {
        assertTrue(actual >= floor, () -> String.format(Locale.ROOT, "%s: %s similarity %.3f < %.3f, see %s",
                name, metric, actual, floor, REPORT.resolve(name + "-overlay.png").toAbsolutePath()));
    }

    private static String baseName(String file) {
        String name = file.substring(file.indexOf('/') + 1);
        return name.substring(0, name.lastIndexOf('.'));
    }

    /** All notes of all parts, tied notes joined, in a fixed order. */
    private static List<Sound> sounds(Score score) {
        List<Sound> sounds = new ArrayList<>();
        for (Part part : score.parts()) {
            Map<Integer, Sound> tied = new TreeMap<>();
            List<Measure> measures = part.measures();
            for (int m = 0; m < measures.size(); m++) {
                for (MeasureTiming.Timed timed : MeasureTiming.of(measures.get(m)).elements()) {
                    List<Note> notes = timed.element() instanceof Note n ? List.of(n)
                            : timed.element() instanceof Chord c ? c.notes() : List.of();
                    for (Note note : notes) {
                        int midi = note.pitch().toMidiNumber();
                        Sound sound = new Sound(m, timed.onset(), midi, note.duration().quarters());
                        Sound start = note.tieStop() ? tied.remove(midi) : null;
                        if (start != null) {
                            sound = new Sound(start.measure(), start.onset(), midi,
                                    start.length().plus(sound.length()));
                        }
                        if (note.tieStart()) {
                            tied.put(midi, sound);
                        } else {
                            sounds.add(sound);
                        }
                    }
                }
            }
            sounds.addAll(tied.values());
        }
        Collections.sort(sounds);
        return sounds;
    }

    @AfterAll
    static void report() {
        StringBuilder csv = new StringBuilder(
                "# file,symbols,full,sameNotes - regression floors, see FormatComparisonTest\n");
        measured.forEach((name, f) -> csv.append(String.format(Locale.ROOT, "%s,%.3f,%.3f,%b\n", name,
                Math.floor(f.symbols() * 1000) / 1000, Math.floor(f.full() * 1000) / 1000, f.sameNotes())));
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
