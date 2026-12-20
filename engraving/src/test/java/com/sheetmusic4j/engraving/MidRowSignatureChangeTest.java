package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.abc.AbcReader;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.glyph.Glyph;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A key or time change in the middle of a system is printed there. */
class MidRowSignatureChangeTest {

    private static LayoutResult layout(String body) {
        Score score = new AbcReader().read(
                new ByteArrayInputStream(("X:1\nM:4/4\nL:1/4\nK:C\n" + body).getBytes(StandardCharsets.UTF_8)));
        return new Engraver().layout(score, LayoutOptions.defaults());
    }

    private static long count(LayoutResult layout, Glyph glyph) {
        assertEquals(1, layout.systems().size());
        return layout.systems().get(0).staves().get(0).glyphs().stream()
                .filter(g -> g.glyph() == glyph)
                .count();
    }

    @Test
    void newKeyAndTimeAreDrawn() {
        LayoutResult layout = layout("CDEF|[K:D]DEFG|[M:3/4]ABc|]\n");

        assertEquals(2, count(layout, Glyph.ACCIDENTAL_SHARP));
        assertEquals(1, count(layout, Glyph.TIME_DIGIT_3));
    }

    @Test
    void naturalsCancelTheOldKey() {
        assertEquals(2, count(layout("[K:D]DEFG|[K:C]CDEF|]\n"), Glyph.ACCIDENTAL_NATURAL));
    }
}
