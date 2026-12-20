package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.model.TabPosition;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.engraving.layout.StaffLayout;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A fretted part gets a second staff with the fret of each note on the line of its string. */
class TablatureTest {

    private static Score guitar() {
        Note note = Note.builder().pitch(new Pitch(Step.A, 4)).duration(new Duration(4, 1)).type(NoteType.WHOLE)
                .tabPosition(new TabPosition(2, 10)).build();
        return Score.builder()
                .addPart(Part.builder("P1").tabStrings(6).addMeasure(Measure.builder(1).addElement(note).build())
                        .build())
                .build();
    }

    @Test
    void fretNumberSitsOnItsString() {
        LayoutResult layout = new Engraver().layout(guitar(), LayoutOptions.defaults());

        List<StaffLayout> staves = layout.systems().get(0).staves();
        assertEquals(List.of(5, 6), staves.stream().map(StaffLayout::lines).toList());
        TextPlacement fret = layout.texts().stream().filter(t -> t.text().equals("10")).findFirst().orElseThrow();
        assertEquals(staves.get(1).lineY(1), fret.y() - fret.fontSize() * 0.35, 1e-6);
        assertEquals(layout.noteAnchors().get(0).x(), fret.x(), 1e-6);
    }

    @Test
    void hidingTablatureLeavesTheStaffOut() {
        LayoutResult layout = new Engraver().layout(guitar(),
                LayoutOptions.builder().hiddenCategories(Set.of(MarkingCategory.TABLATURE)).build());

        assertEquals(1, layout.systems().get(0).staves().size());
    }
}
