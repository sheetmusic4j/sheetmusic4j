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

/** Fermata and tenuto are read from every text format that can write them. */
class FermataTenutoTest {

    private static final List<List<Articulation>> FERMATA_THEN_TENUTO =
            List.of(List.of(Articulation.FERMATA), List.of(Articulation.TENUTO));

    private static List<List<Articulation>> articulations(Score score) {
        return score.parts().get(0).measures().stream()
                .flatMap(m -> m.elements().stream())
                .filter(Note.class::isInstance)
                .map(e -> ((Note) e).articulations())
                .toList();
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void abcShorthandAndNamedDecorations() throws Exception {
        String abc = "X:1\nM:2/4\nL:1/4\nK:C\nHc !tenuto!d|\n";

        assertEquals(FERMATA_THEN_TENUTO, articulations(new AbcReader().read(stream(abc))));
    }

    @Test
    void lilyPondCommandsAndDash() throws Exception {
        String ly = "\\relative c'' { c4\\fermata d4-- }";

        assertEquals(FERMATA_THEN_TENUTO, articulations(new LilyPondReader().read(stream(ly))));
    }

    @Test
    void musicXmlReadsWhatItWrites() throws Exception {
        String abc = "X:1\nM:2/4\nL:1/4\nK:C\nHc !tenuto!d|\n";
        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        new MusicXmlWriter().write(new AbcReader().read(stream(abc)), xml);

        assertEquals(FERMATA_THEN_TENUTO,
                articulations(new MusicXmlReader().read(new ByteArrayInputStream(xml.toByteArray()))));
    }
}
