package com.sheetmusic4j.core.musicxml;

import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Measure;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicXmlReaderBarlineTest {

    private static final String REST =
            "<note><rest/><duration>4</duration><voice>1</voice><type>whole</type></note>";

    private static List<Measure> read(String... measureBodies) throws Exception {
        StringBuilder xml = new StringBuilder("<score-partwise version=\"4.0\"><part-list>"
                + "<score-part id=\"P1\"><part-name/></score-part></part-list><part id=\"P1\">");
        for (int i = 0; i < measureBodies.length; i++) {
            xml.append("<measure number=\"").append(i + 1).append("\">").append(measureBodies[i])
                    .append("</measure>");
        }
        xml.append("</part></score-partwise>");
        return new MusicXmlReader()
                .read(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)))
                .parts().get(0).measures();
    }

    @Test
    void readsSystemAndPageBreaks() throws Exception {
        List<Measure> measures = read(REST,
                "<print new-system=\"yes\"><system-layout><system-distance>90</system-distance>"
                        + "</system-layout></print>" + REST,
                "<print new-page=\"yes\"/>" + REST);

        assertFalse(measures.get(0).preferSystemBreak());
        assertTrue(measures.get(1).preferSystemBreak());
        assertTrue(measures.get(2).preferSystemBreak());
        assertEquals(1, measures.get(1).elements().size());
    }

    @Test
    void readsBarStylesAndRepeats() throws Exception {
        List<Measure> measures = read(
                "<barline location=\"left\"><bar-style>heavy-light</bar-style>"
                        + "<repeat direction=\"forward\"/></barline>" + REST,
                REST + "<barline location=\"right\"><bar-style>light-light</bar-style></barline>",
                REST + "<barline><bar-style>light-heavy</bar-style><repeat direction=\"backward\"/></barline>",
                REST + "<barline location=\"right\"><bar-style>light-heavy</bar-style></barline>");

        assertTrue(measures.get(0).leadingRepeatStart());
        assertEquals(Barline.Style.DOUBLE, measures.get(1).barline().orElseThrow().style());
        assertEquals(Barline.Repeat.BACKWARD, measures.get(2).barline().orElseThrow().repeat());
        assertEquals(new Barline(Barline.Style.FINAL, Barline.Repeat.NONE),
                measures.get(3).barline().orElseThrow());
    }

    @Test
    void endingCoversEveryMeasureFromStartToStop() throws Exception {
        List<Measure> measures = read(
                "<barline location=\"left\"><ending number=\"1\" type=\"start\"/></barline>" + REST,
                REST,
                REST + "<barline location=\"right\"><ending number=\"1\" type=\"stop\"/></barline>",
                REST);

        for (int i = 0; i < 3; i++) {
            assertEquals("1", measures.get(i).ending().orElseThrow());
        }
        assertTrue(measures.get(3).ending().isEmpty());
    }
}
