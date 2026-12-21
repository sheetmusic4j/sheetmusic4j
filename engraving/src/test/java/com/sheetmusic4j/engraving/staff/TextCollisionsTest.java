package com.sheetmusic4j.engraving.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.TextMetrics;
import com.sheetmusic4j.engraving.placement.StemPlacement;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import com.sheetmusic4j.engraving.placement.TupletPlacement;

class TextCollisionsTest {

    private static final double GAP = 10;
    private static final TextMetrics METRICS = (text, size) -> text.length() * size * 0.5;

    private static TextPlacement text(String text, double x, double y) {
        return new TextPlacement(text, x, y, 16, TextPlacement.Align.LEFT, MarkingCategory.CHORD_SYMBOL);
    }

    private static TextCollisions with(List<StemPlacement> stems, List<TupletPlacement> tuplets) {
        return new TextCollisions(100, GAP, METRICS, List.of(), stems, List.of(), tuplets);
    }

    @Test
    void aFreeTextStaysWhereItIs() {
        TextPlacement free = text("Fm7", 0, 80);
        assertEquals(free, with(List.of(), List.of()).lift(free));
    }

    @Test
    void aTextIsLiftedAboveAStemThatReachesIt() {
        StemPlacement stem = new StemPlacement(5, 110, 60, null);
        TextPlacement lifted = with(List.of(stem), List.of()).lift(text("Fm7", 0, 80));
        assertTrue(lifted.y() < 60, "baseline " + lifted.y() + " must clear the stem tip at 60");
    }

    @Test
    void aTupletNumberAboveTheStaffIsAvoidedButOneBelowIsNot() {
        TupletPlacement above = new TupletPlacement(0, 30, 80, 3, false, true);
        TupletPlacement below = new TupletPlacement(0, 30, 80, 3, false, false);
        assertTrue(with(List.of(), List.of(above)).lift(text("B7", 0, 80)).y() < 80);
        assertEquals(80, with(List.of(), List.of(below)).lift(text("B7", 0, 80)).y());
    }

    @Test
    void textsOnTheSameBeatStackInsteadOfOverlapping() {
        TextCollisions collisions = with(List.of(), List.of());
        TextPlacement first = collisions.lift(text("Swing", 0, 80));
        TextPlacement second = collisions.lift(text("188", 0, 80));
        assertEquals(80, first.y());
        assertTrue(second.y() <= first.y() - 16 * 0.85, "the second text sits above the first");
    }
}
