package com.sheetmusic4j.core.musicxml;

import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class HiddenPartNameTest {

    @Test
    void printObjectNoHidesTheNameAndSurvivesARoundTrip() {
        String xml = """
                <score-partwise><part-list><score-part id="P1">
                <part-name print-object="no">MusicXML Part</part-name>
                </score-part></part-list>
                <part id="P1"><measure number="1"/></part></score-partwise>
                """;
        Score score = new MusicXmlReader().read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        new MusicXmlWriter().write(score, written);
        Score again = new MusicXmlReader().read(new ByteArrayInputStream(written.toByteArray()));

        for (Part part : new Part[] {score.parts().get(0), again.parts().get(0)}) {
            assertEquals("MusicXML Part", part.name());
            assertFalse(part.namePrinted());
        }
    }
}
