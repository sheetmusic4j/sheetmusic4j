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

import static org.junit.jupiter.api.Assertions.assertTrue;

class EndingClearanceTest {

    private static double staffTop(String ending) {
        Score score = Score.builder().workTitle("Title")
                .addPart(Part.builder("P1").addMeasure(Measure.builder(1).ending(ending)
                        .addElement(Note.builder().pitch(new Pitch(Step.C, 5))
                                .duration(new Duration(4, 1)).type(NoteType.WHOLE).build())
                        .build()).build())
                .build();
        return new Engraver().layout(score, LayoutOptions.defaults()).staves().get(0).y();
    }

    @Test
    void endingBracketGetsRoomBelowTheTitle() {
        assertTrue(staffTop("1") > staffTop(null));
    }
}
