package com.sheetmusic4j.core.model;

/**
 * Where a note is played on a fretted instrument.
 *
 * @param string the string, counted from 1 for the top line of a tablature staff (the highest string)
 * @param fret   the fret, {@code 0} for the open string
 */
public record TabPosition(int string, int fret) {

    public TabPosition {
        if (string < 1 || fret < 0) {
            throw new IllegalArgumentException("Invalid tablature position: string " + string + ", fret " + fret);
        }
    }
}
