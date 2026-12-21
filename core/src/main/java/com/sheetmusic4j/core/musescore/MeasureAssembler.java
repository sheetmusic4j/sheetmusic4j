package com.sheetmusic4j.core.musescore;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.TimeSignature;

/** Builds a model {@link Measure} from what its staves contributed. */
final class MeasureAssembler {

    /** The key, time signature and clefs in force and what changed at this measure. */
    record Signatures(Clef[] clefs, KeySignature key, TimeSignature time, boolean clefChanged, boolean keyChanged,
                      boolean timeChanged) {
    }

    private final int division;

    MeasureAssembler(int division) {
        this.division = division;
    }

    Measure build(int number, List<StaffMeasure> staffMeasures, Signatures signatures, boolean last) {
        Measure.Builder measure = Measure.builder(number);
        Attributes attributes = attributes(number, staffMeasures.size(), signatures);
        if (attributes != null) {
            measure.attributes(attributes);
        }
        addBarlines(measure, staffMeasures, last);
        boolean primary = true;
        for (StaffMeasure staffMeasure : staffMeasures) {
            for (StaffMeasure.Voice voice : staffMeasure.voices) {
                // The marks between notes go with the first voice.
                emit(measure, voice, primary ? staffMeasure.untimed : List.of());
                primary = false;
            }
            if (primary && !staffMeasure.untimed.isEmpty()) {
                staffMeasure.untimed.forEach(u -> measure.addElement(u.element()));
                primary = false;
            }
        }
        return measure.build();
    }

    /** The attributes of the measure, or null when nothing changes (the first measure always has them). */
    private Attributes attributes(int number, int staves, Signatures sig) {
        boolean first = number == 1;
        if (!first && !sig.keyChanged() && !sig.timeChanged() && !sig.clefChanged()) {
            return null;
        }
        Attributes.Builder attributes = Attributes.builder();
        if (first) {
            attributes.divisions(division);
            attributes.staves(staves > 1 ? staves : null);
        }
        if (sig.keyChanged()) {
            attributes.keySignature(sig.key());
        }
        if (sig.timeChanged()) {
            attributes.timeSignature(sig.time());
        }
        if (sig.clefChanged() || first) {
            if (staves == 1) {
                attributes.clef(sig.clefs()[0]);
            } else {
                attributes.clefs(List.of(sig.clefs()));
            }
        }
        return attributes.build();
    }

    private static void addBarlines(Measure.Builder measure, List<StaffMeasure> staffMeasures, boolean last) {
        boolean startRepeat = false;
        boolean endRepeat = false;
        Barline.Style style = null;
        for (StaffMeasure staffMeasure : staffMeasures) {
            startRepeat |= staffMeasure.startRepeat;
            endRepeat |= staffMeasure.endRepeat;
            if (staffMeasure.endStyle != null) {
                style = staffMeasure.endStyle;
            }
        }
        if (startRepeat) {
            measure.leadingBarline(new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.FORWARD));
        }
        if (endRepeat) {
            measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.BACKWARD));
        } else if (style != null) {
            measure.barline(new Barline(style, Barline.Repeat.NONE));
        } else if (last) {
            measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.NONE));
        }
    }

    /** Adds one voice, each mark placed before the event it belongs to; a rest a mark falls in is cut there. */
    private void emit(Measure.Builder measure, StaffMeasure.Voice voice, List<StaffMeasure.Untimed> untimed) {
        List<StaffMeasure.Untimed> pending = new ArrayList<>(untimed);
        pending.sort((a, b) -> a.onset().compareTo(b.onset()));
        for (Ev ev : voice.events()) {
            List<Fraction> cuts = ev.rest && ev.tuplets.isEmpty() && ev.timeModification == null
                    ? cutsInside(ev, pending) : List.of();
            if (cuts.isEmpty()) {
                release(measure, pending, ev.onset);
                measure.addElement(toElement(ev, voice));
                continue;
            }
            Fraction from = ev.onset;
            for (Fraction cut : cuts) {
                release(measure, pending, from);
                Durations.restPieces(from, cut.minus(from), ev.visible)
                        .forEach(piece -> measure.addElement(toElement(piece, voice)));
                from = cut;
            }
        }
        pending.forEach(u -> measure.addElement(u.element()));
    }

    /** The onsets of the marks inside the rest, then its end; empty when no mark falls inside it. */
    private static List<Fraction> cutsInside(Ev rest, List<StaffMeasure.Untimed> pending) {
        Fraction end = rest.onset.plus(rest.dur);
        List<Fraction> cuts = new ArrayList<>();
        for (StaffMeasure.Untimed u : pending) {
            if (u.onset().compareTo(rest.onset) > 0 && u.onset().compareTo(end) < 0) {
                cuts.add(u.onset());
            }
        }
        if (!cuts.isEmpty()) {
            cuts.add(end);
        }
        return cuts;
    }

    private static void release(Measure.Builder measure, List<StaffMeasure.Untimed> pending, Fraction upTo) {
        while (!pending.isEmpty() && pending.get(0).onset().compareTo(upTo) <= 0) {
            measure.addElement(pending.remove(0).element());
        }
    }

    private MusicElement toElement(Ev ev, StaffMeasure.Voice voice) {
        Duration duration = durationOf(ev.dur);
        if (ev.rest) {
            Rest.Builder rest = Rest.builder()
                    .duration(duration)
                    .type(ev.type)
                    .dots(ev.dots)
                    .staff(voice.staff())
                    .voice(voice.voice())
                    .visible(ev.visible)
                    .timeModification(ev.timeModification);
            ev.tuplets.forEach(rest::addTuplet);
            return rest.build();
        }
        List<Note> notes = new ArrayList<>();
        for (int i = 0; i < ev.notes.size(); i++) {
            notes.add(note(ev, ev.notes.get(i), i == 0, duration, voice));
        }
        return notes.size() == 1 ? notes.get(0) : new Chord(notes);
    }

    /** One notehead; the marks that belong to the whole chord hang on its first note. */
    private static Note note(Ev ev, Ev.NoteData data, boolean first, Duration duration, StaffMeasure.Voice voice) {
        Note.Builder note = Note.builder()
                .pitch(data.pitch())
                .duration(duration)
                .type(ev.type)
                .dots(ev.dots)
                .tieStart(data.tieStart())
                .tieStop(data.tieStop())
                .displayedAccidental(data.shown())
                .staff(voice.staff())
                .voice(voice.voice())
                .stemUp(ev.stemUp)
                .timeModification(ev.timeModification);
        ev.beams.forEach(note::addBeam);
        if (first) {
            ev.articulations.forEach(note::addArticulation);
            ev.lyrics.forEach(note::addLyric);
            ev.slurs.forEach(note::addSlur);
            ev.tuplets.forEach(note::addTuplet);
            note.graceNotes(ev.graces);
        }
        return note.build();
    }

    private Duration durationOf(Fraction whole) {
        Fraction quarters = whole.times(4);
        long d = quarters.denominator();
        if (d <= division && division % d == 0) {
            return new Duration((int) (quarters.numerator() * (division / d)), division);
        }
        return new Duration((int) quarters.numerator(), (int) d);
    }
}
