package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.musicxml.MusicXmlReader;
import com.sheetmusic4j.core.musicxml.MusicXmlWriter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A line of ABC music is a line of the score, unless it ends in a backslash. */
class AbcLineBreakTest {

    private static final String TUNE = "X:1\nK:C\nCDEF | GABc |\ncBAG | \\\nFEDC |\nC4 |]\n";

    private static List<Integer> breaks(Score score) {
        return score.parts().get(0).measures().stream()
                .filter(Measure::preferSystemBreak)
                .map(Measure::number)
                .toList();
    }

    @Test
    void aLineOpeningWithABarLineStillStartsASystem() {
        String tune = "X:1\nK:C\nCDEF | GABc :|\n|: cBAG | FEDC :|\n";
        assertEquals(List.of(3), breaks(new AbcReader().read(
                new ByteArrayInputStream(tune.getBytes(StandardCharsets.UTF_8)))));
    }

    @Test
    void lineBreaksAreKeptAndSurviveMusicXml() {
        Score score = new AbcReader().read(new ByteArrayInputStream(TUNE.getBytes(StandardCharsets.UTF_8)));
        assertEquals(List.of(3, 5), breaks(score));

        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        new MusicXmlWriter().write(score, xml);
        assertEquals(List.of(3, 5), breaks(new MusicXmlReader().read(new ByteArrayInputStream(xml.toByteArray()))));
    }
}
