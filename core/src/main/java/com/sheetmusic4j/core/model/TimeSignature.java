package com.sheetmusic4j.core.model;

/**
 * A time signature.
 *
 * @param beats    the number of beats per measure (the numerator)
 * @param beatType the note value that represents one beat (the denominator)
 * @param symbol   how the signature is printed
 */
public record TimeSignature(int beats, int beatType, Symbol symbol) {

    /** How a time signature is printed: as two numbers, or as the common or cut time "C". */
    public enum Symbol {
        NUMBERS, COMMON, CUT
    }

    /** A time signature printed as numbers. */
    public TimeSignature(int beats, int beatType) {
        this(beats, beatType, Symbol.NUMBERS);
    }

    public TimeSignature {
        if (beats <= 0) {
            throw new IllegalArgumentException("beats must be positive");
        }
        if (symbol == null) {
            symbol = Symbol.NUMBERS;
        }
        if (beatType <= 0) {
            throw new IllegalArgumentException("beatType must be positive");
        }
    }

    /** Creates a 4/4 time signature. */
    public static TimeSignature fourFour() {
        return new TimeSignature(4, 4);
    }

    /**
     * Length of one measure in quarter notes.
     *
     * @return the measure length as a quarter note value
     */
    public double measureLengthInQuarters() {
        return beats * (4.0 / beatType);
    }
}
