package com.sheetmusic4j.core.musescore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.TimeSignature;

class MuseScoreHelpersTest {

    private static Ev note(NoteType type, Fraction onset) {
        Ev ev = new Ev();
        ev.type = type;
        ev.onset = onset;
        ev.dur = Durations.wholeFraction(type);
        return ev;
    }

    @Test
    void parsesFractionsOfAWholeNote() {
        assertEquals(Fraction.of(-1, 2), MuseXml.fraction("-1/2"));
        assertEquals(Fraction.of(3), MuseXml.fraction("3"));
        assertEquals(Fraction.ZERO, MuseXml.fraction("x/y"));
        assertEquals(Fraction.ZERO, MuseXml.fraction(null));
    }

    @Test
    void fillsAGapWithTheLargestRestsFirst() {
        List<Ev> pieces = Durations.restPieces(Fraction.ZERO, Fraction.of(3, 4), false);
        assertEquals(List.of(NoteType.HALF, NoteType.QUARTER), pieces.stream().map(p -> p.type).toList());
        assertEquals(Fraction.of(1, 2), pieces.get(1).onset);
        assertEquals(false, pieces.get(0).visible);
    }

    @Test
    void beamsEighthsInFoursInCommonTimeAndHooksALoneSixteenth() {
        List<Ev> events = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) {
            events.add(note(NoteType.EIGHTH, Fraction.of(i, 8)));
        }
        Beaming.beam(events, TimeSignature.fourFour());
        assertEquals(Beam.State.BEGIN, events.get(0).beams.get(0).state());
        assertEquals(Beam.State.END, events.get(3).beams.get(0).state());
        assertEquals(Beam.State.BEGIN, events.get(4).beams.get(0).state());

        List<Ev> dotted = List.of(note(NoteType.EIGHTH, Fraction.ZERO), note(NoteType.SIXTEENTH, Fraction.of(1, 8)));
        Beaming.beam(dotted, TimeSignature.fourFour());
        assertEquals(Beam.State.BACKWARD_HOOK, dotted.get(1).beams.get(1).state());
    }

    @Test
    void doesNotBeamQuartersOrRests() {
        Ev quarter = note(NoteType.QUARTER, Fraction.ZERO);
        Ev rest = note(NoteType.EIGHTH, Fraction.of(1, 4));
        rest.rest = true;
        Beaming.beam(List.of(quarter, rest), TimeSignature.fourFour());
        assertEquals(List.of(), quarter.beams);
        assertEquals(List.of(), rest.beams);
    }

    @Test
    void translatesMuseScoreNames() {
        assertEquals(HarmonyKind.MINOR_SEVENTH, MuseValues.kindOf("m7"));
        assertEquals(HarmonyKind.OTHER, MuseValues.kindOf("7alt"));
        assertEquals(Accidental.DOUBLE_SHARP, MuseValues.accidentalOf("accidentalSharp2"));
        assertEquals(Accidental.NATURAL, MuseValues.accidentalOf("accidentalNatural"));
        assertNull(MuseValues.accidentalOf("accidentalQuarterToneFlat"));
        assertEquals(Articulation.STACCATISSIMO, MuseValues.articulationOf("articStaccatissimoAbove"));
        assertEquals(Articulation.STACCATO, MuseValues.articulationOf("articStaccatoBelow"));
        assertEquals(new Clef(ClefSign.G, 2, -1), MuseValues.clefOf("G8vb"));
        assertNull(MuseValues.clefOf("nonsense"));
        assertEquals(TimeSignature.Symbol.CUT, MuseValues.timeSymbolOf("allaBreve"));
    }
}
