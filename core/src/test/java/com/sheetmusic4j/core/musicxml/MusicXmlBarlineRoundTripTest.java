package com.sheetmusic4j.core.musicxml;

import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the writer used to drop: bar lines, repeats, endings, octave clefs and unnumbered clef changes. */
class MusicXmlBarlineRoundTripTest {

    private static final String XML = """
            <score-partwise><part-list><score-part id="P1"><part-name/></score-part></part-list><part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><clef><sign>G</sign><line>2</line>
                <clef-octave-change>-1</clef-octave-change></clef></attributes>
              <barline location="left"><bar-style>heavy-light</bar-style><repeat direction="forward"/></barline>
            </measure>
            <measure number="2">
              <barline location="left"><ending number="1" type="start"/></barline>
              <barline location="right"><bar-style>light-heavy</bar-style><ending number="1" type="stop"/>
                <repeat direction="backward"/></barline>
            </measure>
            <measure number="3">
              <attributes><clef><sign>F</sign><line>4</line></clef></attributes>
              <barline location="right"><bar-style>light-light</bar-style></barline>
            </measure>
            </part></score-partwise>
            """;

    private static Score read(byte[] xml) {
        return new MusicXmlReader().read(new ByteArrayInputStream(xml));
    }

    private static List<String> describe(Score score) {
        return score.parts().get(0).measures().stream()
                .map(m -> m.leadingBarline().orElse(null) + " " + m.barline().orElse(null) + " "
                        + m.ending().orElse(null) + " "
                        + m.attributes().map(a -> a.clefs().toString()).orElse(""))
                .toList();
    }

    @Test
    void barlinesEndingsAndClefsSurvive() {
        Score score = read(XML.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        new MusicXmlWriter().write(score, written);
        Score again = read(written.toByteArray());

        assertEquals(describe(score), describe(again));
        List<Measure> measures = again.parts().get(0).measures();
        assertEquals(Barline.Repeat.FORWARD, measures.get(0).leadingBarline().orElseThrow().repeat());
        assertEquals("1", measures.get(1).ending().orElseThrow());
        assertEquals(1, measures.get(2).attributes().orElseThrow().clefs().size(), "no phantom staff");
    }
}
