package com.sheetmusic4j.core.musescore;

import static com.sheetmusic4j.core.musescore.MuseXml.child;
import static com.sheetmusic4j.core.musescore.MuseXml.children;
import static com.sheetmusic4j.core.musescore.MuseXml.firstNonBlank;
import static com.sheetmusic4j.core.musescore.MuseXml.fraction;
import static com.sheetmusic4j.core.musescore.MuseXml.intOr;
import static com.sheetmusic4j.core.musescore.MuseXml.plain;
import static com.sheetmusic4j.core.musescore.MuseXml.text;

import java.util.ArrayList;
import java.util.List;

import org.w3c.dom.Element;

import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Reads the {@code <voice>} elements of a measure into events. Tuplets are collected while they are open and
 * marked on their first and last event when closed. One parser serves a whole score, since slur numbers run on
 * through it.
 */
final class VoiceParser {

    /** A tuplet still open while its events are read. */
    record OpenTuplet(int actual, int normal, List<Ev> members) {
    }

    /** The reading position and what waits to attach to the next event. */
    private static final class State {
        final List<Ev> events = new ArrayList<>();
        final List<OpenTuplet> tuplets = new ArrayList<>();
        final List<Pitch> pendingGraces = new ArrayList<>();
        final List<Slur> pendingSlurs = new ArrayList<>();
        Fraction cursor = Fraction.ZERO;
        Fraction streamEnd = Fraction.ZERO;
        int tupletNumber;
    }

    private int openSlurs;

    void parse(Element voice, int staff, int voiceNumber, Fraction measureLength, StaffMeasure out) {
        State state = new State();
        for (Element e : children(voice, null)) {
            switch (e.getTagName()) {
                case "location" -> state.cursor = state.cursor.plus(fraction(text(e, "fractions")));
                case "Tuplet" -> state.tuplets.add(new OpenTuplet(
                        Math.max(1, intOr(text(e, "actualNotes"), 3)),
                        Math.max(1, intOr(text(e, "normalNotes"), 2)), new ArrayList<>()));
                case "endTuplet" -> endTuplet(state);
                case "Chord", "Rest" -> addEvent(e, state, measureLength);
                case "Spanner" -> spanner(e, state.pendingSlurs);
                case "KeySig", "TimeSig", "Clef", "BarLine" -> readNotation(e, out);
                default -> readMark(e, state.cursor, out);
            }
        }
        if (!state.events.isEmpty()) {
            out.voices.add(new StaffMeasure.Voice(staff, voiceNumber, state.events));
        }
    }

    // ---- notes and rests

    private void addEvent(Element e, State state, Fraction measureLength) {
        boolean rest = e.getTagName().equals("Rest");
        Ev ev = event(e, rest, state.tuplets, measureLength);
        if (ev == null) {
            return;
        }
        if (ev.grace) {
            if (!rest && !ev.notes.isEmpty()) {
                state.pendingGraces.add(ev.notes.get(0).pitch());
            }
            return;
        }
        if (state.cursor.compareTo(state.streamEnd) > 0) {
            state.events.addAll(Durations.restPieces(state.streamEnd, state.cursor.minus(state.streamEnd), false));
        }
        ev.onset = state.cursor;
        if (!rest) {
            ev.graces.addAll(state.pendingGraces);
            state.pendingGraces.clear();
            ev.slurs.addAll(state.pendingSlurs);
            state.pendingSlurs.clear();
        }
        state.events.add(ev);
        state.tuplets.forEach(open -> open.members().add(ev));
        ev.group = state.tuplets.isEmpty() ? null : state.tuplets.get(state.tuplets.size() - 1);
        state.cursor = state.cursor.plus(ev.dur);
        state.streamEnd = state.cursor;
    }

    /** The event of a {@code <Chord>} or {@code <Rest>}, or null when it has no usable length or notes. */
    private Ev event(Element e, boolean rest, List<OpenTuplet> tuplets, Fraction measureLength) {
        Ev ev = new Ev();
        ev.rest = rest;
        ev.dots = Math.max(0, intOr(text(e, "dots"), 0));
        ev.grace = children(e, null).stream().anyMatch(c -> isGraceTag(c.getTagName()));
        Fraction written = writtenLength(e, ev, measureLength);
        if (written == null) {
            return null;
        }
        written = applyTuplets(ev, written, tuplets);
        ev.dur = ev.grace ? Fraction.ZERO : written;
        if (rest) {
            ev.visible = !"0".equals(text(e, "visible"));
            return ev;
        }
        return readNotes(e, ev) ? ev : null;
    }

    private static boolean isGraceTag(String tag) {
        return tag.equals("acciaccatura") || tag.equals("appoggiatura") || tag.startsWith("grace");
    }

    /** Sets the type and dots of the event and returns its written length, or null if it has none. */
    private static Fraction writtenLength(Element e, Ev ev, Fraction measureLength) {
        String durationType = text(e, "durationType");
        if (durationType == null || durationType.equals("measure")) {
            if (!ev.rest) {
                return null;
            }
            Fraction length = fraction(text(e, "duration"));
            if (length.isZero()) {
                length = measureLength;
            }
            ev.type = Durations.largestFitting(length);
            ev.dots = length.compareTo(Durations.wholeFraction(ev.type).times(Fraction.of(3, 2))) == 0 ? 1 : 0;
            return length;
        }
        ev.type = Durations.noteTypeOf(durationType);
        if (ev.type == null) {
            return null;
        }
        Fraction length = Durations.wholeFraction(ev.type);
        Fraction add = length;
        for (int i = 0; i < ev.dots; i++) {
            add = add.times(Fraction.of(1, 2));
            length = length.plus(add);
        }
        return length;
    }

    private static Fraction applyTuplets(Ev ev, Fraction written, List<OpenTuplet> tuplets) {
        int actual = 1;
        int normal = 1;
        for (OpenTuplet open : tuplets) {
            actual *= open.actual();
            normal *= open.normal();
        }
        if (actual == normal) {
            return written;
        }
        ev.timeModification = new TimeModification(actual, normal);
        return written.times(Fraction.of(normal, actual));
    }

    /** Reads the noteheads and what hangs on them; false when the chord has no notes. */
    private static boolean readNotes(Element e, Ev ev) {
        ev.stemUp = stemDirection(text(e, "StemDirection"));
        children(e, "Note").forEach(n -> ev.notes.add(noteData(n)));
        if (ev.notes.isEmpty()) {
            return false;
        }
        for (Element a : children(e, "Articulation")) {
            Articulation articulation = MuseValues.articulationOf(MuseValues.subtype(a));
            if (articulation != null && !ev.articulations.contains(articulation)) {
                ev.articulations.add(articulation);
            }
        }
        if (child(e, "Fermata") != null) {
            ev.articulations.add(Articulation.FERMATA);
        }
        for (Element l : children(e, "Lyrics")) {
            String value = plain(child(l, "text"));
            if (!value.isBlank()) {
                ev.lyrics.add(new Lyric(value, MuseValues.syllabicOf(firstNonBlank(text(l, "syllabic"), "single")),
                        intOr(text(l, "no"), 0) + 1));
            }
        }
        return true;
    }

    /** True for up, false for down, null for automatic. */
    private static Boolean stemDirection(String value) {
        if ("up".equalsIgnoreCase(value)) {
            return Boolean.TRUE;
        }
        return "down".equalsIgnoreCase(value) ? Boolean.FALSE : null;
    }

    private static Ev.NoteData noteData(Element n) {
        Element accidental = child(n, "Accidental");
        boolean tieStart = false;
        boolean tieStop = false;
        for (Element spanner : children(n, "Spanner")) {
            if ("Tie".equals(spanner.getAttribute("type"))) {
                tieStart |= child(spanner, "next") != null;
                tieStop |= child(spanner, "prev") != null;
            }
        }
        return new Ev.NoteData(TonalPitch.pitch(intOr(text(n, "pitch"), 60), intOr(text(n, "tpc"), 14)),
                accidental == null ? null : MuseValues.accidentalOf(MuseValues.subtype(accidental)),
                tieStart, tieStop);
    }

    // ---- tuplets and slurs

    private static void endTuplet(State state) {
        if (!state.tuplets.isEmpty()) {
            closeTuplet(state.tuplets.remove(state.tuplets.size() - 1), ++state.tupletNumber);
        }
    }

    /** Marks the first and last event of the tuplet; a bracket is drawn unless it is beamed notes only. */
    private static void closeTuplet(OpenTuplet open, int number) {
        if (open.members().isEmpty()) {
            return;
        }
        boolean bracket = open.members().stream().anyMatch(ev -> ev.rest || ev.type.quarterValue() >= 1.0);
        Ev first = open.members().get(0);
        Ev last = open.members().get(open.members().size() - 1);
        first.tuplets.add(new Tuplet(number, Tuplet.Type.START, bracket, open.actual(), open.normal(),
                Placement.DEFAULT));
        last.tuplets.add(new Tuplet(number, Tuplet.Type.STOP, bracket, open.actual(), open.normal(),
                Placement.DEFAULT));
    }

    /** A slur starts and stops on the next note after its marker. */
    private void spanner(Element e, List<Slur> pending) {
        if (!"Slur".equals(e.getAttribute("type"))) {
            return;
        }
        if (child(e, "next") != null) {
            openSlurs++;
            pending.add(new Slur(Math.max(1, openSlurs), Slur.Type.START, Placement.DEFAULT));
        } else if (child(e, "prev") != null && openSlurs > 0) {
            pending.add(new Slur(openSlurs, Slur.Type.STOP, Placement.DEFAULT));
            openSlurs--;
        }
    }

    // ---- marks, signatures and barlines

    /** Chord symbols, tempo, texts and dynamics: placed at {@code at}, without length. */
    private static void readMark(Element e, Fraction at, StaffMeasure out) {
        MusicElement mark = switch (e.getTagName()) {
            case "Harmony" -> MuseValues.harmony(e);
            case "Tempo" -> MuseValues.tempo(e);
            case "SystemText", "StaffText", "PlayTechAnnotation", "ExpressionText" -> words(e);
            case "RehearsalMark" -> rehearsal(e);
            case "Dynamic" -> dynamic(e);
            default -> null;
        };
        if (mark != null) {
            out.untimed.add(new StaffMeasure.Untimed(at, mark));
        }
    }

    private static Direction words(Element e) {
        String value = plain(child(e, "text"));
        return value.isBlank() ? null
                : new Direction(new DirectionType.Words(value, false, false), Placement.ABOVE);
    }

    private static Direction rehearsal(Element e) {
        String value = plain(child(e, "text"));
        return value.isBlank() ? null : new Direction(new DirectionType.Rehearsal(value), Placement.ABOVE);
    }

    private static Direction dynamic(Element e) {
        DynamicMark mark = MuseValues.dynamic(MuseValues.subtype(e));
        return mark == null ? null : new Direction(new DirectionType.Dynamic(mark), Placement.BELOW);
    }

    private static void readNotation(Element e, StaffMeasure out) {
        switch (e.getTagName()) {
            case "KeySig" -> {
                String key = firstNonBlank(text(e, "actualKey"),
                        firstNonBlank(text(e, "concertKey"), text(e, "accidental")));
                if (key != null) {
                    out.key = new KeySignature(Math.clamp(intOr(key, 0), -7, 7));
                }
            }
            case "TimeSig" -> {
                int beats = intOr(text(e, "sigN"), 0);
                int beatType = intOr(text(e, "sigD"), 0);
                if (beats > 0 && beatType > 0) {
                    out.time = new TimeSignature(beats, beatType, MuseValues.timeSymbolOf(MuseValues.subtype(e)));
                }
            }
            case "Clef" -> {
                var clef = MuseValues.clefOf(firstNonBlank(text(e, "concertClefType"),
                        text(e, "transposingClefType")));
                if (clef != null) {
                    out.clef = clef;
                }
            }
            default -> {
                String subtype = MuseValues.subtype(e);
                if ("double".equals(subtype)) {
                    out.endStyle = Barline.Style.DOUBLE;
                } else if ("end".equals(subtype)) {
                    out.endStyle = Barline.Style.FINAL;
                }
            }
        }
    }
}
