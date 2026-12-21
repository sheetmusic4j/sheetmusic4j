package com.sheetmusic4j.core.musescore;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.TimeSignature;

/** What one staff's measure contributes: its voices, the marks between notes, and key, time, clef and barlines. */
final class StaffMeasure {

    /** A chord symbol or text placed at a time within the measure, with no length of its own. */
    record Untimed(Fraction onset, MusicElement element) {
    }

    /** The events of one voice of one staff. */
    record Voice(int staff, int voice, List<Ev> events) {
    }

    final List<Voice> voices = new ArrayList<>();
    final List<Untimed> untimed = new ArrayList<>();
    KeySignature key;
    TimeSignature time;
    Clef clef;
    boolean startRepeat;
    boolean endRepeat;
    Barline.Style endStyle;
}
