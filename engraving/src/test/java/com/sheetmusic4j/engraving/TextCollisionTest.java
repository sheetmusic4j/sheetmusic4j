package com.sheetmusic4j.engraving;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.placement.TextPlacement;

/** Texts above the staff on the same beat stack instead of printing over each other. */
class TextCollisionTest {

    @Test
    void tempoMarkAndStyleTextOnTheSameBeatDoNotOverlap() {
        Measure measure = Measure.builder(1)
                .attributes(Attributes.builder().divisions(1).keySignature(KeySignature.cMajor())
                        .timeSignature(TimeSignature.fourFour()).clef(Clef.treble()).build())
                .addElement(new Direction(new DirectionType.Words("Swing", false, false), Placement.ABOVE))
                .addElement(new Direction(new DirectionType.Metronome(NoteType.QUARTER, false, 188),
                        Placement.ABOVE))
                .addElement(Note.builder().pitch(new Pitch(Step.C, 4)).duration(new Duration(4, 1))
                        .type(NoteType.WHOLE).build())
                .build();
        Score score = Score.builder().addPart(Part.builder("P1").addMeasure(measure).build()).build();

        var texts = new Engraver().layout(score, LayoutOptions.defaults()).texts();
        TextPlacement words = texts.stream().filter(t -> t.category() == MarkingCategory.DIRECTION).findFirst()
                .orElseThrow();
        TextPlacement tempo = texts.stream().filter(t -> t.category() == MarkingCategory.TEMPO).findFirst()
                .orElseThrow();
        assertTrue(Math.abs(words.y() - tempo.y()) >= words.fontSize(),
                "tempo at " + tempo.y() + " and words at " + words.y() + " overlap");
    }
}
