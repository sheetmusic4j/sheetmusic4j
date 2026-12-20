package com.sheetmusic4j.core.io;

import com.sheetmusic4j.core.abc.AbcReader;
import com.sheetmusic4j.core.lilypond.LilyPondReader;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.musicxml.MusicXmlReader;
import com.sheetmusic4j.core.musicxml.MusicXmlWriter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Staccatissimo and marcato are their own marks, not a staccato or an accent. */
class WedgeArticulationTest {

    private static final List<Articulation> WEDGES = List.of(Articulation.STACCATISSIMO, Articulation.MARCATO);

    private static List<Articulation> marks(Score score) {
        return score.parts().get(0).measures().stream()
                .flatMap(m -> m.elements().stream())
                .filter(Note.class::isInstance)
                .flatMap(e -> ((Note) e).articulations().stream())
                .toList();
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void abcDecorationsAreReadAndSurviveMusicXml() {
        Score score = new AbcReader().read(stream("X:1\nK:C\n!wedge!C !^!D |]\n"));
        assertEquals(WEDGES, marks(score));

        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        new MusicXmlWriter().write(score, xml);
        assertEquals(WEDGES, marks(new MusicXmlReader().read(new ByteArrayInputStream(xml.toByteArray()))));
    }

    @Test
    void lilyPondShorthandAndCommandsAreRead() {
        Score score = new LilyPondReader().read(stream("{ c'4-! d'-^ e'\\staccatissimo f'\\marcato }"));
        assertEquals(List.of(Articulation.STACCATISSIMO, Articulation.MARCATO,
                Articulation.STACCATISSIMO, Articulation.MARCATO), marks(score));
    }
}
