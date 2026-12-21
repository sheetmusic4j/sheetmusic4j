package com.sheetmusic4j.core.lilypond;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Markup;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Mode;
import com.sheetmusic4j.core.lilypond.LilyPondParser.MusicFunction;
import com.sheetmusic4j.core.lilypond.LyEvents.Duration;
import static com.sheetmusic4j.core.lilypond.LyKeywords.BENDAFTER;
import static com.sheetmusic4j.core.lilypond.LyKeywords.LYRICMODE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.LYRICS;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUP;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUPLIST;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OFFSET;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OVERRIDE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.REVERT;
import static com.sheetmusic4j.core.lilypond.LyKeywords.STEM_DIRECTION;
import static com.sheetmusic4j.core.lilypond.LyKeywords.TWEAK;
import static com.sheetmusic4j.core.lilypond.LyKeywords.UNSET;
import static com.sheetmusic4j.core.lilypond.LyKeywords.NO_ARGUMENT_COMMANDS;

/** Reads the backslash commands: music wrappers, notation changes, property settings and the rest. Part of {@link LilyPondParser}, which it calls back into for nested music. */
final class LyCommands {

    private final LilyPondParser p;
    private final LyScanner s;

    LyCommands(LilyPondParser p) {
        this.p = p;
        this.s = p.s;
    }

    LyMusic parseCommand(Mode mode) {
        String name = s.readCommandName();
        if (name.isEmpty()) {
            s.pos++;
            return new LyMusic.Empty();
        }
        Object variable = p.variables.get(name);
        if (variable instanceof LyMusic music) {
            return music;
        }
        if (variable instanceof MusicFunction function) {
            // Skip its non-music arguments; music arguments follow as usual.
            p.skipFunctionArguments(function);
            return new LyMusic.Empty();
        }
        if (variable != null) {
            return new LyMusic.Empty();
        }
        switch (name) {
            case "relative" -> {
                LyMusic.RawPitch reference = parseOptionalPitch();
                LyMusic body = p.parseMusic(mode);
                return body == null ? new LyMusic.Empty() : new LyMusic.Relative(reference, body);
            }
            case "fixed" -> {
                LyMusic.RawPitch reference = parseOptionalPitch();
                LyMusic body = p.parseMusic(mode);
                return body == null ? new LyMusic.Empty() : new LyMusic.Fixed(reference, body);
            }
            case "absolute" -> {
                LyMusic body = p.parseMusic(mode);
                return body == null ? new LyMusic.Empty() : new LyMusic.Fixed(null, body);
            }
            case "transpose" -> {
                LyMusic.RawPitch from = parseOptionalPitch();
                LyMusic.RawPitch to = parseOptionalPitch();
                LyMusic body = p.parseMusic(mode);
                if (body == null) {
                    return new LyMusic.Empty();
                }
                return from == null || to == null ? body : new LyMusic.Transpose(from, to, body);
            }
            case "tuplet" -> {
                int[] ratio = parseFractionArgument();
                s.skipWhitespace();
                Fraction span = null;
                if (Character.isDigit(s.peek())) {
                    NoteType savedType = p.defaultType;
                    int savedDots = p.defaultDots;
                    Duration d = p.eventReader.parseDuration();
                    p.defaultType = savedType;
                    p.defaultDots = savedDots;
                    span = d == null ? null : d.length();
                }
                LyMusic body = p.parseMusic(mode);
                if (body == null || ratio == null) {
                    return body == null ? new LyMusic.Empty() : body;
                }
                return new LyMusic.Tuplet(ratio[0], ratio[1], span, body);
            }
            case "times" -> {
                int[] ratio = parseFractionArgument();
                LyMusic body = p.parseMusic(mode);
                if (body == null || ratio == null) {
                    return body == null ? new LyMusic.Empty() : body;
                }
                return new LyMusic.Tuplet(ratio[1], ratio[0], null, body);
            }
            case "scaleDurations" -> {
                int[] ratio = parseFractionArgument();
                LyMusic body = p.parseMusic(mode);
                if (body == null || ratio == null) {
                    return body == null ? new LyMusic.Empty() : body;
                }
                return new LyMusic.Scale(Fraction.of(ratio[0], ratio[1]), body);
            }
            case "repeat" -> {
                s.skipWhitespace();
                String type = s.readIdentifier();
                s.skipWhitespace();
                int count = (int) Math.max(1, s.readInt(2));
                LyMusic body = p.parseMusic(mode);
                if (body == null) {
                    return new LyMusic.Empty();
                }
                List<LyMusic> alternatives = new ArrayList<>();
                int save = s.pos;
                s.skipWhitespace();
                if (s.peek() == '\\' && s.peekCommandName().equals("alternative")) {
                    s.readCommandName();
                    s.skipWhitespace();
                    if (s.peek() == '{') {
                        s.pos++;
                        while (true) {
                            s.skipWhitespace();
                            if (s.atEnd()) {
                                break;
                            }
                            if (s.peek() == '}') {
                                s.pos++;
                                break;
                            }
                            int before = s.pos;
                            LyMusic alt = p.parseMusic(mode);
                            if (alt != null && !(alt instanceof LyMusic.Empty)) {
                                alternatives.add(alt);
                            }
                            if (s.pos == before) {
                                s.pos++;
                            }
                        }
                    }
                } else {
                    s.pos = save;
                }
                return new LyMusic.Repeat(type, count, body, alternatives);
            }
            case "alternative", "volta" -> {
                if (name.equals("volta")) {
                    s.skipWhitespace();
                    s.readNumberToken();
                }
                LyMusic body = p.parseMusic(mode);
                return body == null ? new LyMusic.Empty() : body;
            }
            case "grace", "acciaccatura", "appoggiatura", "slashedGrace" -> {
                LyMusic body = p.parseMusic(mode);
                return body == null ? new LyMusic.Empty() : new LyMusic.Grace(body);
            }
            case "afterGrace" -> {
                s.skipWhitespace();
                if (Character.isDigit(s.peek())) {
                    parseFractionArgument();
                }
                LyMusic main = p.parseMusic(mode);
                LyMusic grace = p.parseMusic(mode);
                if (main == null) {
                    return new LyMusic.Empty();
                }
                return grace == null ? main : new LyMusic.Seq(List.of(main, new LyMusic.Grace(grace)));
            }
            case "new", "context" -> {
                return parseContext(name.equals("new"), mode);
            }
            case "lyricsto" -> {
                s.skipWhitespace();
                String voice = s.peek() == '"' ? s.readString() : s.readIdentifier();
                return new LyMusic.LyricsTo(voice, p.lyricReader.parseLyricsArgument());
            }
            case "addlyrics" -> {
                return p.lyricReader.parseLyricsArgument();
            }
            case LYRICMODE, LYRICS -> {
                return p.lyricReader.parseLyricsArgument();
            }
            case "chordmode" -> {
                LyMusic body = p.parseMusic(Mode.CHORDS);
                return body == null ? new LyMusic.Empty() : body;
            }
            case "chords" -> {
                LyMusic body = p.parseMusic(Mode.CHORDS);
                return body == null ? new LyMusic.Empty()
                        : new LyMusic.Context("ChordNames", null, true, Map.of(), body);
            }
            case "drummode", "drums" -> {
                LyMusic body = p.parseMusic(Mode.DRUMS);
                if (body == null) {
                    return new LyMusic.Empty();
                }
                return name.equals("drums") ? new LyMusic.Context("DrumStaff", null, true, Map.of(), body) : body;
            }
            case "figuremode", "figures", "notemode" -> {
                if (name.equals("notemode")) {
                    LyMusic body = p.parseMusic(Mode.NOTES);
                    return body == null ? new LyMusic.Empty() : body;
                }
                s.skipWhitespace();
                if (s.peek() == '{') {
                    s.skipBalancedBlock();
                }
                return new LyMusic.Empty();
            }
            case MARKUP, MARKUPLIST -> {
                p.markupReader.parseMarkupArgument();
                return new LyMusic.Empty();
            }
            case "time" -> {
                s.skipWhitespace();
                // Optional beat structure: `\time 2,2,3 7/8`.
                int save = s.pos;
                while (Character.isDigit(s.peek()) || s.peek() == ',') {
                    s.pos++;
                }
                if (!Character.isWhitespace(s.peek())) {
                    s.pos = save;
                }
                s.skipWhitespace();
                int[] f = parseFractionArgument();
                return f == null ? new LyMusic.Empty() : new LyMusic.TimeSig(f[0], f[1]);
            }
            case "key" -> {
                LyMusic.RawPitch tonic = parseOptionalPitch();
                s.skipWhitespace();
                String keyMode = "major";
                if (s.peek() == '\\') {
                    keyMode = s.readCommandName();
                } else if (s.peek() == '#') {
                    s.skipScheme();
                }
                return tonic == null ? new LyMusic.Empty() : new LyMusic.KeySig(tonic, keyMode);
            }
            case "clef" -> {
                s.skipWhitespace();
                String clef = s.peek() == '"' ? s.readString() : s.readWordToken();
                return new LyMusic.ClefChange(clef);
            }
            case "bar" -> {
                s.skipWhitespace();
                return s.peek() == '"' ? new LyMusic.BarLine(s.readString()) : new LyMusic.Empty();
            }
            case "partial" -> {
                s.skipWhitespace();
                NoteType savedType = p.defaultType;
                int savedDots = p.defaultDots;
                Duration d = p.eventReader.parseDuration();
                p.defaultType = savedType;
                p.defaultDots = savedDots;
                return d == null ? new LyMusic.Empty() : new LyMusic.Partial(d.length());
            }
            case "tempo" -> {
                return parseTempo();
            }
            case "mark" -> {
                s.skipWhitespace();
                if (s.peek() == '\\') {
                    String arg = s.peekCommandName();
                    if (arg.equals("default")) {
                        s.readCommandName();
                        return new LyMusic.Mark(null);
                    }
                    if (arg.equals(MARKUP)) {
                        s.readCommandName();
                        return new LyMusic.Mark(p.markupReader.parseMarkupArgument().text());
                    }
                    s.readCommandName();
                    return p.variables.get(arg) instanceof Markup m ? new LyMusic.Mark(m.text()) : new LyMusic.Empty();
                }
                if (s.peek() == '"') {
                    return new LyMusic.Mark(s.readString());
                }
                if (s.peek() == '#') {
                    String scheme = s.skipSchemeAndReturn().trim();
                    String digits = scheme.replaceAll("[^0-9]", "");
                    if (!digits.isEmpty()) {
                        int n = Integer.parseInt(digits);
                        return new LyMusic.Mark(String.valueOf((char) ('A' + Math.max(0, n - 1) % 26)));
                    }
                }
                return new LyMusic.Empty();
            }
            case "textMark", "textEndMark", "sectionLabel" -> {
                Markup m = p.markupReader.parseMarkupArgument();
                return m.text().isBlank() ? new LyMusic.Empty() : new LyMusic.TextMark(m.text());
            }
            case "set", OVERRIDE, UNSET, REVERT -> {
                return parsePropertyCommand(name);
            }
            case "once", "temporary", "undo", "single" -> {
                return new LyMusic.Empty();
            }
            case "hide", "omit" -> {
                s.skipWhitespace();
                if (s.peek() == '#') {
                    s.skipScheme();
                    return new LyMusic.Empty();
                }
                String path = s.readPropertyPath();
                int dot = path.lastIndexOf('.');
                return new LyMusic.SetProperty(dot >= 0 ? path.substring(0, dot) : null,
                        "hide." + path.substring(dot + 1), "##t");
            }
            case TWEAK, OFFSET, "accidentalStyle", "transposition", "instrumentSwitch",
                 "ottava", "label", BENDAFTER, "footnote", "parenthesize", "shape", "unfolded",
                 "keepWithTag_", "displayLilyMusic", "void", "harmonicByFret", "harmonicByRatio" -> {
                skipCommandArguments(name);
                return new LyMusic.Empty();
            }
            case "keepWithTag", "removeWithTag", "tag", "pushToTag", "appendToTag" -> {
                Set<String> tags = parseTagList();
                LyMusic body = p.parseMusic(mode);
                if (body == null) {
                    return new LyMusic.Empty();
                }
                return switch (name) {
                    case "keepWithTag" -> new LyMusic.TagFilter(tags, true, body);
                    case "removeWithTag" -> new LyMusic.TagFilter(tags, false, body);
                    case "tag" -> new LyMusic.Tagged(tags, body);
                    default -> new LyMusic.Empty();
                };
            }
            case "crossStaff", "unfoldRepeats", "compressMMRests", "compressEmptyMeasures", "autoChange",
                 "articulate", "removeUnfolded", "inherit-acceptability", "mark_", "magnifyMusic",
                 "partCombineApart", "partCombineChords" -> {
                if (name.equals("magnifyMusic")) {
                    s.skipWhitespace();
                    if (s.peek() == '#') {
                        s.skipScheme();
                    }
                }
                LyMusic body = p.parseMusic(mode);
                return body == null ? new LyMusic.Empty() : body;
            }
            case "partCombine", "partcombine", "partCombineUp", "partCombineDown" -> {
                LyMusic first = p.parseMusic(mode);
                LyMusic second = p.parseMusic(mode);
                if (first == null || second == null) {
                    return first != null ? first : second != null ? second : new LyMusic.Empty();
                }
                return new LyMusic.PartCombine(first, second);
            }
            case "skip" -> {
                s.skipWhitespace();
                Duration d = p.eventReader.parseDuration();
                if (d == null) {
                    LyMusic body = p.parseMusic(mode);
                    return body == null ? new LyMusic.Empty() : new LyMusic.Seq(List.of(
                            new LyMusic.HideNotes(true), body, new LyMusic.HideNotes(false)));
                }
                return new LyMusic.Event(LyMusic.Event.Kind.SKIP, List.of(), d.type(), d.dots(), d.length(), List.of());
            }
            case "breve", "longa", "maxima" -> {
                s.pos -= name.length() + 1;
                return p.eventReader.parseEvent(LyMusic.Event.Kind.REPEAT_NOTE, List.of());
            }
            case "voiceOne" -> {
                return new LyMusic.VoiceStyle(1);
            }
            case "voiceTwo" -> {
                return new LyMusic.VoiceStyle(2);
            }
            case "voiceThree" -> {
                return new LyMusic.VoiceStyle(3);
            }
            case "voiceFour" -> {
                return new LyMusic.VoiceStyle(4);
            }
            case "oneVoice" -> {
                return new LyMusic.VoiceStyle(0);
            }
            case "stemUp" -> {
                return new LyMusic.StemDirection(true);
            }
            case "stemDown" -> {
                return new LyMusic.StemDirection(false);
            }
            case "stemNeutral" -> {
                return new LyMusic.StemDirection(null);
            }
            case "change" -> {
                s.skipWhitespace();
                s.readIdentifier();
                s.skipWhitespace();
                if (s.peek() == '=') {
                    s.pos++;
                    s.skipWhitespace();
                }
                String staff = s.peek() == '"' ? s.readString() : s.readIdentifier();
                return new LyMusic.ChangeStaff(staff);
            }
            case "cadenzaOn" -> {
                return new LyMusic.Cadenza(true);
            }
            case "cadenzaOff" -> {
                return new LyMusic.Cadenza(false);
            }
            case "break", "pageBreak" -> {
                return new LyMusic.Break();
            }
            case "numericTimeSignature" -> {
                return new LyMusic.NumericTime();
            }
            case "autoBeamOff" -> {
                return new LyMusic.AutoBeam(false);
            }
            case "autoBeamOn" -> {
                return new LyMusic.AutoBeam(true);
            }
            case "hideNotes" -> {
                return new LyMusic.HideNotes(true);
            }
            case "unHideNotes" -> {
                return new LyMusic.HideNotes(false);
            }
            case "melisma" -> {
                return new LyMusic.Melisma(true);
            }
            case "melismaEnd" -> {
                return new LyMusic.Melisma(false);
            }
            case "divisioMinima", "divisioMaior", "divisioMaxima", "virgula_" -> {
                return new LyMusic.BarLine("|");
            }
            case "finalis" -> {
                return new LyMusic.BarLine("||");
            }
            case "[", "]" -> {
                return new LyMusic.Empty();
            }
            default -> {
                if (LyEvents.isPostEventCommand(name) || NO_ARGUMENT_COMMANDS.contains(name)) {
                    return new LyMusic.Empty();
                }
                // Unknown command: assume it takes no arguments.
                return new LyMusic.Empty();
            }
        }
    }

    private LyMusic parseContext(boolean create, Mode mode) {
        s.skipWhitespace();
        String type = s.readIdentifier();
        String name = null;
        Map<String, String> with = new LinkedHashMap<>();
        s.skipWhitespace();
        if (s.peek() == '=' ) {
            s.pos++;
            s.skipWhitespace();
            name = s.peek() == '"' ? s.readString() : s.readIdentifier();
            s.skipWhitespace();
        }
        if (s.peek() == '\\' && s.peekCommandName().equals("with")) {
            s.readCommandName();
            with.putAll(p.parseWithBlock());
        }
        Mode bodyMode = mode;
        String base = baseType(type);
        if (base.equals("ChordNames")) {
            bodyMode = Mode.CHORDS;
        } else if (base.equals("DrumStaff") || base.equals("DrumVoice")) {
            bodyMode = Mode.DRUMS;
        }
        LyMusic body;
        if (base.equals("Lyrics")) {
            s.skipWhitespace();
            if (s.peek() == '{') {
                body = p.lyricReader.parseLyricsBlock();
            } else {
                body = p.parseMusic(mode);
            }
        } else if (base.equals("FiguredBass")) {
            s.skipWhitespace();
            if (s.peek() == '{') {
                s.skipBalancedBlock();
                body = new LyMusic.Empty();
            } else {
                body = p.parseMusic(mode);
            }
        } else {
            body = p.parseMusicWithLyrics(bodyMode);
        }
        return new LyMusic.Context(type, name, create, with, body == null ? new LyMusic.Empty() : body);
    }

    private String baseType(String type) {
        String current = type;
        for (int i = 0; i < 8 && p.contextTypes.containsKey(current); i++) {
            current = p.contextTypes.get(current).base();
        }
        return current;
    }

    private LyMusic parseTempo() {
        s.skipWhitespace();
        String text = null;
        if (s.peek() == '"') {
            text = s.readString();
        } else if (s.peek() == '\\') {
            String command = s.peekCommandName();
            if (command.equals(MARKUP)) {
                s.readCommandName();
                text = p.markupReader.parseMarkupArgument().text();
            } else if (p.variables.get(command) instanceof Markup m) {
                s.readCommandName();
                text = m.text();
            }
        } else if (Character.isLetter(s.peek())) {
            text = s.readWordToken();
        }
        s.skipWhitespace();
        NoteType unit = null;
        int dots = 0;
        int perMinute = 0;
        if (Character.isDigit(s.peek())) {
            int save = s.pos;
            long number = s.readInt(4);
            while (s.peek() == '.') {
                dots++;
                s.pos++;
            }
            s.skipWhitespace();
            if (s.peek() == '=') {
                s.pos++;
                s.skipWhitespace();
                perMinute = (int) s.readInt(0);
                s.skipWhitespace();
                if (s.peek() == '-' || s.peek() == '~') {
                    s.pos++;
                    s.skipWhitespace();
                    s.readInt(0);
                }
                unit = LilyPondDuration.typeForNumber((int) number);
            } else {
                s.pos = save;
                dots = 0;
            }
        }
        if (text == null && unit == null) {
            return new LyMusic.Empty();
        }
        return new LyMusic.Tempo(text, unit, dots, perMinute);
    }

    private LyMusic parsePropertyCommand(String command) {
        s.skipWhitespace();
        if (command.equals(OVERRIDE)) {
            String[] setting = readOverride();
            if (setting[0].endsWith(STEM_DIRECTION)) {
                return new LyMusic.StemDirection(stemDirection(setting[1]));
            }
            return new LyMusic.Empty();
        }
        if (command.equals(REVERT)) {
            int save = s.pos;
            String path = s.readPropertyPath();
            s.pos = save;
            skipPropertySetting(command);
            return path.endsWith(STEM_DIRECTION) ? new LyMusic.StemDirection(null) : new LyMusic.Empty();
        }
        String path = s.readPropertyPath();
        s.skipWhitespace();
        if (command.equals(UNSET)) {
            return new LyMusic.Empty();
        }
        if (s.peek() != '=') {
            return new LyMusic.Empty();
        }
        s.pos++;
        s.skipWhitespace();
        String value = p.parseValueText();
        int dot = path.lastIndexOf('.');
        String context = dot >= 0 ? path.substring(0, dot) : null;
        String property = dot >= 0 ? path.substring(dot + 1) : path;
        return new LyMusic.SetProperty(context, property, value);
    }

    /**
     * Read an {@code \override Grob.property = value}: its path and, for a
     * Scheme value, the raw value text (otherwise null).
     */
    String[] readOverride() {
        s.skipWhitespace();
        String path = s.peek() == '#' ? s.skipSchemeAndReturn() : s.readPropertyPath();
        s.skipWhitespace();
        while (s.peek() == '#' && s.peek(1) == '\'') {
            path = path + "." + s.skipSchemeAndReturn().substring(2);
            s.skipWhitespace();
        }
        String value = null;
        if (s.peek() == '=') {
            s.pos++;
            s.skipWhitespace();
            if (s.peek() == '#' || s.peek() == '$') {
                value = s.skipSchemeAndReturn().trim();
            } else {
                skipValue();
            }
        }
        return new String[]{path, value};
    }

    /** {@code #UP}/{@code #DOWN}/{@code #1}/{@code #-1} as a stem direction; null for neutral. */
    static Boolean stemDirection(String value) {
        if (value == null) {
            return null;
        }
        String v = value.replace("#", "").replace("'", "").trim().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "up", "1" -> Boolean.TRUE;
            case "down", "-1" -> Boolean.FALSE;
            default -> null;
        };
    }

    /** Skip an {@code \override}/{@code \set}/{@code \revert}/{@code unset} and its arguments. */
    void skipPropertySetting(String command) {
        s.skipWhitespace();
        if (s.peek() == '#') {
            s.skipScheme();
        } else {
            s.readPropertyPath();
        }
        s.skipWhitespace();
        // Old syntax: \override Grob #'property = value.
        while (s.peek() == '#' && s.peek(1) == '\'') {
            s.skipScheme();
            s.skipWhitespace();
        }
        if (command.equals(REVERT) || command.equals(UNSET)) {
            return;
        }
        if (s.peek() == '=') {
            s.pos++;
            s.skipWhitespace();
            skipValue();
        }
    }

    /** Skip a property value: Scheme, string, markup, number, or word. */
    private void skipValue() {
        s.skipWhitespace();
        char c = s.peek();
        if (c == '#' || c == '$') {
            s.skipScheme();
        } else if (c == '"') {
            s.readString();
        } else if (c == '\\') {
            String command = s.readCommandName();
            if (command.equals(MARKUP) || command.equals(MARKUPLIST)) {
                p.markupReader.parseMarkupArgument();
            }
        } else if (c == '{') {
            s.skipBalancedBlock();
        } else {
            while (!s.atEnd() && !Character.isWhitespace(s.peek()) && "{}\\\"".indexOf(s.peek()) < 0) {
                s.pos++;
            }
        }
    }

    /**
     * Skip the arguments of an engraving-only command: Scheme values, strings,
     * a property path and, for {@code \tweak}/{@code \offset}, the value.
     */
    void skipCommandArguments(String command) {
        switch (command) {
            case TWEAK, OFFSET -> {
                s.skipWhitespace();
                if (s.peek() == '#') {
                    s.skipScheme();
                } else {
                    s.readPropertyPath();
                }
                s.skipWhitespace();
                skipValue();
            }
            case "hide", "omit", "accidentalStyle" -> {
                s.skipWhitespace();
                if (s.peek() == '#') {
                    s.skipScheme();
                } else {
                    s.readPropertyPath();
                }
            }
            case "transposition" -> parseOptionalPitch();
            case "instrumentSwitch", "label", "footnote" -> {
                s.skipWhitespace();
                if (s.peek() == '"') {
                    s.readString();
                } else if (s.peek() == '#') {
                    s.skipScheme();
                }
            }
            case "ottava", BENDAFTER, "shape", "harmonicByFret", "harmonicByRatio" -> {
                s.skipWhitespace();
                while (s.peek() == '#') {
                    s.skipScheme();
                    s.skipWhitespace();
                }
            }
            default -> {
                s.skipWhitespace();
                while (s.peek() == '#' || s.peek() == '$') {
                    s.skipScheme();
                    s.skipWhitespace();
                }
            }
        }
    }

    private Set<String> parseTagList() {
        s.skipWhitespace();
        Set<String> tags = new LinkedHashSet<>();
        if (s.peek() == '#') {
            String scheme = s.skipSchemeAndReturn();
            for (String part : scheme.replaceAll("[#'()`]", " ").trim().split("\\s+")) {
                if (!part.isEmpty()) {
                    tags.add(part);
                }
            }
        } else {
            String path = s.readPropertyPath();
            for (String part : path.split("[.,]")) {
                if (!part.isEmpty()) {
                    tags.add(part);
                }
            }
        }
        return tags;
    }

    /** A {@code n/d} argument as written (not reduced: {@code \time 4/4} is not 1/1). */
    private int[] parseFractionArgument() {
        s.skipWhitespace();
        if (!Character.isDigit(s.peek())) {
            return null;
        }
        long num = s.readInt(1);
        long den = 1;
        if (s.peek() == '/') {
            s.pos++;
            den = Math.max(1, s.readInt(1));
        }
        return new int[]{(int) Math.max(1, num), (int) den};
    }

    /** A pitch argument ({@code \relative c'}, {@code \key fis}), or null when none follows. */
    private LyMusic.RawPitch parseOptionalPitch() {
        s.skipWhitespace();
        if (!Character.isLetter(s.peek())) {
            return null;
        }
        int save = s.pos;
        String word = s.readNoteWord();
        LilyPondPitch.StepAlter sa = LilyPondPitch.lookup(word, p.language);
        if (sa == null) {
            s.pos = save;
            return null;
        }
        int marks = 0;
        while (s.peek() == '\'' || s.peek() == ',') {
            marks += s.peek() == '\'' ? 1 : -1;
            s.pos++;
        }
        return new LyMusic.RawPitch(sa.step(), sa.alter(), marks);
    }
}
