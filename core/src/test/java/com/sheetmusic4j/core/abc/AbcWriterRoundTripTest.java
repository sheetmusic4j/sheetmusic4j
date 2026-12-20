package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Writing a tune keeps what the reader understood of it. */
class AbcWriterRoundTripTest {

    private static final String TUNE = """
            X:1
            T:Round trip
            C:Nobody
            M:C
            L:1/8
            K:G clef=bass
            |: !f!"G".G2 {a}B2 ABcd |[1 e4 e4 :|[2 !fermata!e8 ||
            w: one two three * * * * * * syl- la
            [Q:1/4=90][K:D][M:3/4] f2 !<(!g2 !<)!a2 :: B6 |]
            """;

    private static Score read(String abc) {
        return new AbcReader().read(new ByteArrayInputStream(abc.getBytes(StandardCharsets.UTF_8)));
    }

    private static List<String> describe(Score score) {
        return score.parts().get(0).measures().stream().map(AbcWriterRoundTripTest::describe).toList();
    }

    private static String describe(Measure m) {
        return m.leadingBarline().orElse(null) + " " + m.barline().orElse(null) + " " + m.ending().orElse(null)
                + " " + m.preferSystemBreak()
                + " " + m.attributes().map(a -> a.clefs() + " " + a.keySignature().map(k -> k.fifths())
                        + " " + a.timeSignature()).orElse("")
                + " " + m.elements().stream().map(AbcWriterRoundTripTest::describe).toList();
    }

    private static String describe(MusicElement element) {
        if (element instanceof Note n) {
            return n.pitch() + " " + n.duration() + " " + n.articulations() + " " + n.graceNotes() + " " + n.lyrics()
                    + " " + n.beams();
        }
        return element.toString();
    }

    @Test
    void readWriteReadIsStable() {
        Score score = read(TUNE);
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        new AbcWriter().write(score, written);
        Score again = read(written.toString(StandardCharsets.UTF_8));

        assertEquals(score.workTitle(), again.workTitle(), written.toString());
        assertEquals(describe(score), describe(again), written.toString());
    }
}
