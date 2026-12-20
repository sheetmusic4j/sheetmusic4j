package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.musicxml.MusicXmlReader;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The source document's own systems are kept, squeezed a little if needed. */
class DocumentSystemBreakTest {

    /** Eight measures of four quarters, with a new system at measure 5. */
    private static Score score() {
        StringBuilder xml = new StringBuilder("<score-partwise><part-list><score-part id=\"P1\">"
                + "<part-name/></score-part></part-list><part id=\"P1\">");
        for (int m = 1; m <= 8; m++) {
            xml.append("<measure number=\"").append(m).append("\">");
            if (m == 1) {
                xml.append("<attributes><divisions>1</divisions></attributes>");
            }
            if (m == 5) {
                xml.append("<print new-system=\"yes\"/>");
            }
            xml.append("<note><pitch><step>C</step><octave>5</octave></pitch><duration>1</duration>"
                    .concat("<type>quarter</type></note>").repeat(4));
            xml.append("</measure>");
        }
        xml.append("</part></score-partwise>");
        return new MusicXmlReader().read(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static int systems(double width) {
        return new Engraver().layout(score(), LayoutOptions.builder().systemWidth(width).build()).systems().size();
    }

    @Test
    void documentSystemsAreKeptWhenSqueezedMeasuresFit() {
        assertEquals(2, systems(2000), "no break besides the document's own");
        assertEquals(2, systems(700), "four measures per system still fit, squeezed");
    }

    @Test
    void tooNarrowAViewBreaksByWidthInstead() {
        assertTrue(systems(300) > 2);
    }
}
