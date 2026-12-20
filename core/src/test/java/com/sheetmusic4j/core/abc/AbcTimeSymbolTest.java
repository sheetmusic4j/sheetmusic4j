package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.musicxml.MusicXmlReader;
import com.sheetmusic4j.core.musicxml.MusicXmlWriter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@code M:C} and {@code M:C|} are printed as symbols, also after a MusicXML round trip. */
class AbcTimeSymbolTest {

    private static TimeSignature time(Score score) {
        return score.parts().get(0).measures().get(0).attributes().orElseThrow().timeSignature().orElseThrow();
    }

    private static void check(String meter, TimeSignature expected) {
        String tune = "X:1\nM:" + meter + "\nK:C\nCDEF|]\n";
        Score score = new AbcReader().read(new ByteArrayInputStream(tune.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, time(score));

        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        new MusicXmlWriter().write(score, xml);
        assertEquals(expected, time(new MusicXmlReader().read(new ByteArrayInputStream(xml.toByteArray()))));
    }

    @Test
    void commonAndCutTimeKeepTheirSymbol() {
        check("C", new TimeSignature(4, 4, TimeSignature.Symbol.COMMON));
        check("C|", new TimeSignature(2, 2, TimeSignature.Symbol.CUT));
        check("4/4", new TimeSignature(4, 4));
    }
}
