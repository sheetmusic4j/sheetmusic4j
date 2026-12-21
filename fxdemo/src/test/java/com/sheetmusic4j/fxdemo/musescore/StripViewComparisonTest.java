package com.sheetmusic4j.fxdemo.musescore;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.sheetmusic4j.core.io.ScoreFile;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.engraving.layout.NoteAnchor;
import com.sheetmusic4j.fxdemo.reference.PdfRasterizer;

/**
 * The single-line strip, drawn by the AWT painter, the 2D {@code StripSheetView} and the 3D
 * {@code FlyOverSheetView} seen from straight above, compared with MuseScore's picture of the blues etude.
 */
class StripViewComparisonTest {

    private static final Path ETUDE = Path.of("src", "test", "resources", "vik", "blues-etude-01-vik");
    /**
     * Regression floors for the ink similarity ({@code full}, 1 is identical), a little under what is measured:
     * up to the first note against MuseScore the AWT strip reaches 0.82, the JavaFX strip 0.82 and the 3D view
     * from above 0.80 (the title texts and fonts differ); over the first 8 notes the JavaFX strip reaches 0.99
     * and the 3D view 0.95 against the AWT strip, which has the same layout. The numbers of a run are printed as
     * {@code STRIPCMP}, the pictures and overlays are written to {@code target/strip-compare}.
     */
    private static final double AWT_FLOOR = 0.78;
    private static final double STRIP_FLOOR = 0.78;
    private static final double FLY_OVER_FLOOR = 0.75;
    private static final double SAME_LAYOUT_FLOOR = 0.97;
    private static final double FLY_OVER_SAME_LAYOUT_FLOOR = 0.92;

    private static final Path REPORT = Path.of("target", "strip-compare");

    private static Score score;
    private static BufferedImage reference;
    private static LayoutResult layout;

    @BeforeAll
    static void setUp() throws Exception {
        System.setProperty("java.awt.headless", "true");
        Files.createDirectories(REPORT);
        score = ScoreFile.load(Path.of(ETUDE + ".mscz"));
        reference = referencePage();
        layout = ViewSnapshots.stripLayout(score);
    }

    /**
     * The first page of MuseScore's PDF, rasterised so that its staff lines are 10 px apart like the views'
     * (the PDF is vector, so the lines stay sharp at any resolution).
     */
    private static BufferedImage referencePage() {
        Path pdf = Path.of(ETUDE + ".pdf");
        Assumptions.assumeTrue(PdfRasterizer.pageCount(pdf).isPresent(), "PDFBox unavailable");
        float dpi = 150;
        BufferedImage page = PdfRasterizer.rasterizeAllPages(pdf, dpi).orElseThrow().get(0);
        dpi *= (float) (10.0 / ViewSnapshots.staffSpace(page));
        return PdfRasterizer.rasterizeAllPages(pdf, dpi).orElseThrow().get(0);
    }

    /** Pixels from the staff start to the right edge of the first {@code count} notes of the strip. */
    private static int widthOfFirst(int count) {
        double staffX = layout.systems().get(0).staves().get(0).x();
        NoteAnchor last = layout.noteAnchors().get(count - 1);
        return (int) Math.ceil(last.x() + last.width() / 2 - staffX) + 6;
    }

    /** The first system: the staff and the room for ledger lines, stems, articulations and lyrics below it. */
    private static final int SYSTEM_HEIGHT = 90;

    private static void check(String name, BufferedImage ours, BufferedImage expected, int width, double floor)
            throws Exception {
        InkSimilarity.Result result = InkSimilarity.compare(ours, expected, width, SYSTEM_HEIGHT);
        ImageIO.write(ours, "png", REPORT.resolve(name + ".png").toFile());
        ImageIO.write(result.overlay(), "png", REPORT.resolve(name + "-overlay.png").toFile());
        System.out.printf(Locale.ROOT, "STRIPCMP %s symbols=%.3f full=%.3f width=%d%n", name, result.symbols(),
                result.full(), width);
        assertTrue(result.full() >= floor, () -> String.format(Locale.ROOT,
                "%s: similarity %.3f < %.3f, see %s", name, result.full(), floor,
                REPORT.resolve(name + "-overlay.png").toAbsolutePath()));
    }

    @Test
    void awtStripMatchesMuseScoreUpToTheFirstNote() throws Exception {
        check("awt-vs-musescore", ViewSnapshots.awtStrip(score), reference, widthOfFirst(1), AWT_FLOOR);
    }

    @Test
    void stripViewMatchesMuseScoreUpToTheFirstNote() throws Exception {
        Assumptions.assumeTrue(FxToolkit.available(), "JavaFX toolkit unavailable (headless)");
        check("strip-vs-musescore", ViewSnapshots.fxStrip(score), reference, widthOfFirst(1), STRIP_FLOOR);
    }

    @Test
    void flyOverFromAboveMatchesMuseScoreUpToTheFirstNote() throws Exception {
        Assumptions.assumeTrue(FxToolkit.available(), "JavaFX toolkit unavailable (headless)");
        BufferedImage flyOver = ViewSnapshots.fxFlyOverFromAbove(score);
        Assumptions.assumeTrue(flyOver != null, "3D unsupported on this platform");
        check("flyover-vs-musescore", flyOver, reference, widthOfFirst(1), FLY_OVER_FLOOR);
    }

    @Test
    void theViewsAgreeOnTheFirstNotes() throws Exception {
        Assumptions.assumeTrue(FxToolkit.available(), "JavaFX toolkit unavailable (headless)");
        BufferedImage awt = ViewSnapshots.awtStrip(score);
        int width = widthOfFirst(8);
        check("strip-vs-awt", ViewSnapshots.fxStrip(score), awt, width, SAME_LAYOUT_FLOOR);
        BufferedImage flyOver = ViewSnapshots.fxFlyOverFromAbove(score);
        Assumptions.assumeTrue(flyOver != null, "3D unsupported on this platform");
        check("flyover-vs-awt", flyOver, awt, width, FLY_OVER_SAME_LAYOUT_FLOOR);
    }
}
