package com.sheetmusic4j.core.midi;

import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.TimeSignature;
import org.junit.jupiter.api.Test;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MidiNotationImportTest {

    private static final int Q = 480;

    private static void meta(Track track, int type, byte... data) throws Exception {
        track.add(new MidiEvent(new MetaMessage(type, data, data.length), 0));
    }

    private static void note(Track track, int key, long start, long length) throws Exception {
        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, 0, key, 90), start));
        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, 0, key, 0), start + length));
    }

    private static Track named(Sequence sequence, String name) throws Exception {
        Track track = sequence.createTrack();
        meta(track, 0x03, name.getBytes(StandardCharsets.UTF_8));
        return track;
    }

    @Test
    void readsSignaturesNamesAndStaves() throws Exception {
        Sequence sequence = new Sequence(Sequence.PPQ, Q);
        Track conductor = named(sequence, "A title");
        meta(conductor, 0x58, (byte) 3, (byte) 2, (byte) 24, (byte) 8);
        meta(conductor, 0x59, (byte) 2, (byte) 0);
        note(named(sequence, "Piano"), 74, 0, 3 * Q);
        note(named(sequence, "Piano"), 50, 0, 3 * Q);

        Score score = new MidiImporter().fromSequence(sequence);

        assertEquals("A title", score.workTitle().orElseThrow());
        Part piano = score.parts().get(0);
        assertEquals(1, score.parts().size());
        assertEquals("Piano", piano.name());
        Attributes attributes = piano.measures().get(0).attributes().orElseThrow();
        assertEquals(new TimeSignature(3, 4), attributes.timeSignature().orElseThrow());
        assertEquals(new KeySignature(2), attributes.keySignature().orElseThrow());
        assertEquals(List.of(Clef.treble(), Clef.bass()), attributes.clefs());
    }

    @Test
    void writesChordsBeamsVoicesAndTies() throws Exception {
        Sequence sequence = new Sequence(Sequence.PPQ, Q);
        Track track = sequence.createTrack();
        // m1: a chord, two beamed eighths, then a half note tied into m2.
        note(track, 60, 0, Q);
        note(track, 64, 0, Q);
        note(track, 62, Q, Q / 2);
        note(track, 64, Q + Q / 2, Q / 2);
        note(track, 65, 2 * Q, 3 * Q);
        // A lower note held underneath goes to a second voice.
        note(track, 48, 4 * Q, 4 * Q);

        List<Measure> measures = new MidiImporter().fromSequence(sequence).parts().get(0).measures();

        List<?> first = measures.get(0).elements();
        assertTrue(first.get(0) instanceof Chord);
        assertEquals(NoteType.EIGHTH, ((Note) first.get(1)).type());
        assertEquals(1, ((Note) first.get(1)).beams().size());
        assertTrue(((Note) first.get(3)).tieStart());
        Note tied = (Note) measures.get(1).elements().get(0);
        assertTrue(tied.tieStop());
        assertEquals(2, measures.get(1).elements().stream()
                .filter(e -> e instanceof Note n && n.voice() == 2)
                .map(e -> (Note) e)
                .findFirst().orElseThrow().voice());
    }
}
