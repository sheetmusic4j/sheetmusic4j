package com.sheetmusic4j.core.lilypond;

import static com.sheetmusic4j.core.lilypond.LyKeywords.ALTO;
import static com.sheetmusic4j.core.lilypond.LyKeywords.COMPOSER;
import static com.sheetmusic4j.core.lilypond.LyKeywords.PERCUSSION;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.PartGroup;
import com.sheetmusic4j.core.model.GroupSymbol;
import java.util.Comparator;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.Syllabic;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Articulation;
import java.util.TreeSet;
import java.util.TreeMap;
import java.util.Map;
import java.util.Locale;
import java.util.ArrayList;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import com.sheetmusic4j.core.io.ScoreWriter;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Writes a {@link Score} as a LilyPond {@code .ly} document. Emits the same
 * subset understood by {@link LilyPondReader} so that a read/write/read
 * round-trip is structurally stable.
 *
 * <p>Each part becomes a {@code \score { \new Staff { … } }} block with the
 * music expression rendered in <em>absolute</em> pitch mode (LilyPond
 * happily consumes either absolute or relative; absolute is simpler for a
 * machine producer).
 */
public final class LilyPondWriter implements ScoreWriter {
    private static final String CLOSE_SIM = "    >>\n";

    private static final String TREBLE = "treble";

    /** LilyPond version declared at the top of emitted files. */
    private static final String LILY_VERSION = "2.24.0";

    private static final String[] VOICE_COMMANDS = {"\\voiceOne", "\\voiceTwo", "\\voiceThree", "\\voiceFour"};

    @Override
    public void write(Score score, Path path) {
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path))) {
            write(score, out);
        } catch (IOException e) {
            throw new LilyPondException("Could not write LilyPond file: " + path, e);
        }
    }

    @Override
    public void write(Score score, OutputStream out) {
        try (Writer w = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
            writeScore(w, score);
        } catch (IOException e) {
            throw new LilyPondException("Failed to write LilyPond stream", e);
        }
    }

    private void writeScore(Writer w, Score score) throws IOException {
        w.write("\\version \"" + LILY_VERSION + "\"\n");
        writeHeader(w, score);
        List<Part> parts = score.parts();
        if (parts.isEmpty()) {
            w.write("\\score {\n    \\new Staff {\n        \\time 4/4\n        \\key c \\major\n        \\clef treble\n    }\n}\n");
            return;
        }
        List<Fraction> lengths = measureLengths(parts);
        w.write("\\score {\n  <<\n");
        List<PartGroup> groups = nestedGroups(score.partGroups());
        for (int i = 0; i < parts.size(); i++) {
            for (PartGroup group : groups) {
                if (group.startPartIndex() == i) {
                    w.write("    " + openGroup(group) + "\n");
                }
            }
            writePart(w, parts.get(i), i, lengths);
            for (PartGroup group : groups) {
                if (group.endPartIndex() == i) {
                    w.write(CLOSE_SIM);
                }
            }
        }
        w.write("  >>\n}\n");

        // Post-tune text (from ABC round-trips carrying W: lines) is written as trailing block comments so the
        // file remains valid LilyPond and the text is still preserved through another round-trip.
        for (Part part : parts) {
            for (String text : part.postTuneText()) {
                w.write("%{ " + sanitize(text) + " %}\n");
            }
        }
    }

    private static void writeHeader(Writer w, Score score) throws IOException {
        String title = score.workTitle().or(score::movementTitle).orElse(null);
        String subtitle = score.workTitle().isPresent() ? score.movementTitle().orElse(null) : null;
        String composer = firstCreator(score, COMPOSER);
        if (title == null && subtitle == null && composer == null) {
            return;
        }
        w.write("\\header {\n");
        writeHeaderField(w, "title", title);
        writeHeaderField(w, "subtitle", subtitle);
        writeHeaderField(w, COMPOSER, composer);
        w.write("}\n");
    }

    private static void writeHeaderField(Writer w, String field, String value) throws IOException {
        if (value != null) {
            w.write("    " + field + " = " + quote(value) + "\n");
        }
    }

    /** The groups that can be written inside one another, outer ones first; crossing ones are left out. */
    private static List<PartGroup> nestedGroups(List<PartGroup> groups) {
        List<PartGroup> nested = new ArrayList<>();
        groups.stream()
                .filter(group -> group.symbol() != GroupSymbol.NONE)
                .sorted(Comparator.comparingInt(PartGroup::startPartIndex)
                        .thenComparing(Comparator.comparingInt(PartGroup::endPartIndex).reversed()))
                .forEach(group -> {
                    boolean crosses = nested.stream().anyMatch(other -> other.startPartIndex() < group.startPartIndex()
                            && group.startPartIndex() <= other.endPartIndex()
                            && other.endPartIndex() < group.endPartIndex());
                    if (!crosses) {
                        nested.add(group);
                    }
                });
        return nested;
    }

    private static String openGroup(PartGroup group) {
        StringBuilder with = new StringBuilder();
        String delimiter = switch (group.symbol()) {
            case BRACE -> "SystemStartBrace";
            case SQUARE -> "SystemStartSquare";
            case LINE -> "SystemStartBar";
            default -> null;
        };
        if (delimiter != null) {
            with.append(" systemStartDelimiter = #'").append(delimiter);
        }
        if (group.name() != null) {
            with.append(" instrumentName = ").append(quote(group.name()));
        }
        if (group.abbreviation() != null) {
            with.append(" shortInstrumentName = ").append(quote(group.abbreviation()));
        }
        // A choir staff is a staff group whose bar lines stop at each staff.
        String context = group.groupBarline() ? "StaffGroup" : "ChoirStaff";
        return "\\new " + context + (with.isEmpty() ? "" : " \\with {" + with + " }") + " <<";
    }

    /** The length in quarters of each measure: its longest content in any part, else its time signature. */
    private static List<Fraction> measureLengths(List<Part> parts) {
        List<Fraction> lengths = new ArrayList<>();
        TimeSignature meter = new TimeSignature(4, 4);
        int count = parts.stream().mapToInt(p -> p.measures().size()).max().orElse(0);
        for (int m = 0; m < count; m++) {
            Fraction longest = Fraction.ZERO;
            for (Part part : parts) {
                if (m < part.measures().size()) {
                    Measure measure = part.measures().get(m);
                    meter = measure.attributes().flatMap(Attributes::timeSignature).orElse(meter);
                    longest = Fraction.max(longest, MeasureTiming.of(measure).duration());
                }
            }
            lengths.add(longest.isPositive() ? longest : nominalLength(meter));
        }
        return lengths;
    }

    private static Fraction nominalLength(TimeSignature meter) {
        return Fraction.of(4L * meter.beats(), meter.beatType());
    }

    /** The voices of each staff, in order; every staff has at least one. */
    private static TreeMap<Integer, TreeSet<Integer>> voicesByStaff(Part part) {
        TreeMap<Integer, TreeSet<Integer>> staves = new TreeMap<>();
        staves.put(1, new TreeSet<>());
        for (Measure measure : part.measures()) {
            for (MusicElement element : measure.elements()) {
                if (MeasureTiming.isTimed(element)) {
                    MeasureTiming.VoiceKey key = MeasureTiming.voiceKey(element);
                    staves.computeIfAbsent(key.staff(), s -> new TreeSet<>()).add(key.voice());
                }
            }
        }
        return staves;
    }

    /** The {@code \\with} block naming the instrument, or nothing for an unnamed part. */
    private static String nameBlock(Part part) {
        StringBuilder names = new StringBuilder();
        if (part.name() != null) {
            names.append(" instrumentName = ").append(quote(part.name()));
        }
        if (part.abbreviation() != null) {
            names.append(" shortInstrumentName = ").append(quote(part.abbreviation()));
        }
        return names.isEmpty() ? "" : " \\with {" + names + " }";
    }

    private void writePart(Writer w, Part part, int partIndex, List<Fraction> lengths) throws IOException {
        TreeMap<Integer, TreeSet<Integer>> staves = voicesByStaff(part);
        String with = nameBlock(part);

        boolean grand = staves.size() > 1;
        if (grand) {
            w.write("    \\new PianoStaff" + with + " <<\n");
        }
        for (Map.Entry<Integer, TreeSet<Integer>> staff : staves.entrySet()) {
            w.write("    \\new Staff" + (grand ? "" : with) + " <<\n");
            List<Integer> voices = staff.getValue().isEmpty() ? List.of(1) : List.copyOf(staff.getValue());
            StringBuilder lyrics = new StringBuilder();
            for (int v = 0; v < voices.size(); v++) {
                String name = "p" + (partIndex + 1) + "s" + staff.getKey() + "v" + voices.get(v);
                w.write("      \\new Voice = \"" + name + "\" {\n");
                if (voices.size() > 1) {
                    w.write("        " + VOICE_COMMANDS[Math.min(v, VOICE_COMMANDS.length - 1)] + "\n");
                }
                List<Note> sung = writeVoice(w, part, staff.getKey(), voices.get(v), v == 0, lengths);
                w.write("      }\n");
                appendLyrics(lyrics, name, sung);
            }
            w.write(lyrics.toString());
            w.write(CLOSE_SIM);
        }
        if (grand) {
            w.write(CLOSE_SIM);
        }
    }

    /**
     * Write one voice of one staff. The leading voice of a staff also carries its signatures, clefs, bar lines
     * and breaks.
     *
     * @return the notes a lyric syllable can go under, in order
     */
    private List<Note> writeVoice(Writer w, Part part, int staff, int voice, boolean leading,
                                  List<Fraction> lengths) throws IOException {
        VoiceWriter out = new VoiceWriter();
        Signatures current = new Signatures();
        List<Measure> measures = part.measures();
        // A part with beams of its own keeps exactly those; one without is left to LilyPond's beaming.
        if (hasBeams(part)) {
            out.add("\\autoBeamOff");
        }
        for (int m = 0; m < lengths.size(); m++) {
            Measure measure = m < measures.size() ? measures.get(m) : null;
            Optional<Attributes> attributes = measure == null ? Optional.empty() : measure.attributes();
            TimeSignature newMeter = attributes.flatMap(Attributes::timeSignature).orElse(current.meter);
            boolean meterChanged = !newMeter.equals(current.meter);
            current.meter = newMeter;
            if (leading) {
                writeLeadingMarks(out, measure, attributes, m, meterChanged, staff, current, lengths.get(m));
            }
            writeBar(out, measure, staff, voice, leading, lengths.get(m), current.meter);
            out.endMeasure();
        }
        w.write(out.text());
        return out.sung;
    }

    /** One bar's music; a bar longer than its time signature is written unmetered, or LilyPond would split it. */
    private void writeBar(VoiceWriter out, Measure measure, int staff, int voice, boolean leading, Fraction length,
                          TimeSignature meter) {
        Optional<String> style = measure == null ? Optional.empty()
                : measure.barline().map(LilyPondWriter::barStyleFor);
        boolean overlong = length.compareTo(nominalLength(meter)) > 0;
        if (overlong) {
            out.add("\\cadenzaOn");
        }
        writeMeasureContent(out, measure, staff, voice, leading, length);
        if (overlong) {
            if (leading && style.isEmpty()) {
                out.add("\\bar \"|\"");
            }
            out.add("\\cadenzaOff");
        }
        if (leading) {
            style.ifPresent(value -> out.add("\\bar \"" + value + "\""));
        }
    }

    /** The time signature, key and clef last written for a voice. */
    private static final class Signatures {
        TimeSignature meter = new TimeSignature(4, 4);
        KeySignature key;
        Clef clef;
    }

    /** Line breaks, signatures, clef, a repeat start and a pickup length: what only the leading voice writes. */
    private void writeLeadingMarks(VoiceWriter out, Measure measure, Optional<Attributes> attributes, int m,
                                   boolean meterChanged, int staff, Signatures current, Fraction length) {
        if (m > 0 && measure != null && (measure.preferSystemBreak() || measure.forceSystemBreak())) {
            out.add("\\break");
        }
        KeySignature newKey = attributes.flatMap(Attributes::keySignature)
                .orElse(current.key == null ? KeySignature.cMajor() : current.key);
        Clef newClef = attributes.map(Attributes::clefs)
                .filter(c -> c.size() >= staff)
                .map(c -> c.get(staff - 1))
                .orElse(current.clef == null ? Clef.treble() : current.clef);
        TimeSignature meter = current.meter;
        if (m == 0 || meterChanged) {
            writeMeter(out, meter);
        }
        if (current.key == null || newKey.fifths() != current.key.fifths()) {
            out.add("\\key " + LilyPondPitch.keyString(newKey));
            current.key = newKey;
        }
        if (!newClef.equals(current.clef)) {
            out.add("\\clef " + clefToken(newClef));
            current.clef = newClef;
        }
        if (measure != null && (measure.leadingRepeatStart()
                || measure.leadingBarline().map(b -> b.repeat() == Barline.Repeat.FORWARD).orElse(false))) {
            out.add("\\bar \".|:\"");
        }
        if (length.compareTo(nominalLength(meter)) < 0) {
            out.add("\\partial " + skipDuration(length));
        }
    }

    /** LilyPond prints C and cut C by default; figures have to be asked for. */
    private static void writeMeter(VoiceWriter out, TimeSignature meter) {
        boolean commonOrCut = meter.beats() == 4 && meter.beatType() == 4 || meter.beats() == 2 && meter.beatType() == 2;
        if (meter.symbol() == TimeSignature.Symbol.NUMBERS && commonOrCut) {
            out.add("\\numericTimeSignature");
        }
        out.add("\\time " + meter.beats() + "/" + meter.beatType());
    }

    private static boolean hasBeams(Part part) {
        return part.measures().stream()
                .flatMap(measure -> measure.elements().stream())
                .anyMatch(element -> element instanceof Note note && !note.beams().isEmpty()
                        || element instanceof Chord chord && !chord.notes().get(0).beams().isEmpty());
    }

    private void writeMeasureContent(VoiceWriter out, Measure measure, int staff, int voice, boolean leading,
                                     Fraction length) {
        Fraction position = measure == null ? Fraction.ZERO
                : writeElements(out, measure, staff, voice, leading, length);
        if (position.compareTo(length) < 0) {
            out.add("s" + skipDuration(length.minus(position)));
            out.previousDuration = null;
        }
    }

    /** Writes the voice's notes and rests, skips for gaps, and the directions of the first voice; returns the end. */
    private Fraction writeElements(VoiceWriter out, Measure measure, int staff, int voice, boolean leading,
                                   Fraction length) {
        Fraction position = Fraction.ZERO;
        List<Direction> pending = new ArrayList<>();
        for (MeasureTiming.Timed timed : MeasureTiming.of(measure).elements()) {
            MusicElement element = timed.element();
            if (element instanceof Direction direction) {
                if (leading && staff == 1) {
                    pending.add(direction);
                }
            } else if (isInVoice(element, staff, voice)) {
                if (timed.onset().compareTo(position) > 0) {
                    out.closeTuplet();
                    out.add("s" + skipDuration(timed.onset().minus(position)));
                    out.previousDuration = null;
                }
                out.write(element, pending, length);
                pending.clear();
                position = timed.end();
            }
        }
        out.closeTuplet();
        // Markings after the last note of the measure.
        if (!pending.isEmpty()) {
            StringBuilder marks = new StringBuilder("<>");
            pending.forEach(d -> marks.append(postEvent(d)));
            if (marks.length() > 2) {
                out.add(marks.toString());
            }
        }
        return position;
    }

    private static boolean isInVoice(MusicElement element, int staff, int voice) {
        if (!MeasureTiming.isTimed(element)) {
            return false;
        }
        MeasureTiming.VoiceKey key = MeasureTiming.voiceKey(element);
        return key.staff() == staff && key.voice() == voice;
    }

    /** A length in quarters as a LilyPond duration, e.g. {@code 1*3/4}. */
    private static String skipDuration(Fraction quarters) {
        Fraction whole = quarters.times(Fraction.of(1, 4));
        if (whole.denominator() == 1) {
            return whole.numerator() == 1 ? "1" : "1*" + whole.numerator();
        }
        return "1*" + whole.numerator() + "/" + whole.denominator();
    }

    /** A dynamic, hairpin or words, attached after the note they start at. */
    private static String postEvent(Direction direction) {
        return switch (direction.type()) {
            case DirectionType.Dynamic(DynamicMark mark) -> "\\" + mark.name().toLowerCase(Locale.ROOT);
            case DirectionType.Wedge wedge -> switch (wedge.type()) {
                case CRESCENDO -> "\\<";
                case DIMINUENDO -> "\\>";
                default -> "\\!";
            };
            case DirectionType.Words(String text, boolean italic, boolean bold) -> {
                String side = direction.placement() == Placement.BELOW ? "_" : "^";
                if (!bold && !italic) {
                    yield side + quote(text);
                }
                yield side + "\\markup { " + (bold ? "\\bold " : "") + (italic ? "\\italic " : "")
                        + quote(text) + " }";
            }
            default -> "";
        };
    }

    /** The text of one voice as it is assembled. */
    private static final class VoiceWriter {

        private final StringBuilder text = new StringBuilder();
        private final StringBuilder line = new StringBuilder();
        private final List<Note> sung = new ArrayList<>();
        private String previousDuration;
        private TimeModification tuplet;
        private int measuresOnLine;

        void add(String token) {
            if (!line.isEmpty()) {
                line.append(' ');
            }
            line.append(token);
        }

        void endMeasure() {
            add("|");
            if (++measuresOnLine >= 4) {
                flush();
            }
        }

        private void flush() {
            if (!line.isEmpty()) {
                text.append("        ").append(line).append('\n');
                line.setLength(0);
            }
            measuresOnLine = 0;
        }

        String text() {
            flush();
            return text.toString();
        }

        void closeTuplet() {
            if (tuplet != null) {
                add("}");
                tuplet = null;
            }
        }

        void write(MusicElement element, List<Direction> directions, Fraction measureLength) {
            directions.forEach(this::addCommandDirection);
            Note note = Chord.firstNoteOf(element);
            Rest rest = element instanceof Rest r ? r : null;
            NoteType type = note != null ? note.type() : rest.type();
            int dots = note != null ? note.dots() : rest.dots();
            Optional<TimeModification> timed = note != null ? note.timeModification() : rest.timeModification();
            TimeModification modification = timed.orElse(null);
            List<Tuplet> tuplets = note != null ? note.tuplets() : rest.tuplets();
            openTuplet(tuplets, modification);

            String duration = duration(element.duration().quarters(), type, dots, modification);
            boolean wholeMeasure = rest != null && modification == null
                    && element.duration().quarters().equals(measureLength) && (type == null || type == NoteType.WHOLE);

            StringBuilder token = new StringBuilder();
            if (note != null) {
                appendGraceNotes(note);
            }
            if (rest != null) {
                token.append(restLetter(rest, wholeMeasure));
                duration = wholeMeasure ? skipDuration(measureLength) : duration;
            } else {
                appendPitches(token, element, note);
            }
            appendDuration(token, duration);
            if (note != null) {
                appendNoteEvents(token, element, note);
                sung.add(note);
            }
            directions.forEach(d -> token.append(postEvent(d)));
            add(token.toString());
            if (tuplets.stream().anyMatch(t -> t.type() == Tuplet.Type.STOP)) {
                closeTuplet();
            }
        }

        /** A duration is written only when it differs from the one before it. */
        private void appendDuration(StringBuilder token, String duration) {
            if (!duration.equals(previousDuration)) {
                token.append(duration);
            }
            previousDuration = duration;
        }

        /** Tempo and rehearsal marks are commands before the note, unlike dynamics and words. */
        private void addCommandDirection(Direction direction) {
            if (direction.type() instanceof DirectionType.Metronome(NoteType unit, boolean dotted, int perMinute)) {
                add("\\tempo " + LilyPondDuration.typeToNumber(unit) + (dotted ? "." : "") + " = " + perMinute);
            } else if (direction.type() instanceof DirectionType.Rehearsal(String label)) {
                add("\\mark " + quote(label));
            }
        }

        /** Closes the open tuplet when this event starts another or has another ratio, and opens its own. */
        private void openTuplet(List<Tuplet> tuplets, TimeModification modification) {
            boolean starts = tuplets.stream().anyMatch(t -> t.type() == Tuplet.Type.START);
            if (tuplet != null && (starts || !tuplet.equals(modification))) {
                closeTuplet();
            }
            if (tuplet == null && modification != null) {
                add("\\tuplet " + modification.actualNotes() + "/" + modification.normalNotes() + " {");
                tuplet = modification;
                previousDuration = null;
            }
        }

        /** A single pitch, or the pitches of a chord in angle brackets (tied together only when all are tied). */
        private void appendPitches(StringBuilder token, MusicElement element, Note note) {
            if (!(element instanceof Chord chord)) {
                appendPitchToken(token, note.pitch());
                return;
            }
            boolean allTied = chord.notes().stream().allMatch(Note::tieStart);
            token.append('<');
            for (Note member : chord.notes()) {
                if (token.length() > 1) {
                    token.append(' ');
                }
                appendPitchToken(token, member.pitch());
                if (member.tieStart() && !allTied) {
                    token.append('~');
                }
            }
            token.append('>');
        }

        /** The written value of a note, scaled where its type and dots do not give its length. */
        private static String duration(Fraction quarters, NoteType type, int dots, TimeModification modification) {
            if (type != null) {
                String suffix = LilyPondDuration.suffixFor(type, dots);
                Fraction written = Fraction.of(4, LilyPondDuration.typeToNumber(type))
                        .times(Fraction.of((2L << dots) - 1, 1L << dots));
                if (modification != null) {
                    written = written.times(Fraction.of(modification.normalNotes(), modification.actualNotes()));
                }
                if (written.equals(quarters)) {
                    return suffix;
                }
            }
            Fraction unscaled = modification == null ? quarters
                    : quarters.times(Fraction.of(modification.actualNotes(), modification.normalNotes()));
            return skipDuration(unscaled);
        }

        private void appendGraceNotes(Note note) {
            if (note.graceNotes().isEmpty()) {
                return;
            }
            StringBuilder grace = new StringBuilder("\\grace {");
            for (Pitch pitch : note.graceNotes()) {
                grace.append(' ');
                appendPitchToken(grace, pitch);
                grace.append('8');
            }
            add(grace.append(" }").toString());
            previousDuration = null;
        }

        private static void appendNoteEvents(StringBuilder token, MusicElement element, Note note) {
            boolean tied = element instanceof Chord chord
                    ? chord.notes().stream().allMatch(Note::tieStart) : note.tieStart();
            if (tied) {
                token.append('~');
            }
            for (Articulation articulation : note.articulations()) {
                token.append(switch (articulation) {
                    case STACCATO -> "-.";
                    case TENUTO -> "--";
                    case ACCENT -> "->";
                    case MARCATO -> "-^";
                    case STACCATISSIMO -> "\\staccatissimo";
                    case FERMATA -> "\\fermata";
                    case DOWN_BOW -> "\\downbow";
                    case UP_BOW -> "\\upbow";
                    case ROLL -> "";
                });
            }
            for (Beam beam : note.beams()) {
                if (beam.number() == 1 && beam.state() == Beam.State.BEGIN) {
                    token.append('[');
                } else if (beam.number() == 1 && beam.state() == Beam.State.END) {
                    token.append(']');
                }
            }
            if (note.slurs().stream().anyMatch(s -> s.type() == Slur.Type.STOP)) {
                token.append(')');
            }
            if (note.slurs().stream().anyMatch(s -> s.type() == Slur.Type.START)) {
                token.append('(');
            }
        }

        /** {@code s} for an invisible rest, {@code R} for a whole-measure rest, {@code r} otherwise. */
        private static char restLetter(Rest rest, boolean wholeMeasure) {
            if (!rest.visible()) {
                return 's';
            }
            return wholeMeasure ? 'R' : 'r';
        }
    }

    private static void appendPitchToken(StringBuilder line, Pitch pitch) {
        line.append(LilyPondPitch.nameOf(pitch.step(), pitch.alter()));
        // Middle C (C4) is written as c'; each octave above adds a ',
        // each octave below adds a ,.
        int octaveMarks = pitch.octave() - 3;
        if (octaveMarks > 0) {
            for (int i = 0; i < octaveMarks; i++) {
                line.append('\'');
            }
        } else if (octaveMarks < 0) {
            for (int i = 0; i < -octaveMarks; i++) {
                line.append(',');
            }
        }
    }

    private static String barStyleFor(Barline bar) {
        if (bar.repeat() == Barline.Repeat.BACKWARD) {
            return ":|.";
        }
        if (bar.repeat() == Barline.Repeat.BOTH) {
            return ":..:";
        }
        return switch (bar.style()) {
            case DOUBLE -> "||";
            case FINAL -> "|.";
            case HEAVY_LIGHT -> ".|";
            default -> null;
        };
    }

    /** One {@code \lyricsto} block per verse of the notes of a voice. */
    private static void appendLyrics(StringBuilder out, String voiceName, List<Note> notes) {
        List<Integer> verses = notes.stream()
                .flatMap(note -> note.lyrics().stream())
                .map(Lyric::verse)
                .distinct()
                .sorted()
                .toList();
        for (int verse : verses) {
            out.append("      \\new Lyrics \\lyricsto \"").append(voiceName)
                    .append("\" {\n        \\set ignoreMelismata = ##t\n       ");
            for (Note note : notes) {
                Lyric lyric = note.lyrics().stream().filter(l -> l.verse() == verse).findFirst().orElse(null);
                if (lyric == null) {
                    out.append(" _");
                    continue;
                }
                out.append(' ').append(sanitizeLyric(lyric.text()));
                if (lyric.syllabic() == Syllabic.BEGIN || lyric.syllabic() == Syllabic.MIDDLE) {
                    out.append(" --");
                }
            }
            out.append("\n      }\n");
        }
    }

    private static String sanitizeLyric(String text) {
        if (text == null || text.isEmpty()) {
            return "_";
        }
        // Quote when the syllable would otherwise clash with LilyPond tokens.
        if (needsQuoting(text)) {
            return quote(text);
        }
        return text;
    }

    private static boolean needsQuoting(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == '"' || c == '\\' || c == '{' || c == '}'
                    || c == '<' || c == '>' || c == '%') {
                return true;
            }
        }
        return false;
    }

    private static String quote(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '"') {
                sb.append('\\');
            }
            sb.append(c);
        }
        sb.append('"');
        return sb.toString();
    }

    private static String sanitize(String text) {
        // Block-comment safety: strip any nested %} sequences that would
        // otherwise close the enclosing comment prematurely.
        return text.replace("%}", "% }");
    }

    /** The clef as a {@code \\clef} argument, quoted when it carries an octave. */
    private static String clefToken(Clef clef) {
        String name = clefName(clef);
        return switch (clef == null ? 0 : clef.octaveChange()) {
            case -1 -> "\"" + name + "_8\"";
            case 1 -> "\"" + name + "^8\"";
            default -> name;
        };
    }

    private static String clefName(Clef clef) {
        if (clef == null) {
            return TREBLE;
        }
        return switch (clef.sign()) {
            case G -> TREBLE;
            case F -> "bass";
            case C -> switch (clef.line()) {
                case 1 -> "soprano";
                case 2 -> "mezzosoprano";
                case 3 -> ALTO;
                case 4 -> "tenor";
                case 5 -> "baritone";
                default -> ALTO;
            };
            case PERCUSSION -> PERCUSSION;
            case TAB -> "tab";
            case NONE -> TREBLE;
        };
    }

    private static String firstCreator(Score score, String role) {
        for (Creator c : score.creators()) {
            if (role.equalsIgnoreCase(c.role())) {
                return c.name();
            }
        }
        return null;
    }

    
}
