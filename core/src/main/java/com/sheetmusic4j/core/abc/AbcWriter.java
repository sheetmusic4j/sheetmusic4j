package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.PartGroup;
import com.sheetmusic4j.core.model.GroupSymbol;
import java.util.TreeSet;
import java.util.TreeMap;
import java.util.Comparator;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Syllabic;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Articulation;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.sheetmusic4j.core.io.ScoreWriter;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Writes a {@link Score} as an ABC music notation document. Emits the same
 * subset understood by {@link AbcReader} so that a read/write/read
 * round-trip is structurally stable.
 *
 * <p>A score is one tune. Several parts, staves or voices become ABC voices
 * ({@code V:}) arranged by {@code %%score}. The unit note length
 * is fixed at {@code L:1/8}, which is the ABC convention for most tune types
 * and is compatible with all common note values through {@code Duration}
 * arithmetic.
 */
public final class AbcWriter implements ScoreWriter {

    /** Numerator of the fixed unit note length ({@code 1/8}). */
    private static final int UNIT_NUM = 1;
    /** Denominator of the fixed unit note length ({@code 1/8}). */
    private static final int UNIT_DEN = 8;

    @Override
    public void write(Score score, Path path) {
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path))) {
            write(score, out);
        } catch (IOException e) {
            throw new AbcException("Could not write ABC file: " + path, e);
        }
    }

    @Override
    public void write(Score score, OutputStream out) {
        try (Writer w = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
            writeScore(w, score);
        } catch (IOException e) {
            throw new AbcException("Failed to write ABC stream", e);
        }
    }

    private void writeScore(Writer w, Score score) throws IOException {
        List<Part> parts = score.parts();
        String composer = firstCreator(score, "composer");
        String title = score.workTitle().or(score::movementTitle).orElse(null);
        if (parts.size() > 1 || parts.size() == 1 && voices(parts.get(0)).size() > 1) {
            writeVoicedTune(w, score, title, composer);
        } else if (parts.size() == 1) {
            writeTune(w, parts.get(0), title, composer);
        } else {
            // Emit an empty stub tune so the file is still valid ABC.
            w.write("X:1\n");
            if (title != null) {
                w.write("T:" + sanitize(title) + "\n");
            }
            w.write("M:4/4\nL:1/8\nK:C\n");
        }
    }

    /** The (staff, voice) timelines of a part in order; at least one for every staff it uses. */
    private static List<MeasureTiming.VoiceKey> voices(Part part) {
        TreeSet<MeasureTiming.VoiceKey> keys = new TreeSet<>(
                Comparator.comparingInt(MeasureTiming.VoiceKey::staff)
                        .thenComparingInt(MeasureTiming.VoiceKey::voice));
        for (Measure measure : part.measures()) {
            for (MusicElement element : measure.elements()) {
                if (MeasureTiming.isTimed(element)) {
                    keys.add(MeasureTiming.voiceKey(element));
                }
            }
        }
        if (keys.isEmpty()) {
            keys.add(new MeasureTiming.VoiceKey(1, 1));
        }
        return List.copyOf(keys);
    }

    private static String firstCreator(Score score, String role) {
        for (Creator c : score.creators()) {
            if (role.equalsIgnoreCase(c.role())) {
                return c.name();
            }
        }
        return null;
    }

    private void writeTune(Writer w, Part part, String scoreTitle, String composer) throws IOException {
        KeySignature key = firstKey(part);
        TimeSignature meter = firstMeter(part);
        writeHeader(w, scoreTitle != null && !scoreTitle.isEmpty() ? scoreTitle : part.name(), composer, meter);
        w.write("K:" + keyString(key) + clefString(firstClef(part, 1)) + "\n");
        writeBody(w, part, voices(part).get(0), true, true, key, meter);
    }

    /**
     * Several parts or voices are one tune with a {@code V:} voice each, laid out by {@code %%score}:
     * braces join the staves of a part, parentheses the voices of a staff and brackets a part group.
     */
    private void writeVoicedTune(Writer w, Score score, String title, String composer) throws IOException {
        List<Part> parts = score.parts();
        PartGroup group = score.partGroups().stream()
                .filter(g -> g.symbol() != GroupSymbol.NONE && g.endPartIndex() > g.startPartIndex())
                .findFirst()
                .orElse(null);
        StringBuilder layout = new StringBuilder("%%score");
        StringBuilder declarations = new StringBuilder();
        List<List<String>> ids = new ArrayList<>();
        int nextId = 1;
        for (int i = 0; i < parts.size(); i++) {
            List<String> partIds = new ArrayList<>();
            Map<Integer, List<String>> staves = declareVoices(parts.get(i), nextId, partIds, declarations);
            nextId += partIds.size();
            ids.add(partIds);
            layout.append(' ');
            layout.append(group != null && group.startPartIndex() == i ? "[" : "");
            layout.append(staffLayout(staves));
            layout.append(group != null && group.endPartIndex() == i ? "]" : "");
        }

        KeySignature key = firstKey(parts.get(0));
        TimeSignature meter = firstMeter(parts.get(0));
        writeHeader(w, title, composer, meter);
        w.write(layout + "\n");
        w.write(declarations.toString());
        w.write("K:" + keyString(key) + "\n");
        for (int i = 0; i < parts.size(); i++) {
            List<MeasureTiming.VoiceKey> voices = voices(parts.get(i));
            for (int v = 0; v < voices.size(); v++) {
                w.write("V:" + ids.get(i).get(v) + "\n");
                writeBody(w, parts.get(i), voices.get(v), v == 0, i == 0 && v == 0, key, meter);
            }
        }
    }

    /**
     * Numbers the voices of a part from {@code firstId}, writes their {@code V:} declarations and returns the ids
     * by staff.
     */
    private static Map<Integer, List<String>> declareVoices(Part part, int firstId, List<String> partIds,
                                                            StringBuilder declarations) {
        Map<Integer, List<String>> staves = new TreeMap<>();
        int nextId = firstId;
        for (MeasureTiming.VoiceKey voice : voices(part)) {
            String id = Integer.toString(nextId++);
            partIds.add(id);
            staves.computeIfAbsent(voice.staff(), staff -> new ArrayList<>()).add(id);
            declarations.append("V:").append(id).append(' ').append(clefName(firstClef(part, voice.staff())));
            if (part.name() != null && partIds.size() == 1) {
                declarations.append(" name=\"").append(sanitize(part.name()).replace("\"", "'")).append('"');
            }
            declarations.append('\n');
        }
        return staves;
    }

    /** Braces join the staves of a part, parentheses the voices of a staff. */
    private static String staffLayout(Map<Integer, List<String>> staves) {
        List<String> staffTexts = staves.values().stream()
                .map(v -> v.size() > 1 ? "(" + String.join(" ", v) + ")" : v.get(0))
                .toList();
        return staffTexts.size() > 1 ? "{" + String.join(" ", staffTexts) + "}" : staffTexts.get(0);
    }

    private static void writeHeader(Writer w, String title, String composer, TimeSignature meter) throws IOException {
        w.write("X:1\n");
        if (title != null && !title.isEmpty()) {
            w.write("T:" + sanitize(title) + "\n");
        }
        if (composer != null && !composer.isEmpty()) {
            w.write("C:" + sanitize(composer) + "\n");
        }
        w.write("M:" + meterString(meter) + "\n");
        w.write("L:" + UNIT_NUM + "/" + UNIT_DEN + "\n");
    }

    private static KeySignature firstKey(Part part) {
        return part.measures().stream()
                .flatMap(m -> m.attributes().stream())
                .flatMap(a -> a.keySignature().stream())
                .findFirst()
                .orElse(KeySignature.cMajor());
    }

    private static TimeSignature firstMeter(Part part) {
        return part.measures().stream()
                .flatMap(m -> m.attributes().stream())
                .flatMap(a -> a.timeSignature().stream())
                .findFirst()
                .orElse(new TimeSignature(4, 4));
    }

    private static Clef firstClef(Part part, int staff) {
        return part.measures().stream()
                .flatMap(m -> m.attributes().stream())
                .filter(a -> a.clefs().size() >= staff)
                .map(a -> a.clefs().get(staff - 1))
                .findFirst()
                .orElse(Clef.treble());
    }

    private static String sanitize(String s) {
        // Strip newlines and % (which start comments) to keep info fields
        // syntactically well-formed on a single line.
        return s.replace('\n', ' ').replace('\r', ' ').replace("%", "");
    }

    /**
     * Write one voice of a part. The part's leading voice carries its directions and chord symbols.
     */
    private void writeBody(Writer w, Part part, MeasureTiming.VoiceKey voice, boolean leading, boolean withVerses,
                           KeySignature key, TimeSignature meter) throws IOException {
        List<Measure> measures = part.measures();
        // Without system breaks of its own the tune is wrapped with continuations, which break nothing.
        boolean hasBreaks = measures.stream().anyMatch(AbcWriter::startsSystem);
        BodyState state = new BodyState(key, meter);
        for (int i = 0; i < measures.size(); i++) {
            Measure measure = measures.get(i);
            Measure next = i + 1 < measures.size() ? measures.get(i + 1) : null;
            writeMeasureStart(state, measure, i == 0 ? null : measures.get(i - 1), i == 0);
            if (writeMeasureElements(state, measure, voice, leading)) {
                writeSilentBar(state, measure);
            }
            trimSpace(state.line);
            state.line.append(barToken(measure, next));
            state.measuresOnLine++;
            boolean wrap = !hasBreaks && state.measuresOnLine >= 4;
            if (next == null || startsSystem(next) || wrap) {
                w.write(state.line.toString());
                w.write(next != null && wrap ? "\\\n" : "\n");
                // Lyrics follow the line they belong to; a continued line collects them until its end.
                writeLyrics(w, state.sung);
                state.sung.clear();
                state.line.setLength(0);
                state.measuresOnLine = 0;
            }
        }
        // Emit any ABC "words after tune" verses collected on the part.
        for (String text : withVerses ? part.postTuneText() : List.<String>of()) {
            w.write("W:");
            w.write(sanitize(text));
            w.write("\n");
        }
    }

    /** What is written of a voice's body so far: the line, the key and meter in force, and the notes to sing. */
    private static final class BodyState {
        KeySignature key;
        TimeSignature meter;
        final Map<String, Integer> measureAccidentals = new HashMap<>();
        final StringBuilder line = new StringBuilder();
        final List<Note> sung = new ArrayList<>();
        int measuresOnLine;

        BodyState(KeySignature key, TimeSignature meter) {
            this.key = key;
            this.meter = meter;
        }
    }

    /** The opening bar of the tune, the start of an ending, and key and meter changes. */
    private void writeMeasureStart(BodyState state, Measure measure, Measure previous, boolean first) {
        StringBuilder line = state.line;
        if (first) {
            line.append(measure.leadingBarline().map(AbcWriter::openingBar).orElse(""));
        }
        String ending = measure.ending().orElse(null);
        if (ending != null && (previous == null || !ending.equals(previous.ending().orElse(null)))) {
            line.append('[').append(ending).append(' ');
        }
        Optional<Attributes> attributes = measure.attributes();
        if (attributes.isPresent()) {
            KeySignature newKey = attributes.get().keySignature().orElse(state.key);
            if (newKey.fifths() != state.key.fifths()) {
                line.append("[K:").append(keyString(newKey)).append(']');
                state.key = newKey;
            }
            TimeSignature newMeter = attributes.get().timeSignature().orElse(state.meter);
            if (!newMeter.equals(state.meter)) {
                line.append("[M:").append(meterString(newMeter)).append(']');
                state.meter = newMeter;
            }
        }
    }

    /** Writes the voice's notes and rests (and, for the leading voice, directions and chords); true if none. */
    private boolean writeMeasureElements(BodyState state, Measure measure, MeasureTiming.VoiceKey voice,
                                         boolean leading) {
        state.measureAccidentals.clear();
        boolean silent = true;
        for (MusicElement element : measure.elements()) {
            if (!leading && !MeasureTiming.isTimed(element)) {
                continue;
            }
            if (element instanceof Direction direction) {
                writeDirection(state.line, direction);
            } else if (element instanceof Harmony harmony) {
                state.line.append('"').append(harmony.displayLabel()
                        .replace("\u266f", "#").replace("\u266d", "b")).append('"');
            } else if (MeasureTiming.isTimed(element) && MeasureTiming.voiceKey(element).equals(voice)) {
                silent = false;
                writeElement(state.line, element, state.key, state.measureAccidentals);
                // Rests take no syllable.
                Note sung = Chord.firstNoteOf(element);
                if (sung != null) {
                    state.sung.add(sung);
                }
                // Notes written without a space between them are beamed together.
                if (!beamedToNext(element)) {
                    state.line.append(' ');
                }
            }
        }
        return silent;
    }

    /** The voice rests unseen through a bar it has nothing in, to stay in step with the others. */
    private void writeSilentBar(BodyState state, Measure measure) {
        Fraction length = MeasureTiming.of(measure).duration();
        if (!length.isPositive()) {
            length = Fraction.of(4L * state.meter.beats(), state.meter.beatType());
        }
        state.line.append('x');
        appendLengthSuffix(state.line, new Duration((int) length.numerator(), (int) length.denominator()));
    }

    private static boolean startsSystem(Measure measure) {
        return measure.preferSystemBreak() || measure.forceSystemBreak();
    }

    private static void trimSpace(StringBuilder line) {
        while (!line.isEmpty() && line.charAt(line.length() - 1) == ' ') {
            line.setLength(line.length() - 1);
        }
    }

    private static boolean beamedToNext(MusicElement element) {
        Note note = Chord.firstNoteOf(element);
        return note != null && note.beams().stream().anyMatch(beam -> beam.number() == 1
                && (beam.state() == Beam.State.BEGIN || beam.state() == Beam.State.CONTINUE));
    }

    private static String openingBar(Barline barline) {
        return barline.repeat() == Barline.Repeat.FORWARD ? "|:" : "[|";
    }

    /** The bar line between a measure and the next one: its closing line and the next one's opening line. */
    private static String barToken(Measure measure, Measure next) {
        Barline closing = measure.barline().orElse(null);
        Barline opening = next == null ? null : next.leadingBarline().orElse(null);
        String token = "|";
        if (closing != null) {
            token = switch (closing.repeat()) {
                case BACKWARD -> ":|";
                case BOTH -> "::";
                default -> switch (closing.style()) {
                    case DOUBLE -> "||";
                    case FINAL -> "|]";
                    case HEAVY_LIGHT -> "[|";
                    case REGULAR -> "|";
                };
            };
        }
        if (opening == null) {
            return token;
        }
        return "|".equals(token) ? openingBar(opening) : token + " " + openingBar(opening);
    }

    private static void writeDirection(StringBuilder line, Direction direction) {
        switch (direction.type()) {
            case DirectionType.Dynamic(DynamicMark mark) ->
                    line.append('!').append(mark.name().toLowerCase(Locale.ROOT)).append('!');
            case DirectionType.Metronome tempo -> line.append("[Q:1/4=").append(tempo.perMinute()).append(']');
            case DirectionType.Wedge wedge -> line.append(switch (wedge.type()) {
                case CRESCENDO -> "!<(!";
                case DIMINUENDO -> "!>(!";
                default -> "!<)!";
            });
            case DirectionType.Words words -> line.append('"')
                    .append(direction.placement() == Placement.BELOW ? '_' : '^')
                    .append(sanitize(words.text()).replace('"', '\''))
                    .append('"');
            default -> {
                // Rehearsal marks are not written: the reader has no place for them.
            }
        }
    }

    /** One {@code w:} line per verse, with {@code *} under every note without a syllable. */
    private static void writeLyrics(Writer w, List<Note> notes) throws IOException {
        List<Integer> verses = notes.stream()
                .flatMap(note -> note.lyrics().stream())
                .map(Lyric::verse)
                .distinct()
                .sorted()
                .toList();
        for (int verse : verses) {
            StringBuilder words = new StringBuilder("w:");
            for (Note note : notes) {
                Lyric lyric = note.lyrics().stream()
                        .filter(l -> l.verse() == verse)
                        .findFirst()
                        .orElse(null);
                if (lyric == null) {
                    words.append(" *");
                    continue;
                }
                boolean continues = lyric.syllabic() == Syllabic.BEGIN
                        || lyric.syllabic() == Syllabic.MIDDLE;
                words.append(' ').append(sanitize(lyric.text()).replace("-", "\\-").replace(' ', '~'))
                        .append(continues ? "-" : "");
            }
            w.write(words + "\n");
        }
    }

    private static String meterString(TimeSignature meter) {
        return switch (meter.symbol()) {
            case COMMON -> "C";
            case CUT -> "C|";
            case NUMBERS -> meter.beats() + "/" + meter.beatType();
        };
    }

    private static String clefName(Clef clef) {
        return "clef=" + switch (clef.sign()) {
            case F -> "bass";
            case C -> clef.line() == 4 ? "tenor" : "alto";
            default -> "treble";
        };
    }

    private static String clefString(Clef clef) {
        return switch (clef.sign()) {
            case F -> " clef=bass";
            case C -> clef.line() == 4 ? " clef=tenor" : " clef=alto";
            default -> "";
        };
    }

    private void writeElement(StringBuilder line, MusicElement element, KeySignature key,
            Map<String, Integer> measureAccidentals) {
        if (element instanceof Note note) {
            writeNoteish(line, note, key, measureAccidentals, false);
        } else if (element instanceof Rest rest) {
            writeRest(line, rest);
        } else if (element instanceof Chord chord) {
            writeChord(line, chord, key, measureAccidentals);
        }
        // Directions/Harmony: dropped in MVP output.
    }

    private void writeChord(StringBuilder line, Chord chord, KeySignature key,
            Map<String, Integer> measureAccidentals) {
        List<Note> notes = chord.notes();
        // Track tuplet & slur decorations off the first note only.
        Note first = notes.get(0);
        emitTupletAndSlurStarts(line, first);
        appendMarks(line, first);
        line.append('[');
        for (Note n : notes) {
            writeNoteish(line, n, key, measureAccidentals, true);
        }
        line.append(']');
        appendLengthSuffix(line, first.duration());
        if (first.tieStart()) {
            line.append('-');
        }
        emitSlurStops(line, first);
        emitTupletStops();
        }

    private void writeNoteish(StringBuilder line, Note note, KeySignature key,
            Map<String, Integer> measureAccidentals, boolean insideChord) {
        Pitch pitch = note.pitch();
        int expectedAlter;
        String carryKey = pitch.step().name() + pitch.octave();
        Integer carry = measureAccidentals.get(carryKey);
        if (carry != null) {
            expectedAlter = carry;
        } else {
            expectedAlter = key.alter(pitch.step());
        }
        boolean writeAccidental = note.displayedAccidental().isPresent()
                || pitch.alter() != expectedAlter;

        if (!insideChord) {
            emitTupletAndSlurStarts(line, note);
            appendMarks(line, note);
        }
        if (writeAccidental) {
            line.append(alterString(pitch.alter()));
            measureAccidentals.put(carryKey, pitch.alter());
        }
        line.append(pitchLetter(pitch));
        line.append(octaveMarks(pitch));
        if (!insideChord) {
            appendLengthSuffix(line, note.duration());
            if (note.tieStart()) {
                line.append('-');
            }
            emitSlurStops(line, note);
            emitTupletStops();
            }
            }

    private void writeRest(StringBuilder line, Rest rest) {
        line.append(rest.visible() ? 'z' : 'x');
        appendLengthSuffix(line, rest.duration());
    }

    private static void emitTupletAndSlurStarts(StringBuilder line, Note note) {
        for (Tuplet t : note.tuplets()) {
            if (t.type() == Tuplet.Type.START) {
                TimeModification tm = note.timeModification().orElse(null);
                int actual = tm != null ? tm.actualNotes() : t.number();
                line.append('(').append(actual);
            }
        }
        for (Slur s : note.slurs()) {
            if (s.type() == Slur.Type.START) {
                line.append('(');
            }
        }
    }

    /** Grace notes and decorations, which precede the note or chord they belong to. */
    private static void appendMarks(StringBuilder line, Note note) {
        if (!note.graceNotes().isEmpty()) {
            line.append('{');
            for (Pitch grace : note.graceNotes()) {
                line.append(grace.alter() == 0 ? "" : alterString(grace.alter()))
                        .append(pitchLetter(grace)).append(octaveMarks(grace));
            }
            line.append('}');
        }
        for (Articulation articulation : note.articulations()) {
            line.append(switch (articulation) {
                case STACCATO -> ".";
                case ROLL -> "~";
                case DOWN_BOW -> "v";
                case UP_BOW -> "u";
                case FERMATA -> "!fermata!";
                case TENUTO -> "!tenuto!";
                case ACCENT -> "!accent!";
                case STACCATISSIMO -> "!wedge!";
                case MARCATO -> "!marcato!";
            });
        }
    }

    private static void emitSlurStops(StringBuilder line, Note note) {
        for (Slur s : note.slurs()) {
            if (s.type() == Slur.Type.STOP) {
                line.append(')');
            }
        }
    }

    private static void emitTupletStops() {
        // No explicit stop marker in ABC — implicit at count end. Nothing to
        // emit, but the hook is here so the write pattern matches slurs.
    }

    private static String alterString(int alter) {
        return switch (alter) {
            case -2 -> "__";
            case -1 -> "_";
            case 0 -> "=";
            case 1 -> "^";
            case 2 -> "^^";
            default -> "";
        };
    }

    private static String pitchLetter(Pitch p) {
        String letter = p.step().name();
        if (p.octave() >= 5) {
            letter = letter.toLowerCase();
        }
        return letter;
    }

    private static String octaveMarks(Pitch p) {
        int octave = p.octave();
        if (octave >= 6) {
            return "'".repeat(octave - 5);
        }
        if (octave <= 3) {
            return ",".repeat(4 - octave);
        }
        return "";
    }

    private static void appendLengthSuffix(StringBuilder line, Duration duration) {
        // multiplier = quarters / (4/UNIT_DEN * UNIT_NUM)
        //            = (value / divisions) / (4*UNIT_NUM/UNIT_DEN)
        //            = value * UNIT_DEN / (divisions * 4 * UNIT_NUM)
        Fraction multiplier = Fraction.of((long) duration.value() * UNIT_DEN,
                duration.divisions() * 4L * UNIT_NUM);
        long num = multiplier.numerator();
        long den = multiplier.denominator();
        if (num == 1 && den == 1) {
            return;
        }
        if (den == 1) {
            line.append(num);
            return;
        }
        if (num == 1 && den == 2) {
            line.append('/');
            return;
        }
        if (num == 1) {
            line.append('/').append(den);
            return;
        }
        line.append(num).append('/').append(den);
    }

    /** Render the key signature as an ABC {@code K:} value (e.g. "G", "Bb", "F#"). */
    private static String keyString(KeySignature key) {
        return switch (key.fifths()) {
            case -7 -> "Cb";
            case -6 -> "Gb";
            case -5 -> "Db";
            case -4 -> "Ab";
            case -3 -> "Eb";
            case -2 -> "Bb";
            case -1 -> "F";
            case 0 -> "C";
            case 1 -> "G";
            case 2 -> "D";
            case 3 -> "A";
            case 4 -> "E";
            case 5 -> "B";
            case 6 -> "F#";
            case 7 -> "C#";
            default -> "C";
        };
    }

    }
