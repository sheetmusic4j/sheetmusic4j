package com.sheetmusic4j.core.model;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.junit.jupiter.api.Test;

class ChordTest {

    private static Note note(Step step) {
        return Note.builder().pitch(new Pitch(step, 4)).duration(new Duration(1, 1)).type(NoteType.QUARTER).build();
    }

    @Test
    void firstNoteOfANoteIsTheNote() {
        Note c = note(Step.C);
        assertSame(c, Chord.firstNoteOf(c));
    }

    @Test
    void firstNoteOfAChordIsItsFirstNote() {
        Note c = note(Step.C);
        assertSame(c, Chord.firstNoteOf(new Chord(List.of(c, note(Step.E)))));
    }

    @Test
    void firstNoteOfARestIsNull() {
        assertNull(Chord.firstNoteOf(Rest.builder().duration(new Duration(1, 1)).type(NoteType.QUARTER).build()));
    }
}
