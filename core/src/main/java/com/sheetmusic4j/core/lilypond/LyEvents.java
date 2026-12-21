package com.sheetmusic4j.core.lilypond;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Markup;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Mode;
import com.sheetmusic4j.core.lilypond.LilyPondParser.MusicFunction;
import static com.sheetmusic4j.core.lilypond.LyKeywords.FERMATA;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUP;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OFFSET;
import static com.sheetmusic4j.core.lilypond.LyKeywords.TWEAK;
import static com.sheetmusic4j.core.lilypond.LyKeywords.DYNAMICS;
import static com.sheetmusic4j.core.lilypond.LyKeywords.IGNORED_POST_EVENTS;

/** Reads notes, rests, chords, durations and the post-events hanging on them. Part of {@link LilyPondParser}, which it calls back into for nested music. */
final class LyEvents {

    private final LilyPondParser p;
    private final LyScanner s;

    LyEvents(LilyPondParser p) {
        this.p = p;
        this.s = p.s;
    }

    LyMusic parseNoteOrRest(Mode mode) {
        int save = s.pos;
        String word = s.readNoteWord();
        if (word.isEmpty()) {
            return p.skipChar();
        }
        // `name = value` inside music is an assignment (rare, but legal).
        int afterWord = s.pos;
        s.skipWhitespace();
        if (s.peek() == '=' && s.peek(1) != '=' && !word.equals("r") && !word.equals("s")) {
            LilyPondPitch.StepAlter asPitch = LilyPondPitch.lookup(word, p.language);
            if (asPitch == null || peekAssignmentValue()) {
                s.pos++;
                p.parseAssignment(word);
                return new LyMusic.Empty();
            }
        }
        s.pos = afterWord;
        switch (word) {
            case "r" -> {
                return parseEvent(LyMusic.Event.Kind.REST, List.of());
            }
            case "R" -> {
                return parseEvent(LyMusic.Event.Kind.MEASURE_REST, List.of());
            }
            case "s" -> {
                return parseEvent(LyMusic.Event.Kind.SKIP, List.of());
            }
            case "q" -> {
                return parseEvent(LyMusic.Event.Kind.REPEAT_CHORD, List.of());
            }
            default -> {
                // Other values need no handling.
            }
        }
        LilyPondPitch.StepAlter sa = mode == Mode.DRUMS ? drumPitch(word) : LilyPondPitch.lookup(word, p.language);
        if (sa == null) {
            // Not a note name: a stray word (e.g. `\tempo Largo` arguments).
            s.pos = save + word.length();
            return new LyMusic.Empty();
        }
        LyMusic.EventPitch pitch = parsePitchSuffix(sa, mode == Mode.DRUMS);
        return parseEvent(LyMusic.Event.Kind.NOTE, List.of(pitch));
    }

    private boolean peekAssignmentValue() {
        int save = s.pos;
        s.pos++;
        s.skipWhitespace();
        char c = s.peek();
        s.pos = save;
        return c == '{' || c == '\\' || c == '"' || c == '#';
    }

    /** Octave marks, accidental marks and octave check after a note name. */
    private LyMusic.EventPitch parsePitchSuffix(LilyPondPitch.StepAlter sa, boolean absolute) {
        int marks = (absolute ? 1 : 0) + readOctaveMarks();
        boolean forced = false;
        while (!s.atEnd() && (s.peek() == '!' || s.peek() == '?')) {
            forced = true;
            s.pos++;
        }
        return new LyMusic.EventPitch(new LyMusic.RawPitch(sa.step(), sa.alter(), marks), readOctaveCheck(), forced,
                false);
    }

    /** Reads ' (up) and , (down) marks; returns the net octave shift. */
    private int readOctaveMarks() {
        int marks = 0;
        while (!s.atEnd() && (s.peek() == '\'' || s.peek() == ',')) {
            marks += s.peek() == '\'' ? 1 : -1;
            s.pos++;
        }
        return marks;
    }

    /** An octave check ({@code c'=''}) or null; a lone {@code =} that is no check is left unread. */
    private Integer readOctaveCheck() {
        if (s.peek() != '=' || s.peek(1) == '=') {
            return null;
        }
        int save = s.pos;
        s.pos++;
        int start = s.pos;
        int checkMarks = readOctaveMarks();
        if (s.pos > start || Character.isDigit(s.peek()) || Character.isWhitespace(s.peek())) {
            return checkMarks;
        }
        s.pos = save;
        return null;
    }

    /** Duration, tremolo and post-events following an event's pitch(es). */
    LyMusic parseEvent(LyMusic.Event.Kind kind, List<LyMusic.EventPitch> pitches) {
        Duration duration = parseDuration();
        if (duration == null) {
            duration = new Duration(p.defaultType, p.defaultDots, p.defaultType.quarters(p.defaultDots));
        }
        skipTremolo();
        List<LyMusic.Post> post = parsePostEvents();
        if (post.stream().anyMatch(item -> item instanceof LyMusic.PitchedRest)) {
            kind = LyMusic.Event.Kind.REST;
        }
        return new LyMusic.Event(kind, pitches, duration.type(), duration.dots(), duration.length(), post);
    }

    LyMusic parseChord() {
        s.pos++; // '<'
        List<LyMusic.EventPitch> pitches = new ArrayList<>();
        s.skipWhitespace();
        while (!s.atEnd() && s.peek() != '>') {
            readChordItem(pitches);
            s.skipWhitespace();
        }
        if (!s.atEnd()) {
            s.pos++; // '>'
        }
        if (pitches.isEmpty()) {
            Duration d = parseDuration();
            skipTremolo();
            parsePostEvents();
            return d == null ? new LyMusic.Empty() : new LyMusic.Event(LyMusic.Event.Kind.SKIP, List.of(),
                    d.type(), d.dots(), d.length(), List.of());
        }
        return parseEvent(LyMusic.Event.Kind.NOTE, pitches);
    }

    /** A pitch of a chord with its marks; commands, Scheme and strings inside the chord are read past. */
    private void readChordItem(List<LyMusic.EventPitch> pitches) {
        char c = s.peek();
        if (Character.isLetter(c)) {
            LilyPondPitch.StepAlter sa = LilyPondPitch.lookup(s.readNoteWord(), p.language);
            if (sa != null) {
                LyMusic.EventPitch pitch = parsePitchSuffix(sa, false);
                boolean tie = parsePostEvents().stream().anyMatch(LyMusic.Tie.class::isInstance);
                pitches.add(tie ? new LyMusic.EventPitch(pitch.pitch(), pitch.octaveCheck(),
                        pitch.forcedAccidental(), true) : pitch);
            }
        } else if (c == '\\') {
            p.commandReader.skipCommandArguments(s.readCommandName());
        } else if (c == '#' || c == '$') {
            s.skipScheme();
        } else if (c == '"') {
            s.readString();
        } else {
            s.pos++;
        }
    }

    private void skipTremolo() {
        if (s.peek() == ':') {
            s.pos++;
            while (!s.atEnd() && Character.isDigit(s.peek())) {
                s.pos++;
            }
        }
    }

    /** A written duration: its display type and dots, and its length in quarters. */
    record Duration(NoteType type, int dots, Fraction length) {
    }

    /**
     * Parse a duration ({@code 4.}, {@code \breve}, {@code 1*3/4}) if one
     * starts here, making it the new default duration.
     */
    Duration parseDuration() {
        NoteType type = null;
        if (Character.isDigit(s.peek())) {
            int start = s.pos;
            while (!s.atEnd() && Character.isDigit(s.peek())) {
                s.pos++;
            }
            type = LilyPondDuration.typeForNumber(Integer.parseInt(s.src.substring(start, Math.min(s.pos, start + 4))));
        } else if (s.peek() == '\\') {
            String name = s.peekCommandName();
            type = switch (name) {
                case "breve" -> NoteType.BREVE;
                case "longa" -> NoteType.LONG;
                case "maxima" -> NoteType.MAXIMA;
                default -> null;
            };
            if (type != null) {
                s.readCommandName();
            }
        }
        if (type == null) {
            return null;
        }
        int dots = 0;
        while (s.peek() == '.') {
            dots++;
            s.pos++;
        }
        p.defaultType = type;
        p.defaultDots = dots;
        Fraction length = type.quarters(dots);
        while (true) {
            // Multipliers may be spaced out: `16 * 1/8`.
            int save = s.pos;
            s.skipWhitespace();
            if (s.peek() != '*') {
                s.pos = save;
                break;
            }
            s.pos++;
            s.skipWhitespace();
            long num = s.readInt(1);
            long den = 1;
            if (s.peek() == '/') {
                s.pos++;
                den = Math.max(1, s.readInt(1));
            }
            length = length.times(Fraction.of(num, den));
        }
        return new Duration(type, dots, length);
    }

    /** Post-events after an event: ties, slurs, beams, articulations, dynamics, texts. */
    private List<LyMusic.Post> parsePostEvents() {
        List<LyMusic.Post> out = new ArrayList<>();
        boolean more = true;
        while (more) {
            int save = s.pos;
            s.skipWhitespace();
            more = !s.atEnd() && readPostEvent(out);
            if (!more) {
                s.pos = save;
            }
        }
        return out;
    }

    /** Reads the post-event starting here onto {@code out}; false when none does. */
    private boolean readPostEvent(List<LyMusic.Post> out) {
        char c = s.peek();
        switch (c) {
            case '~' -> {
                s.pos++;
                out.add(new LyMusic.Tie());
            }
            case '(', ')' -> {
                s.pos++;
                out.add(new LyMusic.Slur(c == '(', false));
            }
            case '[', ']' -> {
                s.pos++;
                out.add(new LyMusic.Beam(c == '['));
            }
            case ':' -> skipTremolo();
            case '-', '^', '_' -> {
                s.pos++;
                LyMusic.Post post = parseDirectionalPost(placementOf(c));
                if (post != null) {
                    out.add(post);
                }
            }
            case '\\' -> {
                return readCommandPostEvent(out);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private static Placement placementOf(char direction) {
        return switch (direction) {
            case '^' -> Placement.ABOVE;
            case '_' -> Placement.BELOW;
            default -> Placement.DEFAULT;
        };
    }

    /** A post-event written as a backslash command: hairpins, phrasing slurs, named articulations. */
    private boolean readCommandPostEvent(List<LyMusic.Post> out) {
        char next = s.peek(1);
        if (next == '<' || next == '>' || next == '!') {
            s.pos += 2;
            out.add(new LyMusic.Hairpin(hairpinType(next)));
            return true;
        }
        if (next == '(' || next == ')') {
            s.pos += 2;
            out.add(new LyMusic.Slur(next == '(', true));
            return true;
        }
        String name = s.peekCommandName();
        if (name.equals(TWEAK) || name.equals(OFFSET)) {
            s.readCommandName();
            p.commandReader.skipCommandArguments(name);
        } else if (p.variables.get(name) instanceof MusicFunction function && function.event()) {
            s.readCommandName();
            p.skipFunctionArguments(function);
        } else if (name.equals("rest")) {
            s.readCommandName();
            out.add(new LyMusic.PitchedRest());
        } else if (isPostEventCommand(name)) {
            s.readCommandName();
            LyMusic.Post post = postEventFor(name, Placement.DEFAULT);
            if (post != null) {
                out.add(post);
            }
        } else {
            return false;
        }
        return true;
    }

    private static DirectionType.WedgeType hairpinType(char mark) {
        return switch (mark) {
            case '<' -> DirectionType.WedgeType.CRESCENDO;
            case '>' -> DirectionType.WedgeType.DIMINUENDO;
            default -> DirectionType.WedgeType.STOP;
        };
    }

    /** After {@code -}, {@code ^} or {@code _}: the post-event it introduces. */
    private LyMusic.Post parseDirectionalPost(Placement placement) {
        char c = s.peek();
        Articulation articulation = ARTICULATION_MARKS.get(c);
        if (articulation != null) {
            s.pos++;
            return new LyMusic.Artic(articulation);
        }
        switch (c) {
            case '_', '+' -> {
                s.pos++;
                return null;
            }
            case '~' -> {
                s.pos++;
                return new LyMusic.Tie();
            }
            case '(', ')' -> {
                s.pos++;
                return new LyMusic.Slur(c == '(', false);
            }
            case '"' -> {
                return new LyMusic.Text(s.readString(), placement, false, false);
            }
            case '#', '$' -> {
                return schemeText(placement);
            }
            case '\\' -> {
                return parseDirectionalCommand(placement);
            }
            default -> {
                if (Character.isDigit(c)) {
                    // A finger number: read and dropped.
                    while (!s.atEnd() && Character.isDigit(s.peek())) {
                        s.pos++;
                    }
                }
                return null;
            }
        }
    }

    /** The marks written right after {@code -}, {@code ^} or {@code _} that are articulations. */
    private static final Map<Character, Articulation> ARTICULATION_MARKS = Map.of(
            '.', Articulation.STACCATO,
            '!', Articulation.STACCATISSIMO,
            '>', Articulation.ACCENT,
            '^', Articulation.MARCATO,
            '-', Articulation.TENUTO);

    /** A Scheme string such as {@code #"text"} becomes text; any other Scheme value is dropped. */
    private LyMusic.Post schemeText(Placement placement) {
        int start = s.pos;
        s.skipScheme();
        String scheme = s.src.substring(start, s.pos);
        if (scheme.startsWith("#\"") && scheme.endsWith("\"")) {
            return new LyMusic.Text(scheme.substring(2, scheme.length() - 1), placement, false, false);
        }
        return null;
    }

    /** A backslash command after {@code -}, {@code ^} or {@code _}: hairpin, markup, tweak, or a named mark. */
    private LyMusic.Post parseDirectionalCommand(Placement placement) {
        char next = s.peek(1);
        if (next == '<' || next == '>' || next == '!') {
            s.pos += 2;
            return new LyMusic.Hairpin(hairpinType(next));
        }
        if (next == '(' || next == ')') {
            s.pos += 2;
            return new LyMusic.Slur(next == '(', true);
        }
        String name = s.readCommandName();
        if (name.equals(MARKUP)) {
            return text(p.markupReader.parseMarkupArgument(), placement);
        }
        if (name.equals(TWEAK) || name.equals(OFFSET)) {
            p.commandReader.skipCommandArguments(name);
            s.skipWhitespace();
            if (s.peek() == '-' || s.peek() == '^' || s.peek() == '_') {
                s.pos++;
            }
            return parseDirectionalPost(placement);
        }
        if (p.variables.get(name) instanceof Markup markup) {
            return text(markup, placement);
        }
        return postEventFor(name, placement);
    }

    private static LyMusic.Text text(Markup markup, Placement placement) {
        return new LyMusic.Text(markup.text(), placement, markup.bold(), markup.italic());
    }

    private static boolean isPostEventCommand(String name) {
        return DYNAMICS.contains(name) || IGNORED_POST_EVENTS.contains(name) || switch (name) {
            case "staccato", "staccatissimo", "accent", "marcato", "tenuto", FERMATA, "upbow", "downbow", "arpeggio", "trill",
                 "cresc", "crescTextCresc", "decresc", "dim", "cr", "decr", "enddecr", "endcresc", "crescHairpin",
                 "dimHairpin", "fermataMarkup" -> true;
            default -> false;
        };
    }

    private static LyMusic.Post postEventFor(String name, Placement placement) {
        if (DYNAMICS.contains(name)) {
            return new LyMusic.Dynamic(name);
        }
        return switch (name) {
            case "staccato" -> new LyMusic.Artic(Articulation.STACCATO);
            case "staccatissimo" -> new LyMusic.Artic(Articulation.STACCATISSIMO);
            case "accent" -> new LyMusic.Artic(Articulation.ACCENT);
            case "marcato" -> new LyMusic.Artic(Articulation.MARCATO);
            case "tenuto" -> new LyMusic.Artic(Articulation.TENUTO);
            case FERMATA -> new LyMusic.Artic(Articulation.FERMATA);
            case "upbow" -> new LyMusic.Artic(Articulation.UP_BOW);
            case "downbow" -> new LyMusic.Artic(Articulation.DOWN_BOW);
            case "arpeggio" -> new LyMusic.Artic(Articulation.ROLL);
            case "trill" -> new LyMusic.Text("tr", placement == Placement.DEFAULT ? Placement.ABOVE : placement,
                    true, true);
            case "cresc", "cr", "crescHairpin", "crescTextCresc" ->
                    new LyMusic.Hairpin(DirectionType.WedgeType.CRESCENDO);
            case "decresc", "dim", "decr", "dimHairpin" -> new LyMusic.Hairpin(DirectionType.WedgeType.DIMINUENDO);
            case "enddecr", "endcresc" -> new LyMusic.Hairpin(DirectionType.WedgeType.STOP);
            default -> null;
        };
    }

    LyMusic parseChordModeEvent() {
        String word = s.readNoteWord();
        if (word.equals("r") || word.equals("s") || word.equals("R")) {
            Fraction length = lengthOrDefault(parseDuration());
            parsePostEvents();
            return new LyMusic.ChordSymbol(null, length);
        }
        LilyPondPitch.StepAlter root = LilyPondPitch.lookup(word, p.language);
        if (root == null) {
            return new LyMusic.Empty();
        }
        readOctaveMarks();
        Fraction length = lengthOrDefault(parseDuration());
        String quality = readChordQuality();
        Harmony.Bass bass = readChordBass();
        parsePostEvents();
        HarmonyKind kind = CHORD_QUALITIES.get(quality.toLowerCase(Locale.ROOT));
        Optional<String> text = kind == null ? Optional.of(quality) : Optional.empty();
        return new LyMusic.ChordSymbol(new Harmony(new Harmony.Root(root.step(), root.alter()),
                kind == null ? HarmonyKind.OTHER : kind, Optional.ofNullable(bass), text), length);
    }

    private Fraction lengthOrDefault(Duration d) {
        return d == null ? p.defaultType.quarters(p.defaultDots) : d.length();
    }

    /** The modifiers after a colon, such as {@code m7}; empty without one. */
    private String readChordQuality() {
        if (s.peek() != ':') {
            return "";
        }
        s.pos++;
        int start = s.pos;
        while (!s.atEnd() && !Character.isWhitespace(s.peek()) && "/}\\~|".indexOf(s.peek()) < 0) {
            s.pos++;
        }
        return s.src.substring(start, s.pos);
    }

    /** The first slash bass of a chord name; further ones are read and dropped. */
    private Harmony.Bass readChordBass() {
        Harmony.Bass bass = null;
        while (s.peek() == '/') {
            s.pos++;
            if (s.peek() == '+') {
                s.pos++;
            }
            LilyPondPitch.StepAlter b = LilyPondPitch.lookup(s.readNoteWord(), p.language);
            if (b != null && bass == null) {
                bass = new Harmony.Bass(b.step(), b.alter());
            }
            readOctaveMarks();
        }
        return bass;
    }

    /** Chord-mode modifiers ({@code c1:m7}) mapped to a {@link HarmonyKind}. */
    private static final Map<String, HarmonyKind> CHORD_QUALITIES = Map.ofEntries(
            Map.entry("", HarmonyKind.MAJOR),
            Map.entry("maj", HarmonyKind.MAJOR),
            Map.entry("5", HarmonyKind.MAJOR),
            Map.entry("m", HarmonyKind.MINOR),
            Map.entry("min", HarmonyKind.MINOR),
            Map.entry("m5", HarmonyKind.MINOR),
            Map.entry("7", HarmonyKind.DOMINANT_SEVENTH),
            Map.entry("maj7", HarmonyKind.MAJOR_SEVENTH),
            Map.entry("m7", HarmonyKind.MINOR_SEVENTH),
            Map.entry("min7", HarmonyKind.MINOR_SEVENTH),
            Map.entry("m7.5-", HarmonyKind.HALF_DIMINISHED),
            Map.entry("dim", HarmonyKind.DIMINISHED),
            Map.entry("dim7", HarmonyKind.DIMINISHED_SEVENTH),
            Map.entry("aug", HarmonyKind.AUGMENTED),
            Map.entry("6", HarmonyKind.MAJOR_SIXTH),
            Map.entry("m6", HarmonyKind.MINOR_SIXTH),
            Map.entry("maj9", HarmonyKind.MAJOR_NINTH),
            Map.entry("m9", HarmonyKind.MINOR_NINTH),
            Map.entry("9", HarmonyKind.DOMINANT_NINTH),
            Map.entry("sus4", HarmonyKind.SUSPENDED_FOURTH),
            Map.entry("sus", HarmonyKind.SUSPENDED_FOURTH),
            Map.entry("sus2", HarmonyKind.SUSPENDED_SECOND),
            Map.entry("1.5", HarmonyKind.POWER));

    /** Drum-mode note names mapped to the staff position LilyPond prints them at. */
    private static LilyPondPitch.StepAlter drumPitch(String word) {
        return switch (word) {
            case "bd", "bassdrum", "bda", "acousticbassdrum" -> new LilyPondPitch.StepAlter(Step.F, 0);
            case "hh", "hihat", "hhc", "closedhihat", "hho", "openhihat", "hhp", "pedalhihat", "hhho",
                 "halfopenhihat", "cymc", "crashcymbal", "cymr", "ridecymbal", "cymca", "cymra", "cymch",
                 "chinesecymbal", "cyms", "splashcymbal", "rb", "ridebell" -> new LilyPondPitch.StepAlter(Step.G, 0);
            case "tomh", "hightom", "tommh", "highmidtom" -> new LilyPondPitch.StepAlter(Step.E, 0);
            case "tomml", "lowmidtom" -> new LilyPondPitch.StepAlter(Step.D, 0);
            case "toml", "lowtom", "tomfh", "highfloortom" -> new LilyPondPitch.StepAlter(Step.A, 0);
            case "tomfl", "lowfloortom" -> new LilyPondPitch.StepAlter(Step.G, 0);
            default -> new LilyPondPitch.StepAlter(Step.C, 0);
        };
    }
}
