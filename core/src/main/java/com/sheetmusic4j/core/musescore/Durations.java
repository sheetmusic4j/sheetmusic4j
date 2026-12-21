package com.sheetmusic4j.core.musescore;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.NoteType;

/** Note values as fractions of a whole note, and rests of standard lengths. */
final class Durations {

    private static final Fraction SMALLEST = wholeFraction(NoteType.HUNDRED_TWENTY_EIGHTH);

    private Durations() {
    }

    static Fraction wholeFraction(NoteType type) {
        return switch (type) {
            case MAXIMA -> Fraction.of(8);
            case LONG -> Fraction.of(4);
            case BREVE -> Fraction.of(2);
            case WHOLE -> Fraction.of(1);
            case HALF -> Fraction.of(1, 2);
            case QUARTER -> Fraction.of(1, 4);
            case EIGHTH -> Fraction.of(1, 8);
            case SIXTEENTH -> Fraction.of(1, 16);
            case THIRTY_SECOND -> Fraction.of(1, 32);
            case SIXTY_FOURTH -> Fraction.of(1, 64);
            case HUNDRED_TWENTY_EIGHTH -> Fraction.of(1, 128);
        };
    }

    /** The note type MuseScore calls {@code value}, or null when unknown. */
    static NoteType noteTypeOf(String value) {
        return switch (value) {
            case "long" -> NoteType.LONG;
            case "breve" -> NoteType.BREVE;
            case "whole" -> NoteType.WHOLE;
            case "half" -> NoteType.HALF;
            case "quarter" -> NoteType.QUARTER;
            case "eighth" -> NoteType.EIGHTH;
            case "16th" -> NoteType.SIXTEENTH;
            case "32nd" -> NoteType.THIRTY_SECOND;
            case "64th" -> NoteType.SIXTY_FOURTH;
            case "128th" -> NoteType.HUNDRED_TWENTY_EIGHTH;
            default -> null;
        };
    }

    /** The largest note type, a whole note at most, that fits in {@code length}. */
    static NoteType largestFitting(Fraction length) {
        for (NoteType type : NoteType.values()) {
            if (type.ordinal() >= NoteType.WHOLE.ordinal() && wholeFraction(type).compareTo(length) <= 0) {
                return type;
            }
        }
        return NoteType.HUNDRED_TWENTY_EIGHTH;
    }

    /** Rests of standard lengths, largest first, covering {@code length} from {@code from}. */
    static List<Ev> restPieces(Fraction from, Fraction length, boolean visible) {
        List<Ev> pieces = new ArrayList<>();
        Fraction at = from;
        Fraction left = length;
        while (left.compareTo(SMALLEST) >= 0) {
            NoteType type = largestFitting(left);
            Fraction piece = wholeFraction(type);
            if (piece.compareTo(left) > 0) {
                break;
            }
            Ev rest = new Ev();
            rest.rest = true;
            rest.visible = visible;
            rest.type = type;
            rest.onset = at;
            rest.dur = piece;
            pieces.add(rest);
            at = at.plus(piece);
            left = left.minus(piece);
        }
        return pieces;
    }
}
