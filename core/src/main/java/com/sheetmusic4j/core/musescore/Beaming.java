package com.sheetmusic4j.core.musescore;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.internal.BeamRuns;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.TimeSignature;

/**
 * Beams a voice the way MuseScore groups notes by default: within a beat, eighths within half a bar in 4/4 (or a
 * dotted quarter in compound time), and every tuplet on its own.
 */
final class Beaming {

    private Beaming() {
    }

    static void beam(List<Ev> events, TimeSignature time) {
        Fraction beat = Fraction.of(1, time.beatType());
        boolean compound = time.beatType() == 8 && time.beats() % 3 == 0;
        Fraction eighthSpan = switch (time.beatType()) {
            case 4 -> time.beats() % 2 == 0 ? Fraction.of(1, 2) : beat;
            case 8 -> compound ? Fraction.of(3, 8) : beat;
            default -> beat;
        };
        if (compound) {
            beat = Fraction.of(3, 8);
        }
        List<Ev> group = new ArrayList<>();
        Ev previous = null;
        for (Ev ev : events) {
            if (ev.rest || ev.type.quarterValue() >= 1.0) {
                flush(group);
                previous = null;
                continue;
            }
            if (previous != null && startsNewGroup(previous, ev, beat, eighthSpan)) {
                flush(group);
            }
            group.add(ev);
            previous = ev;
        }
        flush(group);
    }

    private static boolean startsNewGroup(Ev previous, Ev ev, Fraction beat, Fraction eighthSpan) {
        if (previous.group != ev.group) {
            return true;
        }
        if (ev.group != null) {
            return false;
        }
        Fraction span = previous.type == NoteType.EIGHTH && ev.type == NoteType.EIGHTH ? eighthSpan : beat;
        boolean contiguous = previous.onset.plus(previous.dur).compareTo(ev.onset) == 0;
        return !contiguous || isMultiple(ev.onset, span);
    }

    private static boolean isMultiple(Fraction value, Fraction of) {
        return value.times(Fraction.of(of.denominator(), of.numerator())).denominator() == 1;
    }

    /** Gives the group's events their beams and empties the group. */
    private static void flush(List<Ev> group) {
        if (group.size() >= 2) {
            List<List<Beam>> beams = BeamRuns.of(group.stream().mapToInt(ev -> level(ev.type)).toArray());
            for (int i = 0; i < group.size(); i++) {
                group.get(i).beams.addAll(beams.get(i));
            }
        }
        group.clear();
    }

    /** The number of beams or flags of a note value. */
    private static int level(NoteType type) {
        return switch (type) {
            case EIGHTH -> 1;
            case SIXTEENTH -> 2;
            case THIRTY_SECOND -> 3;
            case SIXTY_FOURTH -> 4;
            case HUNDRED_TWENTY_EIGHTH -> 5;
            default -> 0;
        };
    }
}
