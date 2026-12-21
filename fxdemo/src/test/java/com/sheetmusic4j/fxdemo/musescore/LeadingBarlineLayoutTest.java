package com.sheetmusic4j.fxdemo.musescore;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sheetmusic4j.core.io.ScoreFile;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.Engraver;
import com.sheetmusic4j.engraving.layout.LayoutMode;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.engraving.layout.MeasureLayout;
import com.sheetmusic4j.engraving.layout.NoteAnchor;
import com.sheetmusic4j.engraving.layout.PlaybackTimeline;
import com.sheetmusic4j.fxviewer.view.FlyOverSheetView;
import com.sheetmusic4j.fxviewer.view.StripSheetView;

import javafx.application.Platform;

/**
 * A score that opens with a repeat start (the blues etude does) draws the barline before its first note: in the
 * page, the single-line strip and the 3D fly-over view alike. The strip once placed time zero before that barline,
 * so the first note, the cursor and the hopping balls started in front of it.
 */
class LeadingBarlineLayoutTest {

    private static final String ETUDE = "src/test/resources/vik/blues-etude-01-vik.";

    private static Score load(String extension) throws Exception {
        return ScoreFile.load(Path.of(ETUDE + extension));
    }

    /** Asserts that the first note, and the playback cursor at time zero, lie after the opening barline. */
    private static void assertFirstNoteAfterBarline(LayoutResult layout, String view) {
        MeasureLayout first = layout.systems().get(0).staves().get(0).measures().get(0);
        assertNotNull(first.leadingBarline(), view + ": the etude opens with a repeat start");
        NoteAnchor note = layout.noteAnchors().get(0);
        assertTrue(note.x() > first.leadingBarlineX(),
                view + ": first note at " + note.x() + " must be after the barline at " + first.leadingBarlineX());
        double cursor = PlaybackTimeline.of(layout).cursorX(0);
        assertTrue(cursor > first.leadingBarlineX(),
                view + ": the cursor at time zero (" + cursor + ") must be after the barline");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mscz", "mxl"})
    void pageLayoutPlacesTheFirstNoteAfterTheBarline(String extension) throws Exception {
        LayoutResult layout = new Engraver().layout(load(extension), LayoutOptions.defaults());
        assertFirstNoteAfterBarline(layout, "page/" + extension);
    }

    @ParameterizedTest
    @ValueSource(strings = {"mscz", "mxl"})
    void stripLayoutPlacesTheFirstNoteAfterTheBarline(String extension) throws Exception {
        LayoutResult layout = new Engraver().layout(load(extension),
                LayoutOptions.defaults().toBuilder().layoutMode(LayoutMode.STRIP).build());
        assertFirstNoteAfterBarline(layout, "strip/" + extension);
    }

    @Test
    void singleLineViewPlacesTheFirstNoteAfterTheBarline() throws Exception {
        Score score = load("mscz");
        LayoutResult layout = onFxThread(() -> {
            StripSheetView view = new StripSheetView();
            view.setScore(score);
            return view.getLayout();
        });
        assertFirstNoteAfterBarline(layout, "StripSheetView");
    }

    @Test
    void flyOverViewPlacesTheFirstNoteAfterTheBarline() throws Exception {
        Score score = load("mscz");
        LayoutResult layout = onFxThread(() -> {
            FlyOverSheetView view = new FlyOverSheetView();
            view.setScore(score);
            return view.getLayout();
        });
        assertFirstNoteAfterBarline(layout, "FlyOverSheetView");
    }

    private static <T> T onFxThread(Callable<T> work) throws Exception {
        Assumptions.assumeTrue(FxToolkit.available(), "JavaFX toolkit unavailable (headless)");
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
