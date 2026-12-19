package com.sheetmusic4j.core.midi;

import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Measure;
import org.junit.jupiter.api.Test;

import javax.sound.midi.MidiEvent;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MidiFinalBarlineTest {

    @Test
    void onlyTheLastMeasureEndsWithAFinalBarline() throws Exception {
        Sequence sequence = new Sequence(Sequence.PPQ, 480);
        Track track = sequence.createTrack();
        // Two whole notes: two measures of 4/4.
        for (int i = 0; i < 2; i++) {
            track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, 60, 90), i * 1920L));
            track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, 60, 0), (i + 1) * 1920L));
        }

        List<Measure> measures = new MidiImporter().fromSequence(sequence).parts().get(0).measures();

        assertTrue(measures.get(0).barline().isEmpty());
        assertEquals(Barline.Style.FINAL, measures.get(1).barline().orElseThrow().style());
    }
}
