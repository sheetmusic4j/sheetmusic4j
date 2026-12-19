package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PreferredSystemBreakTest {

    /** Six whole-note measures; the document starts a system at the third. */
    private static List<Integer> measuresPerSystem(double width) {
        Part.Builder part = Part.builder("P1");
        for (int i = 0; i < 6; i++) {
            part.addMeasure(Measure.builder(i + 1)
                    .preferSystemBreak(i == 2)
                    .addElement(Note.builder().pitch(new Pitch(Step.C, 5))
                            .duration(new Duration(4, 1)).type(NoteType.WHOLE).build())
                    .build());
        }
        LayoutOptions options = LayoutOptions.builder().systemWidth(width).build();
        return new Engraver().layout(Score.builder().addPart(part.build()).build(), options)
                .systems().stream().map(s -> s.staves().get(0).measures().size()).toList();
    }

    @Test
    void followsTheDocumentWhenItsSystemsFit() {
        assertEquals(List.of(2, 4), measuresPerSystem(2000));
    }

    @Test
    void ignoresTheDocumentWhenOneOfItsSystemsIsTooWide() {
        // Room for three measures: the four-measure system cannot be kept.
        assertEquals(List.of(3, 3), measuresPerSystem(500));
    }
}
