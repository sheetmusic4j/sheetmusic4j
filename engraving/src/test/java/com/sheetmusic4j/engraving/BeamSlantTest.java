package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.abc.AbcReader;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.engraving.placement.BeamPlacement;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeamSlantTest {

    private static final LayoutOptions OPTIONS = LayoutOptions.builder().systemWidth(1000).build();

    private static BeamPlacement beam(String notes) {
        String abc = "X:1\nM:4/4\nL:1/8\nK:C\n" + notes + " z4 |]\n";
        LayoutResult layout = new Engraver().layout(
                new AbcReader().read(new ByteArrayInputStream(abc.getBytes(StandardCharsets.UTF_8))), OPTIONS);
        return layout.systems().get(0).staves().get(0).beams().get(0);
    }

    @Test
    void slantsTowardsTheLastNoteByAtMostOneStaffSpace() {
        BeamPlacement rising = beam("CDEc");
        double slant = rising.y1() - rising.y2();

        assertTrue(slant > 0, "a rising run has a rising beam, got " + rising);
        assertEquals(OPTIONS.staffLineGap(), slant, 1e-6);
    }

    @Test
    void isFlatWhenAnInnerNoteReachesFurtherThanBothEnds() {
        BeamPlacement concave = beam("CGDE");

        assertEquals(concave.y1(), concave.y2(), 1e-6);
    }
}
