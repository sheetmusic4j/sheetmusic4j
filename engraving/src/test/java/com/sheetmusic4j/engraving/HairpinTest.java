package com.sheetmusic4j.engraving;

import com.sheetmusic4j.core.musicxml.MusicXmlReader;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.placement.HairpinPlacement;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class HairpinTest {

    @Test
    void hairpinStoppingAfterTheLastNoteReachesTheMeasureEnd() throws Exception {
        String half = "<note><pitch><step>C</step><octave>5</octave></pitch><duration>2</duration>"
                + "<type>half</type></note>";
        String xml = "<score-partwise><part-list><score-part id=\"P1\"><part-name/></score-part></part-list>"
                + "<part id=\"P1\"><measure number=\"1\"><attributes><divisions>1</divisions></attributes>"
                + half
                + "<direction><direction-type><wedge type=\"diminuendo\"/></direction-type></direction>"
                + half
                + "<direction><direction-type><wedge type=\"stop\"/></direction-type></direction>"
                + "</measure></part></score-partwise>";
        LayoutOptions options = LayoutOptions.defaults();

        HairpinPlacement hairpin = new Engraver()
                .layout(new MusicXmlReader().read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))),
                        options)
                .staves().get(0).hairpins().get(0);

        assertTrue(hairpin.x2() - hairpin.x1() > 10 * options.staffLineGap(),
                "hairpin should span the second half note, was " + (hairpin.x2() - hairpin.x1()));
    }
}
