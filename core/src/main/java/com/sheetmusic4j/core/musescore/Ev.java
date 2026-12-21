package com.sheetmusic4j.core.musescore;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.Tuplet;

/** A chord or rest of a voice as read, before it becomes model elements; its fields are filled in as it is read. */
final class Ev {

    /** One notehead of a chord. */
    record NoteData(Pitch pitch, Accidental shown, boolean tieStart, boolean tieStop) {
    }

    boolean rest;
    boolean visible = true;
    boolean grace;
    NoteType type = NoteType.QUARTER;
    int dots;
    Fraction onset = Fraction.ZERO;
    Fraction dur = Fraction.ZERO;
    final List<NoteData> notes = new ArrayList<>();
    final List<Tuplet> tuplets = new ArrayList<>();
    TimeModification timeModification;
    final List<Beam> beams = new ArrayList<>();
    final List<Articulation> articulations = new ArrayList<>();
    final List<Lyric> lyrics = new ArrayList<>();
    final List<Slur> slurs = new ArrayList<>();
    final List<Pitch> graces = new ArrayList<>();
    Boolean stemUp;
    /** The innermost tuplet it belongs to, compared by identity, or null. */
    VoiceParser.OpenTuplet group;
}
