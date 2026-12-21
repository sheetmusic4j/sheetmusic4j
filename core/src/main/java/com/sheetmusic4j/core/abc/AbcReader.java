package com.sheetmusic4j.core.abc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.sheetmusic4j.core.io.ScoreReader;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.model.Syllabic;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Reads an ABC music notation document into a {@link Score}.
 *
 * <p>The parser handles the MVP subset described in the module documentation:
 * headers (X, T, C, M, L, K, Q), pitched notes with accidentals and octave
 * marks, rests, chords, ties, slurs, tuplets, broken rhythm, bar lines,
 * inline fields, and {@code w:} lyric lines. Unsupported constructs
 * (decorations, grace notes, guitar-chord annotations, multi-voice) are
 * skipped silently so parsers survive real-world files.
 *
 * <p>Only the first tune (leading {@code X:} block) is loaded; subsequent
 * tunes in a multi-tune file are ignored for MVP.
 */
public final class AbcReader implements ScoreReader {

    /** Stands in for {@code \\-} in a lyric line while it is split at the other hyphens. */
    static final char ESCAPED_HYPHEN = '\u0001';

    /** Divisions per quarter note used by the produced {@link Score}. */
    static final int DIVISIONS = 96;

    @Override
    public Score read(Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            return read(in);
        } catch (IOException e) {
            throw new AbcException("Could not read ABC file: " + path, e);
        }
    }

    @Override
    public Score read(InputStream in) {
        try {
            String text = readAll(in);
            return parse(text);
        } catch (IOException e) {
            throw new AbcException("Failed to read ABC stream", e);
        }
    }

    private String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }

    private Score parse(String text) {
        List<String> lines = splitLines(text);
        List<List<String>> tunes = splitTunes(lines);
        Score.Builder score = Score.builder();
        int index = 1;
        for (List<String> tuneLines : tunes) {
            if (AbcVoices.isMultiVoice(tuneLines)) {
                AbcVoices.read(score, tuneLines, (voice, voiceLines) -> parseTune(voice, voiceLines, 1));
            } else {
                parseTune(score, tuneLines.stream().filter(l -> !AbcVoices.isLayoutDirective(l)).toList(), index);
            }
            index++;
            // MVP: keep parsing subsequent tunes as additional parts so
            // multi-tune files are still readable. If the user only wants the
            // first, they can pick score.parts().get(0).
        }
        if (score.build().parts().isEmpty()) {
            // Defensive fallback: produce an empty score rather than throwing
            // for files that carry no music (headers only).
            return score.build();
        }
        return score.build();
    }

    private List<String> splitLines(String text) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                out.add(text.substring(start, i));
                start = i + 1;
            } else if (c == '\r') {
                out.add(text.substring(start, i));
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                start = i + 1;
            }
        }
        if (start < text.length()) {
            out.add(text.substring(start));
        }
        return out;
    }

    private List<List<String>> splitTunes(List<String> lines) {
        List<List<String>> out = new ArrayList<>();
        List<String> current = null;
        for (String raw : lines) {
            String directive = raw.stripLeading();
            if (current != null && AbcVoices.isLayoutDirective(directive)) {
                current.add(directive);
                continue;
            }
            if (directive.startsWith("%")) {
                // Pure comment line (full-line %/%% directive): ignored, and
                // must NOT be treated as a blank separator line below, since
                // stripping its content would otherwise make it look blank
                // and prematurely terminate the tune it appears inside of.
                continue;
            }
            String stripped = stripInlineComment(raw);
            if (isBlank(stripped)) {
                if (current != null && !current.isEmpty()) {
                    // Blank line terminates a tune only when the tune has
                    // already accumulated content; otherwise skip.
                    current = null;
                }
                continue;
            }
            if (stripped.startsWith("X:")) {
                current = new ArrayList<>();
                out.add(current);
                current.add(stripped);
            } else if (current != null) {
                current.add(stripped);
            }
            // Lines before any X: (file-level info) are ignored for MVP.
        }
        return out;
    }

    private static boolean isBlank(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isWhitespace(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Strip trailing {@code %} comments. Note ABC allows {@code \%} to escape
     * a literal percent sign — for MVP we treat all {@code %} as comment
     * starters, which is safe for parsing (escapes only affect typesetting).
     */
    private static String stripInlineComment(String line) {
        int p = line.indexOf('%');
        if (p < 0) {
            return line;
        }
        // Preserve leading whitespace/BOM but drop the comment.
        return line.substring(0, p);
    }

    private void parseTune(Score.Builder score, List<String> tuneLines, int fallbackIndex) {
        TuneHeader header = new TuneHeader();
        header.referenceNumber = fallbackIndex;
        int cursor = 0;
        // Header phase: everything up to (and including) K:.
        boolean bodyStarted = false;
        while (cursor < tuneLines.size()) {
            String line = tuneLines.get(cursor);
            if (isInfoField(line)) {
                char field = line.charAt(0);
                String value = line.substring(2).trim();
                applyHeaderField(header, field, value);
                cursor++;
                if (field == 'K') {
                    bodyStarted = true;
                    break;
                }
            } else {
                // Body reached without an explicit K: — apply defaults.
                break;
            }
        }
        if (!bodyStarted && header.key == null) {
            header.key = KeySignature.cMajor();
        }

        // Body phase.
        AbcBodyParser body = new AbcBodyParser(header, fallbackIndex == 1);
        while (cursor < tuneLines.size()) {
            String line = tuneLines.get(cursor);
            cursor++;
            if (line == null || isBlank(line)) {
                continue;
            }
            if (isInfoField(line)) {
                char field = line.charAt(0);
                String value = line.substring(2);
                if (field == 'w') {
                    body.applyLyrics(value.trim());
                } else if (field == 'W') {
                    // Uppercase W: is the ABC "words after tune" field:
                    // free-form verse text that renders below the last
                    // system rather than aligning to individual notes.
                    // By convention a single leading space after the colon
                    // is presentational and stripped.
                    String w = value;
                    if (w.startsWith(" ")) {
                        w = w.substring(1);
                    }
                    body.addPostTuneText(w);
                } else if (field == 'K' || field == 'M' || field == 'L' || field == 'Q' || field == 'T') {
                    body.applyMidTuneField(field, value.trim());
                }
                // Other mid-tune info fields (V:, N:, ...) are ignored.
                continue;
            }
            body.parseLine(line);
        }
        body.finish();

        Part part = body.buildPart();
        if (part != null) {
            score.addPart(part);
        }
        // Score-level metadata is taken from the first tune's header. Later
        // tunes add creators/titles only when the score-level fields are
        // still unset, to avoid clobbering.
        if (score.build().workTitle().isEmpty() && header.title != null) {
            score.workTitle(header.title);
        }
        if (score.build().movementTitle().isEmpty() && header.subtitle != null) {
            score.movementTitle(header.subtitle);
        }
        if (header.composer != null && !score.hasCreatorRole("composer")) {
            Creator creator = Creator.of("composer", header.composer);
            if (creator != null) {
                score.addCreator(creator);
            }
        }
    }

    private static boolean isInfoField(String line) {
        if (line.length() < 2) {
            return false;
        }
        char c = line.charAt(0);
        if (line.charAt(1) != ':') {
            return false;
        }
        // ABC info-field letters are single ASCII letters (upper or lower case
        // for a small set: w, W, r, s, ...).
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private void applyHeaderField(TuneHeader header, char field, String value) {
        switch (field) {
            case 'X' -> {
                try {
                    header.referenceNumber = Integer.parseInt(value.trim());
                } catch (NumberFormatException ignored) {
                    // Keep fallback numbering.
                }
            }
            case 'T' -> {
                if (header.title == null) {
                    header.title = value;
                } else if (header.subtitle == null) {
                    // A second T: line is the tune's subtitle (an
                    // alternative title); rendered as its own line below
                    // the main title.
                    header.subtitle = value;
                } else {
                    header.subtitle = header.subtitle + " / " + value;
                }
            }
            case 'C' -> header.composer = value;
            case 'M' -> header.timeSignature = parseMeter(value);
            case 'L' -> header.unitLength = parseUnitLength(value);
            case 'Q' -> header.tempo = parseTempo(value);
            case 'K' -> {
                header.key = AbcKey.parse(value);
                header.clef = AbcClef.parse(value).orElse(header.clef);
            }
            default -> {
                // Ignore other headers (P, N, R, O, A, Z, S, B, D, F, G, H,
                // I, U, V, ...) for MVP.
            }
        }
    }

    static TimeSignature parseMeter(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.isEmpty() || v.equalsIgnoreCase("none")) {
            return null;
        }
        if (v.equals("C")) {
            return new TimeSignature(4, 4, TimeSignature.Symbol.COMMON);
        }
        if (v.equals("C|")) {
            return new TimeSignature(2, 2, TimeSignature.Symbol.CUT);
        }
        int slash = v.indexOf('/');
        if (slash > 0 && slash < v.length() - 1) {
            try {
                int beats = Integer.parseInt(v.substring(0, slash).trim());
                int beatType = Integer.parseInt(v.substring(slash + 1).trim());
                return new TimeSignature(beats, beatType);
            } catch (NumberFormatException e) {
                // fall through to null
            }
        }
        return null;
    }

    static Fraction parseUnitLength(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String v = value.trim();
        int slash = v.indexOf('/');
        if (slash < 0) {
            try {
                return Fraction.of(Integer.parseInt(v), 1);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        try {
            int num = slash == 0 ? 1 : Integer.parseInt(v.substring(0, slash).trim());
            int den = Integer.parseInt(v.substring(slash + 1).trim());
            return Fraction.of(num, den);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static DirectionType.Metronome parseTempo(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        // Q:120  or  Q:1/4=120  or  Q:"Allegro" 1/4=120 (only bpm is used).
        int eq = v.indexOf('=');
        String bpmPart = eq >= 0 ? v.substring(eq + 1).trim() : v;
        // Strip trailing non-digit characters (e.g. "120 bpm" -> "120").
        int end = 0;
        while (end < bpmPart.length() && Character.isDigit(bpmPart.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return null;
        }
        try {
            int bpm = Integer.parseInt(bpmPart.substring(0, end));
            return new DirectionType.Metronome(NoteType.QUARTER, false, bpm);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Shorthand chord-quality tokens (as written after the root letter in an
     * ABC guitar-chord string, e.g. {@code "Gm7"} -> {@code "m7"}) mapped to
     * the matching {@link HarmonyKind}. Mirrors common lead-sheet notation;
     * an unrecognised suffix falls back to {@link HarmonyKind#OTHER} with
     * the raw text kept as a {@link Harmony#textOverride()}.
     */
    private static final Map<String, HarmonyKind> CHORD_QUALITY_ALIASES = Map.ofEntries(
            Map.entry("", HarmonyKind.MAJOR),
            Map.entry("maj", HarmonyKind.MAJOR),
            Map.entry("m", HarmonyKind.MINOR),
            Map.entry("min", HarmonyKind.MINOR),
            Map.entry("-", HarmonyKind.MINOR),
            Map.entry("7", HarmonyKind.DOMINANT_SEVENTH),
            Map.entry("dom7", HarmonyKind.DOMINANT_SEVENTH),
            Map.entry("maj7", HarmonyKind.MAJOR_SEVENTH),
            Map.entry("m7", HarmonyKind.MINOR_SEVENTH),
            Map.entry("min7", HarmonyKind.MINOR_SEVENTH),
            Map.entry("dim", HarmonyKind.DIMINISHED),
            Map.entry("dim7", HarmonyKind.DIMINISHED_SEVENTH),
            Map.entry("aug", HarmonyKind.AUGMENTED),
            Map.entry("+", HarmonyKind.AUGMENTED),
            Map.entry("6", HarmonyKind.MAJOR_SIXTH),
            Map.entry("m6", HarmonyKind.MINOR_SIXTH),
            Map.entry("min6", HarmonyKind.MINOR_SIXTH),
            Map.entry("maj9", HarmonyKind.MAJOR_NINTH),
            Map.entry("m9", HarmonyKind.MINOR_NINTH),
            Map.entry("min9", HarmonyKind.MINOR_NINTH),
            Map.entry("9", HarmonyKind.DOMINANT_NINTH),
            Map.entry("sus4", HarmonyKind.SUSPENDED_FOURTH),
            Map.entry("sus", HarmonyKind.SUSPENDED_FOURTH),
            Map.entry("sus2", HarmonyKind.SUSPENDED_SECOND),
            Map.entry("5", HarmonyKind.POWER),
            Map.entry("m7b5", HarmonyKind.HALF_DIMINISHED),
            Map.entry("dim7b5", HarmonyKind.HALF_DIMINISHED));

    /**
     * Parse an ABC guitar-chord string (the content of a {@code "..."}
     * annotation) into a {@link Harmony}, or {@code null} if it doesn't look
     * like a chord symbol (e.g. free text like {@code "Fine"} or a
     * positioned annotation like {@code "^turn"}) - such strings are simply
     * dropped, matching pre-existing behaviour for non-chord annotations.
     */
    static Harmony parseChordSymbol(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        String bassText = null;
        int slash = s.indexOf('/');
        if (slash >= 0) {
            bassText = s.substring(slash + 1).trim();
            s = s.substring(0, slash).trim();
        }
        ChordRoot root = parseChordRoot(s);
        if (root == null) {
            return null;
        }
        Harmony.Bass bass = null;
        if (bassText != null && !bassText.isEmpty()) {
            ChordRoot b = parseChordRoot(bassText);
            if (b != null) {
                bass = new Harmony.Bass(b.step, b.alter);
            }
        }
        HarmonyKind kind = CHORD_QUALITY_ALIASES.get(root.suffix.toLowerCase(Locale.ROOT));
        String textOverride = null;
        if (kind == null) {
            kind = HarmonyKind.OTHER;
            textOverride = root.suffix;
        }
        return new Harmony(new Harmony.Root(root.step, root.alter), kind,
                Optional.ofNullable(bass), Optional.ofNullable(textOverride));
    }

    /** A parsed chord-symbol root or slash-bass letter: step + accidental + remaining suffix. */
    record ChordRoot(Step step, int alter, String suffix) {
    }

    private static ChordRoot parseChordRoot(String s) {
        if (s.isEmpty()) {
            return null;
        }
        char letter = s.charAt(0);
        if (letter < 'A' || letter > 'G') {
            return null;
        }
        Step step = Step.valueOf(String.valueOf(letter));
        int i = 1;
        int alter = 0;
        if (i < s.length() && (s.charAt(i) == '#' || s.charAt(i) == 'b')) {
            alter = s.charAt(i) == '#' ? 1 : -1;
            i++;
        }
        return new ChordRoot(step, alter, s.substring(i));
    }

    /** Header fields collected before the first body line. */
    static final class TuneHeader {
        int referenceNumber = 1;
        String title;
        String subtitle;
        String composer;
        TimeSignature timeSignature;
        Fraction unitLength;
        DirectionType.Metronome tempo;
        KeySignature key;
        Clef clef = Clef.treble();
    }

    /**
     * Fills in the ABC default unit-note-length when one wasn't given
     * explicitly: {@code 1/16} for compact time signatures (numerator/beat
     * ratio &lt; 0.75), {@code 1/8} otherwise.
     */
    static Fraction defaultUnitLength(TimeSignature ts) {
        if (ts == null) {
            return Fraction.of(1, 8);
        }
        double ratio = (double) ts.beats() / ts.beatType();
        if (ratio < 0.75) {
            return Fraction.of(1, 16);
        }
        return Fraction.of(1, 8);
    }


    /**
     * Rebuild a {@link Note} with a mutation applied to a fresh builder,
     * copying all state from the original. Used to "modify" immutable notes.
     */
    static Note rebuildNote(Note original, java.util.function.Consumer<Note.Builder> mutate) {
        Note.Builder b = Note.builder()
                .pitch(original.pitch())
                .duration(original.duration())
                .type(original.type())
                .dots(original.dots())
                .tieStart(original.tieStart())
                .tieStop(original.tieStop())
                .beams(new ArrayList<>(original.beams()))
                .lyrics(new ArrayList<>(original.lyrics()))
                .staff(original.staff())
                .articulations(new ArrayList<>(original.articulations()))
                .slurs(new ArrayList<>(original.slurs()))
                .tuplets(new ArrayList<>(original.tuplets()))
                .graceNotes(new ArrayList<>(original.graceNotes()));
        original.displayedAccidental().ifPresent(b::displayedAccidental);
        original.timeModification().ifPresent(b::timeModification);
        original.stemUp().ifPresent(b::stemUp);
        mutate.accept(b);
        return b.build();
    }
    /**
     * The dynamic or hairpin a decoration such as {@code !mf!} or
     * {@code !<(!} stands for, or {@code null} for any other decoration.
     */
    static DirectionType directionDecoration(String name) {
        DirectionType.WedgeType wedge = switch (name) {
            case "<(", "crescendo(" -> DirectionType.WedgeType.CRESCENDO;
            case ">(", "diminuendo(" -> DirectionType.WedgeType.DIMINUENDO;
            case "<)", "crescendo)", ">)", "diminuendo)" -> DirectionType.WedgeType.STOP;
            default -> null;
        };
        if (wedge != null) {
            return new DirectionType.Wedge(wedge, 1);
        }
        for (DynamicMark mark : DynamicMark.values()) {
            if (mark.name().toLowerCase(java.util.Locale.ROOT).equals(name)) {
                return new DirectionType.Dynamic(mark);
            }
        }
        return null;
    }

}
