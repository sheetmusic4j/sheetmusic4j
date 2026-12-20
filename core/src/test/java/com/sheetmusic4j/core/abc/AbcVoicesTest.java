package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbcVoicesTest {

    private static Score read(String abc) {
        return new AbcReader().read(new ByteArrayInputStream(abc.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void bracedVoicesBecomeStavesOfOnePartPlayingTogether() {
        Score score = read("""
                X:1
                T:Two hands
                M:4/4
                L:1/4
                %%score {(1 2) 3}
                V:1 clef=treble name="Piano"
                V:3 clef=bass
                K:C
                V:1
                cdef|g4|]
                V:2
                E4|D4|]
                V:3
                C,4|G,,4|]
                """);

        assertEquals("Two hands", score.workTitle().orElseThrow());
        assertEquals(1, score.parts().size());
        Part piano = score.parts().get(0);
        assertEquals("Piano", piano.name());
        assertEquals(2, piano.measures().size());
        assertEquals(List.of(Clef.treble(), Clef.bass()),
                piano.measures().get(0).attributes().orElseThrow().clefs());
        List<String> placed = MeasureTiming.of(piano.measures().get(0)).elements().stream()
                .filter(t -> t.onset().equals(Fraction.ZERO))
                .map(t -> (Note) t.element())
                .map(n -> n.pitch().step() + "" + n.pitch().octave() + " s" + n.staff() + "v" + n.voice())
                .toList();
        assertEquals(List.of("C5 s1v1", "E4 s1v2", "C3 s2v5"), placed);
    }

    @Test
    void voicesWithoutScoreLayoutAreSeparatePartsAndInlineFieldsSwitchVoice() {
        Score score = read("""
                X:1
                L:1/4
                K:C
                [V:a] cdef|
                [V:b bass] C,4|
                """);

        assertEquals(2, score.parts().size());
        assertEquals(1, score.parts().get(1).measures().size());
        assertEquals(Clef.bass(), score.parts().get(1).measures().get(0).attributes().orElseThrow().clefs().get(0));
    }
}
