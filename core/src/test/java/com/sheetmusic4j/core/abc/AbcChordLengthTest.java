package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.NoteType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbcChordLengthTest {

    private static List<MusicElement> read(String body) {
        String abc = "X:1\nM:4/4\nL:1/16\nK:C\n" + body + "\n";
        return new AbcReader().read(new ByteArrayInputStream(abc.getBytes(StandardCharsets.UTF_8)))
                .parts().get(0).measures().get(0).elements();
    }

    @Test
    void appliesTheLengthAfterTheChordToItsNotes() {
        List<MusicElement> elements = read("[CEG]4 [C2E2]3 |]");

        Chord quarter = (Chord) elements.get(0);
        assertEquals(Fraction.of(1, 1), quarter.duration().quarters());
        assertEquals(NoteType.QUARTER, quarter.notes().get(2).type());
        // Lengths inside and outside the brackets multiply.
        assertEquals(Fraction.of(3, 2), ((Chord) elements.get(1)).duration().quarters());
    }

    @Test
    void countsAChordAsOneTupletMember() {
        List<MusicElement> elements = read("(3[CE]2D2E2 F2 |]");

        assertEquals(Fraction.of(1, 3), ((Chord) elements.get(0)).duration().quarters());
        assertEquals(Fraction.of(1, 3), ((com.sheetmusic4j.core.model.Note) elements.get(2)).duration().quarters());
        assertEquals(Fraction.of(1, 2), ((com.sheetmusic4j.core.model.Note) elements.get(3)).duration().quarters());
    }
}
