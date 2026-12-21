package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Fraction;

/**
 * Parses ABC note-length suffixes (the digits/slashes trailing a note letter)
 * into a rational multiplier of the current unit note length ({@code L:}).
 *
 * <p>Examples (assuming {@code L:1/8}):
 * <ul>
 *   <li>{@code A} → {@code 1/1} (one eighth)</li>
 *   <li>{@code A2} → {@code 2/1} (a quarter)</li>
 *   <li>{@code A/} → {@code 1/2} (a sixteenth)</li>
 *   <li>{@code A/2} → {@code 1/2} (a sixteenth)</li>
 *   <li>{@code A3/2} → {@code 3/2} (dotted eighth)</li>
 *   <li>{@code A//} → {@code 1/4} (a thirty-second)</li>
 * </ul>
 */
final class AbcNoteLength {

    /** Result of parsing a length suffix from an input string. */
    record Parsed(Fraction multiplier, int consumed) {
    }

    private AbcNoteLength() {
    }

    /**
     * Parse the length suffix starting at {@code pos} of {@code input}. Returns
     * the multiplier and how many characters were consumed. When no digits or
     * slashes are present the multiplier is {@code 1/1} and {@code consumed}
     * is {@code 0}.
     */
    static Parsed parseSuffix(String input, int pos) {
        Digits numerator = digitsAt(input, pos);
        int num = numerator.present() ? numerator.value() : 1;
        int i = numerator.end();

        // Slashes and optional denominator digits.
        int slashCount = 0;
        while (i < input.length() && input.charAt(i) == '/') {
            slashCount++;
            i++;
        }
        int den = 1;
        if (slashCount > 0) {
            Digits denominator = digitsAt(input, i);
            i = denominator.end();
            // "A/" is /2, "A//" is /4, "A///" is /8; an explicit denominator wins over extra slashes.
            den = denominator.present() ? denominator.value() : 1 << slashCount;
            if (den == 0) {
                den = 1;
            }
        }
        return new Parsed(Fraction.of(num, den), i - pos);
    }

    /** The number written at a position, and where it ends; absent when no digit is there. */
    private record Digits(int value, int end, boolean present) {
    }

    private static Digits digitsAt(String input, int pos) {
        int i = pos;
        int value = 0;
        while (i < input.length() && Character.isDigit(input.charAt(i))) {
            value = value * 10 + (input.charAt(i) - '0');
            i++;
        }
        return new Digits(value, i, i > pos);
    }
}
