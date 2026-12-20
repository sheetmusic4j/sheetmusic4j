package com.sheetmusic4j.core.midi;

import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.NoteType;

import java.util.ArrayList;
import java.util.List;

/** Turns a length in ticks into the note values that write it. */
final class MidiNotation {

    /** One written value: its length in ticks and how it looks; {@code type} is null if unwritable. */
    record Value(long ticks, NoteType type, int dots, boolean triplet) {
    }

    private static final NoteType[] TYPES = {NoteType.WHOLE, NoteType.HALF, NoteType.QUARTER, NoteType.EIGHTH,
            NoteType.SIXTEENTH, NoteType.THIRTY_SECOND, NoteType.SIXTY_FOURTH};

    private MidiNotation() {
    }

    /** The values, longest first, that together last {@code ticks}. */
    static List<Value> split(long ticks, int divisions) {
        Value single = exact(ticks, divisions);
        if (single != null) {
            return List.of(single);
        }
        List<Value> values = new ArrayList<>();
        long rest = ticks;
        while (rest > 0) {
            Value next = exact(rest, divisions);
            for (int i = 0; next == null && i < TYPES.length; i++) {
                Fraction length = TYPES[i].quarters(0).times(Fraction.of(divisions, 1));
                if (length.denominator() == 1 && length.numerator() <= rest) {
                    next = new Value(length.numerator(), TYPES[i], 0, false);
                }
            }
            if (next == null) {
                next = new Value(rest, null, 0, false);
            }
            values.add(next);
            rest -= next.ticks();
        }
        return values;
    }

    /** The one plain, dotted or triplet value lasting exactly {@code ticks}, or null. */
    private static Value exact(long ticks, int divisions) {
        Fraction quarters = Fraction.of(ticks, divisions);
        for (NoteType type : TYPES) {
            for (int dots = 0; dots <= 1; dots++) {
                if (quarters.equals(type.quarters(dots))) {
                    return new Value(ticks, type, dots, false);
                }
            }
        }
        for (NoteType type : TYPES) {
            if (quarters.equals(type.quarters(0).times(Fraction.of(2, 3)))) {
                return new Value(ticks, type, 0, true);
            }
        }
        return null;
    }
}
