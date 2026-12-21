package com.sheetmusic4j.core.musicxml;

import static com.sheetmusic4j.core.musicxml.MusicXmlNames.ALTER;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.ATTRIBUTES;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BACKUP;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BARLINE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BAR_STYLE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BASS;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.CLEF;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DIRECTION_TYPE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DURATION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DYNAMICS;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.FORWARD;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.HARMONY;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.HEAVY_LIGHT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.IDENTIFICATION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.KIND;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LIGHT_HEAVY;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LINE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LOCATION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LYRIC;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.MEASURE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.METRONOME;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.NOTE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.OCTAVE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PART;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PART_GROUP;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PRINT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.ROOT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.SCORE_PART;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.SIGN;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.STEP;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TEXT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TIME;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TUPLET;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TYPE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DIRECTION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.NUMBER;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PLACEMENT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.START;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.STOP;

import java.util.ArrayList;
import com.sheetmusic4j.core.model.Barline;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import com.sheetmusic4j.core.io.ScoreWriter;
import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.GroupSymbol;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.PartGroup;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Writes a {@link Score} as a MusicXML {@code score-partwise} document.
 * Produces the subset understood by {@link MusicXmlReader} so that a
 * read/write/read round-trip is structurally stable.
 */
public final class MusicXmlWriter implements ScoreWriter {

    private static final String ENDING = "ending";
    private static final String PITCH = "pitch";
    private static final String REPEAT = "repeat";
    private static final String STAFF = "staff";
    private static final String VOICE = "voice";

    private static final String NEWLINE = System.lineSeparator();
    private static final String INDENT = "  ";

    private final XMLOutputFactory factory = XMLOutputFactory.newFactory();

    @Override
    public void write(Score score, Path path) {
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path))) {
            write(score, out);
        } catch (IOException e) {
            throw new MusicXmlException("Could not write MusicXML file: " + path, e);
        }
    }

    @Override
    public void write(Score score, OutputStream out) {
        try {
            XMLStreamWriter writer = factory.createXMLStreamWriter(out, StandardCharsets.UTF_8.name());
            writer.writeStartDocument(StandardCharsets.UTF_8.name(), "1.0");
            writer.writeCharacters(NEWLINE);
            writer.writeDTD("<!DOCTYPE score-partwise PUBLIC \"-//Recordare//DTD MusicXML 4.0 Partwise//EN\" "
                    + "\"http://www.musicxml.org/dtds/partwise.dtd\">");
            IndentingWriter w = new IndentingWriter(writer);
            writeScore(w, score);
            w.flush();
            writer.writeEndDocument();
            writer.close();
        } catch (XMLStreamException e) {
            throw new MusicXmlException("Failed to write MusicXML", e);
        }
    }

    private void writeScore(IndentingWriter w, Score score) throws XMLStreamException {
        w.start("score-partwise", "version", "4.0");

        Optional<String> work = score.workTitle();
        if (work.isPresent()) {
            w.start("work");
            w.textElement("work-title", work.get());
            w.end("work");
        }
        score.movementTitle().ifPresent(t -> w.textElementUnchecked("movement-title", t));

        List<Creator> creators = score.creators();
        if (!creators.isEmpty()) {
            w.start(IDENTIFICATION);
            for (Creator creator : creators) {
                w.textElementWithAttr("creator", TYPE, creator.role(), creator.name());
            }
            w.end(IDENTIFICATION);
        }

        writePartList(w, score);

        for (Part part : score.parts()) {
            writePart(w, part);
        }
        w.end("score-partwise");
    }

    /**
     * Emit the {@code <part-list>} block, interleaving {@code <part-group>}
     * start/stop sentinels around the {@code <score-part>} entries so the
     * nesting captured in {@link Score#partGroups()} round-trips through the
     * writer. Groups are emitted in document order (outer first); stops
     * fire in reverse start-order so nesting closes LIFO.
     */
    private void writePartList(IndentingWriter w, Score score) throws XMLStreamException {
        w.start("part-list");
        // Sort defensively by (startPartIndex ascending, endPartIndex descending) so nested inner groups always
        // follow their enclosing outer group.
        List<PartGroup> groups = new java.util.ArrayList<>(score.partGroups());
        groups.sort(Comparator.comparingInt(PartGroup::startPartIndex)
                .thenComparing(Comparator.comparingInt(PartGroup::endPartIndex).reversed()));
        List<Part> parts = score.parts();
        for (int i = 0; i < parts.size(); i++) {
            for (PartGroup group : groups) {
                if (group.startPartIndex() == i) {
                    writePartGroupStart(w, group);
                }
            }
            writeScorePart(w, parts.get(i));
            // Close inner groups first: iterate in reverse start-order.
            for (int j = groups.size() - 1; j >= 0; j--) {
                if (groups.get(j).endPartIndex() == i) {
                    writePartGroupStop(w, groups.get(j));
                }
            }
        }
        w.end("part-list");
    }

    private void writeScorePart(IndentingWriter w, Part part) throws XMLStreamException {
        w.start(SCORE_PART, "id", part.id());
        writeName(w, "part-name", part.name() != null ? part.name() : "", part.namePrinted());
        if (part.abbreviation() != null) {
            writeName(w, "part-abbreviation", part.abbreviation(), part.abbreviationPrinted());
        }
        w.end(SCORE_PART);
    }

    private void writeName(IndentingWriter w, String element, String text, boolean printed)
            throws XMLStreamException {
        if (printed) {
            w.textElement(element, text);
        } else {
            w.textElementWithAttr(element, "print-object", "no", text);
        }
    }

    /**
     * Emit a single {@code <part-group type="start">} block with any
     * declared {@code <group-name>}, {@code <group-abbreviation>},
     * {@code <group-symbol>}, and {@code <group-barline>} children.
     */
    private void writePartGroupStart(IndentingWriter w, PartGroup group) throws XMLStreamException {
        w.start(PART_GROUP,
                NUMBER, Integer.toString(group.number()),
                TYPE, START);
        if (group.name() != null && !group.name().isBlank()) {
            w.textElement("group-name", group.name());
        }
        if (group.abbreviation() != null && !group.abbreviation().isBlank()) {
            w.textElement("group-abbreviation", group.abbreviation());
        }
        if (group.symbol() != GroupSymbol.NONE) {
            w.textElement("group-symbol", group.symbol().xmlValue());
        }
        w.textElement("group-barline", group.groupBarline() ? "yes" : "no");
        w.end(PART_GROUP);
    }

    /**
     * Emit a single self-closed {@code <part-group type="stop"/>} tag.
     */
    private void writePartGroupStop(IndentingWriter w, PartGroup group) throws XMLStreamException {
        w.indent();
        w.writer.writeEmptyElement(PART_GROUP);
        w.writer.writeAttribute(NUMBER, Integer.toString(group.number()));
        w.writer.writeAttribute(TYPE, STOP);
    }

    private void writePart(IndentingWriter w, Part part) throws XMLStreamException {
        w.start(PART, "id", part.id());
        int divisions = 1;
        List<Measure> measures = part.measures();
        for (int i = 0; i < measures.size(); i++) {
            Measure measure = measures.get(i);
            if (measure.attributes().isPresent() && measure.attributes().get().divisions().isPresent()) {
                divisions = measure.attributes().get().divisions().get();
            }
            writeMeasure(w, i > 0 ? measures.get(i - 1) : null, measure,
                    i + 1 < measures.size() ? measures.get(i + 1) : null, divisions);
        }
        w.end(PART);
    }

    /**
     * Write a measure's elements in document order. Before each element the
     * write position is moved to the element's onset (see
     * {@link MeasureTiming}) with {@code <backup>} or {@code <forward>}, which
     * is how MusicXML expresses several voices and staves within one
     * measure. Invisible rests are not written: the {@code <forward>} in
     * front of the next element of their voice covers the gap.
     */
    private void writeMeasure(IndentingWriter w, Measure previous, Measure measure, Measure next,
                              int divisions) throws XMLStreamException {
        w.start(MEASURE, NUMBER, Integer.toString(measure.number()));
        if (measure.forceSystemBreak() || measure.preferSystemBreak()) {
            w.start(PRINT, "new-system", "yes");
            w.end(PRINT);
        }
        measure.attributes().ifPresent(a -> writeAttributes(w, a));
        writeLeftBarline(w, previous, measure);
        MeasureTiming timing = MeasureTiming.of(measure);
        Fraction position = Fraction.ZERO;
        for (MeasureTiming.Timed timed : timing.elements()) {
            MusicElement element = timed.element();
            if (!(element instanceof Rest rest && !rest.visible())) {
                position = moveTo(w, position, timed.onset(), divisions);
                writeElement(w, element);
                if (MeasureTiming.isTimed(element)) {
                    position = timed.end();
                }
            }
        }
        writeRightBarline(w, measure, next);
        w.end(MEASURE);
    }

    private void writeElement(IndentingWriter w, MusicElement element) throws XMLStreamException {
        if (element instanceof Note note) {
            writeNote(w, note, false);
        } else if (element instanceof Rest rest) {
            writeRest(w, rest);
        } else if (element instanceof Chord chord) {
            List<Note> notes = chord.notes();
            for (int i = 0; i < notes.size(); i++) {
                writeNote(w, notes.get(i), i > 0);
            }
        } else if (element instanceof Direction direction) {
            writeDirection(w, direction);
        } else if (element instanceof Harmony harmony) {
            writeHarmony(w, harmony);
        }
    }

    /** The bar line opening a measure: a leading bar line, a repeat start, or the start of an ending. */
    private void writeLeftBarline(IndentingWriter w, Measure previous, Measure measure) throws XMLStreamException {
        Barline leading = measure.leadingBarline().orElse(null);
        boolean repeatStart = measure.leadingRepeatStart() || previous != null
                && previous.barline().map(b -> b.repeat() == Barline.Repeat.BOTH).orElse(false);
        String ending = measure.ending()
                .filter(e -> previous == null || !e.equals(previous.ending().orElse(null)))
                .orElse(null);
        if (leading == null && !repeatStart && ending == null) {
            return;
        }
        w.start(BARLINE, LOCATION, "left");
        if (leading != null || repeatStart) {
            w.textElement(BAR_STYLE, HEAVY_LIGHT);
        }
        if (ending != null) {
            w.start(ENDING, NUMBER, ending, TYPE, START);
            w.end(ENDING);
        }
        if (repeatStart) {
            w.start(REPEAT, DIRECTION, FORWARD);
            w.end(REPEAT);
        }
        w.end(BARLINE);
    }

    /** The bar line closing a measure: its style, a repeat end, and the end of an ending. */
    private void writeRightBarline(IndentingWriter w, Measure measure, Measure next) throws XMLStreamException {
        Barline barline = measure.barline().orElse(null);
        String ending = measure.ending()
                .filter(e -> next == null || !e.equals(next.ending().orElse(null)))
                .orElse(null);
        if (barline == null && ending == null) {
            return;
        }
        boolean repeatEnd = barline != null
                && (barline.repeat() == Barline.Repeat.BACKWARD || barline.repeat() == Barline.Repeat.BOTH);
        w.start(BARLINE, LOCATION, "right");
        if (barline != null) {
            w.textElement(BAR_STYLE, repeatEnd ? LIGHT_HEAVY : switch (barline.style()) {
                case DOUBLE -> "light-light";
                case FINAL -> LIGHT_HEAVY;
                case HEAVY_LIGHT -> HEAVY_LIGHT;
                case REGULAR -> "regular";
            });
        }
        if (ending != null) {
            w.start(ENDING, NUMBER, ending, TYPE, STOP);
            w.end(ENDING);
        }
        if (repeatEnd) {
            w.start(REPEAT, DIRECTION, "backward");
            w.end(REPEAT);
        }
        w.end(BARLINE);
    }

    /**
     * Emit a {@code <backup>} or {@code <forward>} moving the write position
     * from {@code position} to {@code target}; returns {@code target}.
     */
    private Fraction moveTo(IndentingWriter w, Fraction position, Fraction target, int divisions)
            throws XMLStreamException {
        int cmp = target.compareTo(position);
        if (cmp != 0) {
            Fraction gap = cmp < 0 ? position.minus(target) : target.minus(position);
            String element = cmp < 0 ? BACKUP : FORWARD;
            w.start(element);
            w.textElement(DURATION, Long.toString(gap.times(divisions).round()));
            w.end(element);
        }
        return target;
    }

    private void writeOctaveChange(IndentingWriter w, Clef clef) throws XMLStreamException {
        if (clef.octaveChange() != 0) {
            w.textElement("clef-octave-change", Integer.toString(clef.octaveChange()));
        }
    }

    private void writeAttributes(IndentingWriter w, Attributes attributes) {
        try {
            w.start(ATTRIBUTES);
            if (attributes.divisions().isPresent()) {
                w.textElement("divisions", Integer.toString(attributes.divisions().get()));
            }
            if (attributes.keySignature().isPresent()) {
                w.start("key");
                w.textElement("fifths", Integer.toString(attributes.keySignature().get().fifths()));
                w.end("key");
            }
            if (attributes.timeSignature().isPresent()) {
                writeTime(w, attributes.timeSignature().get());
            }
            if (attributes.staves().isPresent()) {
                w.textElement("staves", Integer.toString(attributes.staves().get()));
            }
            writeClefs(w, attributes);
            w.end(ATTRIBUTES);
        } catch (XMLStreamException e) {
            throw new MusicXmlException("Failed to write attributes", e);
        }
    }

    private void writeTime(IndentingWriter w, TimeSignature time) throws XMLStreamException {
        if (time.symbol() == TimeSignature.Symbol.NUMBERS) {
            w.start(TIME);
        } else {
            w.start(TIME, "symbol", time.symbol() == TimeSignature.Symbol.COMMON ? "common" : "cut");
        }
        w.textElement("beats", Integer.toString(time.beats()));
        w.textElement("beat-type", Integer.toString(time.beatType()));
        w.end(TIME);
    }

    /** The clefs of a staff group, numbered when there are several; else the single clef. */
    private void writeClefs(IndentingWriter w, Attributes attributes) throws XMLStreamException {
        List<Clef> clefs = attributes.clefs();
        for (int i = 0; i < clefs.size(); i++) {
            writeClef(w, clefs.get(i), clefs.size() > 1 ? i + 1 : 0);
        }
        if (clefs.isEmpty() && attributes.clef().isPresent()) {
            writeClef(w, attributes.clef().get(), 0);
        }
    }

    /** A clef element; {@code number} 0 leaves it unnumbered. */
    private void writeClef(IndentingWriter w, Clef clef, int number) throws XMLStreamException {
        if (number > 0) {
            w.start(CLEF, NUMBER, Integer.toString(number));
        } else {
            w.start(CLEF);
        }
        w.textElement(SIGN, clef.sign().xmlValue());
        w.textElement(LINE, Integer.toString(clef.line()));
        writeOctaveChange(w, clef);
        w.end(CLEF);
    }

    /**
     * Emit the note's grace-note run as {@code <grace/>} notes (eighths with
     * a slash-free stem, no duration) ahead of the note itself.
     */
    private void writeGraceNotes(IndentingWriter w, Note note) throws XMLStreamException {
        for (Pitch pitch : note.graceNotes()) {
            w.start(NOTE);
            w.emptyElement("grace");
            w.start(PITCH);
            w.textElement(STEP, pitch.step().name());
            if (pitch.alter() != 0) {
                w.textElement(ALTER, Integer.toString(pitch.alter()));
            }
            w.textElement(OCTAVE, Integer.toString(pitch.octave()));
            w.end(PITCH);
            if (note.voice() != 1) {
                w.textElement(VOICE, Integer.toString(note.voice()));
            }
            w.textElement(TYPE, "eighth");
            if (note.staff() > 1) {
                w.textElement(STAFF, Integer.toString(note.staff()));
            }
            w.end(NOTE);
        }
    }

    private void writeNote(IndentingWriter w, Note note, boolean chord) {
        try {
            if (!chord) {
                writeGraceNotes(w, note);
            }
            w.start(NOTE);
            if (chord) {
                w.emptyElement("chord");
            }
            writePitch(w, note.pitch());
            w.textElement(DURATION, Integer.toString(note.duration().value()));
            if (note.tieStart()) {
                w.startEmptyWithAttr("tie", TYPE, START);
            }
            if (note.tieStop()) {
                w.startEmptyWithAttr("tie", TYPE, STOP);
            }
            if (note.voice() != 1) {
                w.textElement(VOICE, Integer.toString(note.voice()));
            }
            w.textElement(TYPE, note.type().xmlValue());
            for (int i = 0; i < note.dots(); i++) {
                w.emptyElement("dot");
            }
            if (note.displayedAccidental().isPresent()) {
                w.textElement("accidental", accidentalXml(note.displayedAccidental().get()));
            }
            if (note.timeModification().isPresent()) {
                writeTimeModification(w, note.timeModification().get());
            }
            if (note.stemUp().isPresent()) {
                w.textElement("stem", Boolean.TRUE.equals(note.stemUp().get()) ? "up" : "down");
            }
            if (note.staff() > 1) {
                w.textElement(STAFF, Integer.toString(note.staff()));
            }
            for (Beam beam : note.beams()) {
                w.startBeam(beam.number(), beam.state().xmlValue());
            }
            for (Lyric lyric : note.lyrics()) {
                writeLyric(w, lyric);
            }
            writeNotations(w, note.slurs(), note.tuplets(), note.articulations());
            w.end(NOTE);
        } catch (XMLStreamException e) {
            throw new MusicXmlException("Failed to write note", e);
        }
    }

    private void writePitch(IndentingWriter w, Pitch pitch) throws XMLStreamException {
        w.start(PITCH);
        w.textElement(STEP, pitch.step().name());
        if (pitch.alter() != 0) {
            w.textElement(ALTER, Integer.toString(pitch.alter()));
        }
        w.textElement(OCTAVE, Integer.toString(pitch.octave()));
        w.end(PITCH);
    }

    private void writeLyric(IndentingWriter w, Lyric lyric) throws XMLStreamException {
        w.start(LYRIC, NUMBER, Integer.toString(lyric.verse()));
        w.textElement("syllabic", lyric.syllabic().xmlValue());
        w.textElement(TEXT, lyric.text());
        w.end(LYRIC);
    }

    private void writeTimeModification(IndentingWriter w, TimeModification timeModification)
            throws XMLStreamException {
        w.start("time-modification");
        w.textElement("actual-notes", Integer.toString(timeModification.actualNotes()));
        w.textElement("normal-notes", Integer.toString(timeModification.normalNotes()));
        w.end("time-modification");
    }

    private void writeNotations(IndentingWriter w, List<Slur> slurs, List<Tuplet> tuplets,
                                List<Articulation> articulations) throws XMLStreamException {
        if (slurs.isEmpty() && tuplets.isEmpty() && articulations.isEmpty()) {
            return;
        }
        w.start("notations");
        for (Slur slur : slurs) {
            writeSlur(w, slur);
        }
        for (Tuplet tuplet : tuplets) {
            writeTuplet(w, tuplet);
        }
        writeArticulationGroup(w, "ornaments", articulations, ORNAMENTS);
        writeArticulationGroup(w, "technical", articulations, TECHNICAL);
        writeArticulationGroup(w, "articulations", articulations, ARTICULATIONS);
        if (articulations.contains(Articulation.FERMATA)) {
            w.emptyElement("fermata");
        }
        w.end("notations");
    }

    private void writeSlur(IndentingWriter w, Slur slur) throws XMLStreamException {
        String placement = slur.placement().xmlValue();
        List<String> attributes = new ArrayList<>(List.of(NUMBER, Integer.toString(slur.number()),
                TYPE, slur.type() == Slur.Type.START ? START : STOP));
        if (placement != null) {
            attributes.add(PLACEMENT);
            attributes.add(placement);
        }
        w.emptyElementWithAttrs("slur", attributes.toArray(String[]::new));
    }

    private void writeTuplet(IndentingWriter w, Tuplet tuplet) throws XMLStreamException {
        boolean start = tuplet.type() == Tuplet.Type.START;
        List<String> attributes = new ArrayList<>(List.of(
                NUMBER, Integer.toString(tuplet.number()),
                TYPE, start ? START : STOP,
                "bracket", tuplet.bracket() ? "yes" : "no"));
        if (start && tuplet.placement().xmlValue() != null) {
            attributes.add(PLACEMENT);
            attributes.add(tuplet.placement().xmlValue());
        }
        if (start && tuplet.actualNotes() > 0 && tuplet.normalNotes() > 0) {
            w.start(TUPLET, attributes.toArray(String[]::new));
            writeTupletPortion(w, "tuplet-actual", tuplet.actualNotes());
            writeTupletPortion(w, "tuplet-normal", tuplet.normalNotes());
            w.end(TUPLET);
        } else {
            w.emptyElementWithAttrs(TUPLET, attributes.toArray(String[]::new));
        }
    }

    /** The MusicXML element of each articulation, grouped by the container element it is written in. */
    private static final Map<Articulation, String> ORNAMENTS = Map.of(Articulation.ROLL, "turn");
    private static final Map<Articulation, String> TECHNICAL = Map.of(
            Articulation.DOWN_BOW, "down-bow", Articulation.UP_BOW, "up-bow");
    private static final Map<Articulation, String> ARTICULATIONS = Map.of(
            Articulation.STACCATO, "staccato", Articulation.ACCENT, "accent", Articulation.TENUTO, "tenuto",
            Articulation.STACCATISSIMO, "staccatissimo", Articulation.MARCATO, "strong-accent");

    private void writeArticulationGroup(IndentingWriter w, String container, List<Articulation> articulations,
                                        Map<Articulation, String> elements) throws XMLStreamException {
        List<Articulation> present = articulations.stream().filter(elements::containsKey).toList();
        if (present.isEmpty()) {
            return;
        }
        w.start(container);
        for (Articulation articulation : present) {
            w.emptyElement(elements.get(articulation));
        }
        w.end(container);
    }

    private void writeTupletPortion(IndentingWriter w, String element, int notes) throws XMLStreamException {
        w.start(element);
        w.textElement("tuplet-number", Integer.toString(notes));
        w.end(element);
    }

    private void writeDirection(IndentingWriter w, Direction direction) {
        try {
            String placementAttr = direction.placement() != null ? direction.placement().xmlValue() : null;
            if (placementAttr != null) {
                w.start(DIRECTION, PLACEMENT, placementAttr);
            } else {
                w.start(DIRECTION);
            }
            w.start(DIRECTION_TYPE);
            DirectionType type = direction.type();
            if (type instanceof DirectionType.Words words) {
                writeWords(w, words);
            } else if (type instanceof DirectionType.Metronome metronome) {
                writeMetronome(w, metronome);
            } else if (type instanceof DirectionType.Dynamic dynamic) {
                writeDynamics(w, dynamic);
            } else if (type instanceof DirectionType.Rehearsal rehearsal) {
                writeRehearsal(w, rehearsal);
            } else if (type instanceof DirectionType.Wedge wedge) {
                writeWedge(w, wedge);
            }
            w.end(DIRECTION_TYPE);
            w.end(DIRECTION);
        } catch (XMLStreamException e) {
            throw new MusicXmlException("Failed to write direction", e);
        }
    }

    private void writeWords(IndentingWriter w, DirectionType.Words words) throws XMLStreamException {
        List<String> attrs = new java.util.ArrayList<>(4);
        if (words.italic()) {
            attrs.add("font-style");
            attrs.add("italic");
        }
        if (words.bold()) {
            attrs.add("font-weight");
            attrs.add("bold");
        }
        w.textElementWithAttrs("words", attrs, words.text());
    }

    private void writeMetronome(IndentingWriter w, DirectionType.Metronome metronome) throws XMLStreamException {
        w.start(METRONOME);
        w.textElement("beat-unit", metronome.beatUnit().xmlValue());
        if (metronome.dotted()) {
            w.emptyElement("beat-unit-dot");
        }
        w.textElement("per-minute", Integer.toString(metronome.perMinute()));
        w.end(METRONOME);
    }

    private void writeDynamics(IndentingWriter w, DirectionType.Dynamic dynamic) throws XMLStreamException {
        w.start(DYNAMICS);
        w.emptyElement(dynamic.mark().xmlValue());
        w.end(DYNAMICS);
    }

    /**
     * Emit a {@code <rehearsal>label</rehearsal>} element. Font styling is
     * an engraving convention and not persisted at the model level.
     */
    private void writeRehearsal(IndentingWriter w, DirectionType.Rehearsal rehearsal) throws XMLStreamException {
        w.textElement("rehearsal", rehearsal.label());
    }

    private void writeWedge(IndentingWriter w, DirectionType.Wedge wedge) throws XMLStreamException {
        String type = switch (wedge.type()) {
            case CRESCENDO -> "crescendo";
            case DIMINUENDO -> "diminuendo";
            case STOP -> STOP;
        };
        w.emptyElementWithAttrs("wedge", TYPE, type, NUMBER, Integer.toString(wedge.number()));
    }

    /**
     * Emit a MusicXML {@code <harmony>} block for the given {@link Harmony}.
     * Follows the DTD-mandated {@code <root>} → {@code <kind>} →
     * {@code <bass>} child order; {@code <root-alter>} / {@code <bass-alter>}
     * are omitted when the alter is zero (canonical form).
     */
    private void writeHarmony(IndentingWriter w, Harmony harmony) {
        try {
            w.start(HARMONY);
            w.start(ROOT);
            w.textElement("root-step", harmony.root().step().name());
            if (harmony.root().alter() != 0) {
                w.textElement("root-alter", Integer.toString(harmony.root().alter()));
            }
            w.end(ROOT);
            String textOverride = harmony.textOverride().orElse(null);
            String kindXml = harmony.kind().xmlValue();
            if (textOverride != null) {
                w.textElementWithAttr(KIND, TEXT, textOverride, kindXml);
            } else {
                w.textElement(KIND, kindXml);
            }
            if (harmony.bass().isPresent()) {
                Harmony.Bass bass = harmony.bass().get();
                w.start(BASS);
                w.textElement("bass-step", bass.step().name());
                if (bass.alter() != 0) {
                    w.textElement("bass-alter", Integer.toString(bass.alter()));
                }
                w.end(BASS);
            }
            w.end(HARMONY);
        } catch (XMLStreamException e) {
            throw new MusicXmlException("Failed to write harmony", e);
        }
    }

    private void writeRest(IndentingWriter w, Rest rest) {
        try {
            w.start(NOTE);
            w.emptyElement("rest");
            w.textElement(DURATION, Integer.toString(rest.duration().value()));
            if (rest.voice() != 1) {
                w.textElement(VOICE, Integer.toString(rest.voice()));
            }
            w.textElement(TYPE, rest.type().xmlValue());
            for (int i = 0; i < rest.dots(); i++) {
                w.emptyElement("dot");
            }
            if (rest.timeModification().isPresent()) {
                writeTimeModification(w, rest.timeModification().get());
            }
            if (rest.staff() > 1) {
                w.textElement(STAFF, Integer.toString(rest.staff()));
            }
            writeNotations(w, List.of(), rest.tuplets(), List.of());
            w.end(NOTE);
        } catch (XMLStreamException e) {
            throw new MusicXmlException("Failed to write rest", e);
        }
    }

    /**
     * Small helper around {@link XMLStreamWriter} that adds newlines and indentation
     * so the output is human-readable.
     */
    private static final class IndentingWriter {
        private final XMLStreamWriter writer;
        private int depth;

        IndentingWriter(XMLStreamWriter writer) {
            this.writer = writer;
        }

        void indent() throws XMLStreamException {
            writer.writeCharacters(NEWLINE);
            for (int i = 0; i < depth; i++) {
                writer.writeCharacters(INDENT);
            }
        }

        void start(String name, String... attrs) throws XMLStreamException {
            indent();
            writer.writeStartElement(name);
            for (int i = 0; i + 1 < attrs.length; i += 2) {
                writer.writeAttribute(attrs[i], attrs[i + 1]);
            }
            depth++;
        }

        void end(String name) throws XMLStreamException {
            depth--;
            indent();
            writer.writeEndElement();
        }

        void textElement(String name, String text) throws XMLStreamException {
            indent();
            writer.writeStartElement(name);
            writer.writeCharacters(text);
            writer.writeEndElement();
        }

        void textElementWithAttr(String name, String attr, String attrValue, String text) {
            try {
                indent();
                writer.writeStartElement(name);
                writer.writeAttribute(attr, attrValue);
                writer.writeCharacters(text);
                writer.writeEndElement();
            } catch (XMLStreamException e) {
                throw new MusicXmlException("Failed to write element " + name, e);
            }
        }

        void textElementUnchecked(String name, String text) {
            try {
                textElement(name, text);
            } catch (XMLStreamException e) {
                throw new MusicXmlException("Failed to write element " + name, e);
            }
        }

        void emptyElement(String name) throws XMLStreamException {
            indent();
            writer.writeEmptyElement(name);
        }

        void startEmptyWithAttr(String name, String attr, String value) throws XMLStreamException {
            indent();
            writer.writeEmptyElement(name);
            writer.writeAttribute(attr, value);
        }

        void flush() throws XMLStreamException {
            writer.writeCharacters(NEWLINE);
            writer.flush();
        }

        void startBeam(int number, String state) throws XMLStreamException {
            indent();
            writer.writeStartElement("beam");
            writer.writeAttribute(NUMBER, Integer.toString(number));
            writer.writeCharacters(state);
            writer.writeEndElement();
        }

        /**
         * Write a text element with a variable number of attribute pairs.
         * {@code attrs} must contain an even number of entries: name, value,
         * name, value, ...
         */
        void textElementWithAttrs(String name, List<String> attrs, String text) throws XMLStreamException {
            indent();
            writer.writeStartElement(name);
            for (int i = 0; i + 1 < attrs.size(); i += 2) {
                writer.writeAttribute(attrs.get(i), attrs.get(i + 1));
            }
            writer.writeCharacters(text);
            writer.writeEndElement();
        }

        /**
         * Write a self-closing element with a variable number of attribute
         * pairs (name, value, name, value, ...), e.g.
         * {@code <slur number="1" type="start"/>}.
         */
        void emptyElementWithAttrs(String name, String... attrs) throws XMLStreamException {
            indent();
            writer.writeEmptyElement(name);
            for (int i = 0; i + 1 < attrs.length; i += 2) {
                writer.writeAttribute(attrs[i], attrs[i + 1]);
            }
        }
        }

        private static String accidentalXml(Accidental accidental) {
        return switch (accidental) {
            case SHARP -> "sharp";
            case FLAT -> "flat";
            case NATURAL -> "natural";
            case DOUBLE_SHARP -> "double-sharp";
            case DOUBLE_FLAT -> "flat-flat";
        };
        }
        }
