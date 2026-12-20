package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Syllabic;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.DirectionType;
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
 * <p>One tune ({@code X:N}) is emitted per {@link Part}. ABC voices
 * ({@code V:}) are not written: each tune carries only the part's primary
 * voice - the staff and voice of its first note or rest - so a multi-voice
 * or grand-staff part keeps correct rhythm instead of having its voices
 * strung one after another. The unit note length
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
        int tuneIndex = 1;
        for (Part part : parts) {
            writeTune(w, tuneIndex, part, title, composer);
            if (tuneIndex < parts.size()) {
                w.write("\n");
            }
            tuneIndex++;
        }
        if (parts.isEmpty()) {
            // Emit an empty stub tune so the file is still valid ABC.
            w.write("X:1\n");
            if (title != null) {
                w.write("T:" + title + "\n");
            }
            w.write("M:4/4\nL:1/8\nK:C\n");
        }
    }

    private static String firstCreator(Score score, String role) {
        for (Creator c : score.creators()) {
            if (role.equalsIgnoreCase(c.role())) {
                return c.name();
            }
        }
        return null;
    }

    private void writeTune(Writer w, int index, Part part, String scoreTitle, String composer) throws IOException {
        w.write("X:" + index + "\n");
        // Later tunes of a file are told apart by their titles, which the reader takes as part names.
        String title = index > 1 && part.name() != null ? part.name() : scoreTitle;
        if (title == null || title.isEmpty()) {
            title = part.name();
        }
        if (title != null && !title.isEmpty()) {
            w.write("T:" + sanitize(title) + "\n");
        }
        if (composer != null && !composer.isEmpty()) {
            w.write("C:" + sanitize(composer) + "\n");
        }

        // Discover meter and key from the first measure with attributes.
        TimeSignature meter = null;
        KeySignature key = null;
        for (Measure m : part.measures()) {
            Optional<Attributes> a = m.attributes();
            if (a.isPresent()) {
                if (meter == null) {
                    meter = a.get().timeSignature().orElse(null);
                }
                if (key == null) {
                    key = a.get().keySignature().orElse(null);
                }
            }
            if (meter != null && key != null) {
                break;
            }
        }
        if (meter == null) {
            meter = new TimeSignature(4, 4);
        }
        if (key == null) {
            key = KeySignature.cMajor();
        }

        w.write("M:" + meterString(meter) + "\n");
        w.write("L:" + UNIT_NUM + "/" + UNIT_DEN + "\n");
        Clef clef = part.measures().stream()
                .flatMap(m -> m.attributes().stream())
                .flatMap(a -> a.clefs().stream())
                .findFirst()
                .orElse(Clef.treble());
        w.write("K:" + keyString(key) + clefString(clef) + "\n");

        writeBody(w, part, key, meter);
    }

    private static String sanitize(String s) {
        // Strip newlines and % (which start comments) to keep info fields
        // syntactically well-formed on a single line.
        return s.replace('\n', ' ').replace('\r', ' ').replace("%", "");
    }

    private void writeBody(Writer w, Part part, KeySignature key, TimeSignature meter) throws IOException {
        List<Measure> measures = part.measures();
        MeasureTiming.VoiceKey primaryVoice = primaryVoice(part);
        // Without system breaks of its own the tune is wrapped with continuations, which break nothing.
        boolean hasBreaks = measures.stream().anyMatch(AbcWriter::startsSystem);
        KeySignature currentKey = key;
        TimeSignature currentMeter = meter;
        Map<String, Integer> measureAccidentals = new HashMap<>();
        StringBuilder line = new StringBuilder();
        List<Note> sung = new ArrayList<>();
        int measuresOnLine = 0;
        for (int i = 0; i < measures.size(); i++) {
            Measure measure = measures.get(i);
            if (i == 0) {
                line.append(measure.leadingBarline().map(AbcWriter::openingBar).orElse(""));
            }
            String ending = measure.ending().orElse(null);
            if (ending != null && (i == 0 || !ending.equals(measures.get(i - 1).ending().orElse(null)))) {
                line.append('[').append(ending).append(' ');
            }
            Optional<Attributes> attributes = measure.attributes();
            if (i > 0 && attributes.isPresent()) {
                KeySignature newKey = attributes.get().keySignature().orElse(currentKey);
                if (newKey.fifths() != currentKey.fifths()) {
                    line.append("[K:").append(keyString(newKey)).append(']');
                    currentKey = newKey;
                }
                TimeSignature newMeter = attributes.get().timeSignature().orElse(currentMeter);
                if (!newMeter.equals(currentMeter)) {
                    line.append("[M:").append(meterString(newMeter)).append(']');
                    currentMeter = newMeter;
                }
            }
            measureAccidentals.clear();
            for (MusicElement element : measure.elements()) {
                if (element instanceof Direction direction) {
                    writeDirection(line, direction);
                } else if (element instanceof Harmony harmony) {
                    line.append('"').append(harmony.displayLabel()
                            .replace("\u266f", "#").replace("\u266d", "b")).append('"');
                } else if (MeasureTiming.isTimed(element)
                        && MeasureTiming.voiceKey(element).equals(primaryVoice)) {
                    writeElement(line, element, currentKey, measureAccidentals);
                    // Rests take no syllable.
                    if (element instanceof Note note) {
                        sung.add(note);
                    } else if (element instanceof Chord chord) {
                        sung.add(chord.notes().get(0));
                    }
                    // Notes written without a space between them are beamed together.
                    if (!beamedToNext(element)) {
                        line.append(' ');
                    }
                }
            }
            Measure next = i + 1 < measures.size() ? measures.get(i + 1) : null;
            trimSpace(line);
            line.append(barToken(measure, next));
            measuresOnLine++;
            boolean systemEnds = next != null && startsSystem(next);
            boolean wrap = !hasBreaks && measuresOnLine >= 4;
            if (next == null || systemEnds || wrap) {
                w.write(line.toString());
                w.write(next != null && wrap ? "\\\n" : "\n");
                // Lyrics follow the line they belong to; a continued line collects them until its end.
                writeLyrics(w, sung);
                sung.clear();
                line.setLength(0);
                measuresOnLine = 0;
            }
        }
        // Emit any ABC "words after tune" verses collected on the part.
        for (String text : part.postTuneText()) {
            w.write("W:");
            w.write(sanitize(text));
            w.write("\n");
        }
    }

    private static boolean startsSystem(Measure measure) {
        return measure.preferSystemBreak() || measure.forceSystemBreak();
    }

    private static void trimSpace(StringBuilder line) {
        while (line.length() > 0 && line.charAt(line.length() - 1) == ' ') {
            line.setLength(line.length() - 1);
        }
    }

    private static boolean beamedToNext(MusicElement element) {
        Note note = element instanceof Note n ? n : element instanceof Chord c ? c.notes().get(0) : null;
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
            case DirectionType.Dynamic dynamic ->
                    line.append('!').append(dynamic.mark().name().toLowerCase(Locale.ROOT)).append('!');
            case DirectionType.Metronome tempo -> line.append("[Q:1/4=").append(tempo.perMinute()).append(']');
            case DirectionType.Wedge wedge -> line.append(switch (wedge.type()) {
                case CRESCENDO -> "!<(!";
                case DIMINUENDO -> "!>(!";
                default -> "!<)!";
            });
            default -> {
                // Words and rehearsal marks are not written: the reader has no place for them.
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

    private static String clefString(Clef clef) {
        return switch (clef.sign()) {
            case F -> " clef=bass";
            case C -> clef.line() == 4 ? " clef=tenor" : " clef=alto";
            default -> "";
        };
    }

    /**
     * The (staff, voice) of the part's first note or rest.
     */
    private static MeasureTiming.VoiceKey primaryVoice(Part part) {
        for (Measure measure : part.measures()) {
            for (MusicElement element : measure.elements()) {
                if (MeasureTiming.isTimed(element)) {
                    return MeasureTiming.voiceKey(element);
                }
            }
        }
        return new MeasureTiming.VoiceKey(1, 1);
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
                (long) duration.divisions() * 4L * UNIT_NUM);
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
