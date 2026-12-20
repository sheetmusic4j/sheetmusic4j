package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.abc.AbcReader;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every verse gets its own row under the staff, and the next system makes room for it. */
class LyricVerseTest {

    private static LayoutResult layout(String words) {
        String tune = "X:1\nL:1/4\nK:C\nCDEF|\n" + words + "CDEF|]\n";
        Score score = new AbcReader().read(new ByteArrayInputStream(tune.getBytes(StandardCharsets.UTF_8)));
        return new Engraver().layout(score, LayoutOptions.defaults());
    }

    private static double baseline(LayoutResult result, String text) {
        return result.texts().stream()
                .filter(t -> t.text().equals(text))
                .findFirst()
                .orElseThrow()
                .y();
    }

    @Test
    void secondVerseSitsUnderTheFirst() {
        LayoutResult one = layout("w:one\n");
        LayoutResult two = layout("w:one\nw:uno\n");

        assertTrue(baseline(two, "uno") > baseline(two, "one"));
        assertEquals(baseline(one, "one"), baseline(two, "one"), 1e-6);
        assertTrue(two.height() > one.height());
    }
}
