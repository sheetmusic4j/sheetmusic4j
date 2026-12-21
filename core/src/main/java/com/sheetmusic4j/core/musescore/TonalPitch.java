package com.sheetmusic4j.core.musescore;

import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Step;

/** MuseScore's tonal pitch class ({@code tpc}): the position on the line of fifths, 14 being C. */
final class TonalPitch {

    private static final Step[] STEPS = {Step.F, Step.C, Step.G, Step.D, Step.A, Step.E, Step.B};

    private TonalPitch() {
    }

    static Step step(int tpc) {
        return STEPS[Math.floorMod(tpc + 1, 7)];
    }

    /** -1 for a flat, +1 for a sharp and so on. */
    static int alter(int tpc) {
        return Math.floorDiv(tpc + 1, 7) - 2;
    }

    /** The spelled pitch of a MIDI note number. */
    static Pitch pitch(int midi, int tpc) {
        Step step = step(tpc);
        int alter = alter(tpc);
        int octave = Math.floorDiv(midi - alter - step.semitonesFromC(), 12) - 1;
        return new Pitch(step, octave, alter);
    }
}
