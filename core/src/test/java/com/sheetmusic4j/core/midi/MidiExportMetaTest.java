package com.sheetmusic4j.core.midi;

import com.sheetmusic4j.core.abc.AbcReader;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The exported file carries title and signatures, and a tied note sounds once. */
class MidiExportMetaTest {

    @Test
    void writesSignaturesAndHoldsTies() {
        String tune = "X:1\nT:Held\nM:3/4\nL:1/4\nQ:1/4=90\nK:D\nD2 F-|F3|]\n";
        Score score = new AbcReader().read(new ByteArrayInputStream(tune.getBytes(StandardCharsets.UTF_8)));

        Sequence sequence = new MidiExporter().toSequence(score);

        int noteOns = 0;
        for (Track track : sequence.getTracks()) {
            for (int i = 0; i < track.size(); i++) {
                if (track.get(i).getMessage() instanceof ShortMessage message
                        && message.getCommand() == ShortMessage.NOTE_ON && message.getData2() > 0) {
                    noteOns++;
                }
            }
        }
        assertEquals(2, noteOns);

        Score again = new MidiImporter().fromSequence(sequence);
        assertEquals("Held", again.workTitle().orElseThrow());
        var attributes = again.parts().get(0).measures().get(0).attributes().orElseThrow();
        assertEquals(3, attributes.timeSignature().orElseThrow().beats());
        assertEquals(2, attributes.keySignature().orElseThrow().fifths());
    }
}
