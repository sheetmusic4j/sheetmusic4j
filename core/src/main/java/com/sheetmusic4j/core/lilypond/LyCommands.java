package com.sheetmusic4j.core.lilypond;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.Set;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Markup;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Mode;
import com.sheetmusic4j.core.lilypond.LilyPondParser.MusicFunction;
import com.sheetmusic4j.core.lilypond.LyEvents.Duration;
import static com.sheetmusic4j.core.lilypond.LyKeywords.CHORDNAMES;
import static com.sheetmusic4j.core.lilypond.LyKeywords.DRUMSTAFF;
import static com.sheetmusic4j.core.lilypond.LyKeywords.HIDE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OMIT;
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
        LyMusic music = wrapperCommand(name, mode);
        if (music == null) {
            music = notationCommand(name);
        }
        if (music == null) {
            music = propertyCommand(name, mode);
        }
        if (music == null) {
            music = voiceAndStateCommand(name);
        }
        if (music == null) {
            // Post-events, layout switches and unknown commands: assume they take no arguments.
            return new LyMusic.Empty();
        }
        return music;
    }

    /** Commands that wrap music: relative, tuplets, repeats, grace notes, contexts, lyrics and markup. Null when {@code name} is not one of them. */
    private LyMusic wrapperCommand(String name, Mode mode) {
        return switch (name) {
            case "relative" -> {
                LyMusic.RawPitch reference = parseOptionalPitch();
                yield wrapped(mode, body -> new LyMusic.Relative(reference, body));
            }
            case "fixed" -> {
                LyMusic.RawPitch reference = parseOptionalPitch();
                yield wrapped(mode, body -> new LyMusic.Fixed(reference, body));
            }
            case "absolute" -> wrapped(mode, body -> new LyMusic.Fixed(null, body));
            case "transpose" -> {
                LyMusic.RawPitch from = parseOptionalPitch();
                LyMusic.RawPitch to = parseOptionalPitch();
                yield wrapped(mode, body -> from == null || to == null ? body : new LyMusic.Transpose(from, to, body));
            }
            case "tuplet" -> parseTuplet(mode);
            case "times" -> {
                int[] ratio = parseFractionArgument();
                yield wrapped(mode, body -> ratio == null ? body : new LyMusic.Tuplet(ratio[1], ratio[0], null, body));
            }
            case "scaleDurations" -> {
                int[] ratio = parseFractionArgument();
                yield wrapped(mode, body -> ratio == null ? body
                        : new LyMusic.Scale(Fraction.of(ratio[0], ratio[1]), body));
            }
            case "repeat" -> parseRepeat(mode);
            case "alternative", "volta" -> {
                if (name.equals("volta")) {
                    s.skipWhitespace();
                    s.readNumberToken();
                }
                yield wrapped(mode, body -> body);
            }
            case "grace", "acciaccatura", "appoggiatura", "slashedGrace" -> wrapped(mode, LyMusic.Grace::new);
            case "afterGrace" -> parseAfterGrace(mode);
            case "new", "context" -> parseContext(name.equals("new"), mode);
            case "lyricsto" -> {
                s.skipWhitespace();
                String voice = s.peek() == '"' ? s.readString() : s.readIdentifier();
                yield new LyMusic.LyricsTo(voice, p.lyricReader.parseLyricsArgument());
            }
            case "addlyrics", LYRICMODE, LYRICS -> p.lyricReader.parseLyricsArgument();
            case "chordmode" -> wrapped(Mode.CHORDS, body -> body);
            case "chords" -> wrapped(Mode.CHORDS, body -> new LyMusic.Context(CHORDNAMES, null, true, Map.of(), body));
            case "drummode" -> wrapped(Mode.DRUMS, body -> body);
            case "drums" -> wrapped(Mode.DRUMS, body -> new LyMusic.Context(DRUMSTAFF, null, true, Map.of(), body));
            case "notemode" -> wrapped(Mode.NOTES, body -> body);
            case "figuremode", "figures" -> {
                s.skipWhitespace();
                if (s.peek() == '{') {
                    s.skipBalancedBlock();
                }
                yield new LyMusic.Empty();
            }
            case MARKUP, MARKUPLIST -> {
                p.markupReader.parseMarkupArgument();
                yield new LyMusic.Empty();
            }
            default -> null;
        };
    }

    /** The music that follows, wrapped by {@code wrap}; nothing (empty) when no music follows. */
    private LyMusic wrapped(Mode mode, UnaryOperator<LyMusic> wrap) {
        LyMusic body = p.parseMusic(mode);
        return body == null ? new LyMusic.Empty() : wrap.apply(body);
    }

    /** {@code \tuplet n/d [duration] music}: the optional span is read without touching the default duration. */
    private LyMusic parseTuplet(Mode mode) {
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
        Fraction written = span;
        return wrapped(mode, body -> ratio == null ? body : new LyMusic.Tuplet(ratio[0], ratio[1], written, body));
    }

    /** {@code \repeat type count music [\alternative { ... }]}. */
    private LyMusic parseRepeat(Mode mode) {
        s.skipWhitespace();
        String type = s.readIdentifier();
        s.skipWhitespace();
        int count = (int) Math.max(1, s.readInt(2));
        LyMusic body = p.parseMusic(mode);
        if (body == null) {
            return new LyMusic.Empty();
        }
        int save = s.pos;
        s.skipWhitespace();
        if (s.peek() == '\\' && s.peekCommandName().equals("alternative")) {
            s.readCommandName();
            return new LyMusic.Repeat(type, count, body, parseAlternatives(mode));
        }
        s.pos = save;
        return new LyMusic.Repeat(type, count, body, List.of());
    }

    /** The music items of a {@code { ... }} block after {@code \alternative}; none without the block. */
    private List<LyMusic> parseAlternatives(Mode mode) {
        List<LyMusic> alternatives = new ArrayList<>();
        if (s.enterBlock()) {
            s.eachInBlock(() -> {
                LyMusic alt = p.parseMusic(mode);
                if (alt != null && !(alt instanceof LyMusic.Empty)) {
                    alternatives.add(alt);
                }
            });
        }
        return alternatives;
    }

    private LyMusic parseAfterGrace(Mode mode) {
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

    /** Commands that change the notation: time, key, clef, bars, tempo and marks. Null when {@code name} is not one of them. */
    private LyMusic notationCommand(String name) {
        return switch (name) {
            case "time" -> parseTime();
            case "key" -> parseKey();
            case "clef" -> {
                s.skipWhitespace();
                yield new LyMusic.ClefChange(s.peek() == '"' ? s.readString() : s.readWordToken());
            }
            case "bar" -> {
                s.skipWhitespace();
                yield s.peek() == '"' ? new LyMusic.BarLine(s.readString()) : new LyMusic.Empty();
            }
            case "partial" -> parsePartial();
            case "tempo" -> parseTempo();
            case "mark" -> parseMark();
            case "textMark", "textEndMark", "sectionLabel" -> {
                Markup m = p.markupReader.parseMarkupArgument();
                yield m.text().isBlank() ? new LyMusic.Empty() : new LyMusic.TextMark(m.text());
            }
            default -> null;
        };
    }

    private LyMusic parseTime() {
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

    private LyMusic parseKey() {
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

    /** {@code \partial duration}, read without changing the default duration of the notes that follow. */
    private LyMusic parsePartial() {
        s.skipWhitespace();
        NoteType savedType = p.defaultType;
        int savedDots = p.defaultDots;
        Duration d = p.eventReader.parseDuration();
        p.defaultType = savedType;
        p.defaultDots = savedDots;
        return d == null ? new LyMusic.Empty() : new LyMusic.Partial(d.length());
    }

    /** {@code \mark \default}, a markup or string label, or a Scheme number that counts the letters. */
    private LyMusic parseMark() {
        s.skipWhitespace();
        char c = s.peek();
        if (c == '\\') {
            String arg = s.peekCommandName();
            s.readCommandName();
            if (arg.equals("default")) {
                return new LyMusic.Mark(null);
            }
            if (arg.equals(MARKUP)) {
                return new LyMusic.Mark(p.markupReader.parseMarkupArgument().text());
            }
            return p.variables.get(arg) instanceof Markup m ? new LyMusic.Mark(m.text()) : new LyMusic.Empty();
        }
        if (c == '"') {
            return new LyMusic.Mark(s.readString());
        }
        if (c == '#') {
            String digits = s.skipSchemeAndReturn().trim().replaceAll("\\D", "");
            if (!digits.isEmpty()) {
                int n = Integer.parseInt(digits);
                return new LyMusic.Mark(String.valueOf((char) ('A' + Math.max(0, n - 1) % 26)));
            }
        }
        return new LyMusic.Empty();
    }

    /** Property settings, tags, skips and the other commands whose arguments are only read past. Null when {@code name} is not one of them. */
    private LyMusic propertyCommand(String name, Mode mode) {
        return switch (name) {
            case "set", OVERRIDE, UNSET, REVERT -> parsePropertyCommand(name);
            case "once", "temporary", "undo", "single" -> new LyMusic.Empty();
            case HIDE, OMIT -> parseHide();
            case TWEAK, OFFSET, "accidentalStyle", "transposition", "instrumentSwitch",
                 "ottava", "label", BENDAFTER, "footnote", "parenthesize", "shape", "unfolded",
                 "keepWithTag_", "displayLilyMusic", "void", "harmonicByFret", "harmonicByRatio" -> {
                skipCommandArguments(name);
                yield new LyMusic.Empty();
            }
            case "keepWithTag", "removeWithTag", "tag", "pushToTag", "appendToTag" -> parseTagged(name, mode);
            case "crossStaff", "unfoldRepeats", "compressMMRests", "compressEmptyMeasures", "autoChange",
                 "articulate", "removeUnfolded", "inherit-acceptability", "mark_", "magnifyMusic",
                 "partCombineApart", "partCombineChords" -> {
                if (name.equals("magnifyMusic")) {
                    s.skipWhitespace();
                    if (s.peek() == '#') {
                        s.skipScheme();
                    }
                }
                yield wrapped(mode, body -> body);
            }
            case "partCombine", "partcombine", "partCombineUp", "partCombineDown" -> parsePartCombine(mode);
            case "skip" -> parseSkip(mode);
            case "breve", "longa", "maxima" -> {
                s.pos -= name.length() + 1;
                yield p.eventReader.parseEvent(LyMusic.Event.Kind.REPEAT_NOTE, List.of());
            }
            default -> null;
        };
    }

    /** {@code \hide Path} sets the hide property of a layout object; a Scheme argument is skipped. */
    private LyMusic parseHide() {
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

    /** Tag filters wrap the music that follows; other tag commands keep nothing. */
    private LyMusic parseTagged(String name, Mode mode) {
        Set<String> tags = parseTagList();
        return wrapped(mode, body -> switch (name) {
            case "keepWithTag" -> new LyMusic.TagFilter(tags, true, body);
            case "removeWithTag" -> new LyMusic.TagFilter(tags, false, body);
            case "tag" -> new LyMusic.Tagged(tags, body);
            default -> new LyMusic.Empty();
        });
    }

    /** Two voices combined; with only one of them the music is that one. */
    private LyMusic parsePartCombine(Mode mode) {
        LyMusic first = p.parseMusic(mode);
        LyMusic second = p.parseMusic(mode);
        if (first != null && second != null) {
            return new LyMusic.PartCombine(first, second);
        }
        LyMusic only = first != null ? first : second;
        return only != null ? only : new LyMusic.Empty();
    }

    /** {@code \skip duration}, or a skip over music that hides its notes. */
    private LyMusic parseSkip(Mode mode) {
        s.skipWhitespace();
        Duration d = p.eventReader.parseDuration();
        if (d != null) {
            return new LyMusic.Event(LyMusic.Event.Kind.SKIP, List.of(), d.type(), d.dots(), d.length(), List.of());
        }
        return wrapped(mode, body -> new LyMusic.Seq(List.of(
                new LyMusic.HideNotes(true), body, new LyMusic.HideNotes(false))));
    }

    /** Voice, stem, staff, beam and melisma switches, and the bar lines of chant notation. Null when {@code name} is not one of them. */
    private LyMusic voiceAndStateCommand(String name) {
        return switch (name) {
            case "voiceOne" -> new LyMusic.VoiceStyle(1);
            case "voiceTwo" -> new LyMusic.VoiceStyle(2);
            case "voiceThree" -> new LyMusic.VoiceStyle(3);
            case "voiceFour" -> new LyMusic.VoiceStyle(4);
            case "oneVoice" -> new LyMusic.VoiceStyle(0);
            case "stemUp" -> new LyMusic.StemDirection(true);
            case "stemDown" -> new LyMusic.StemDirection(false);
            case "stemNeutral" -> new LyMusic.StemDirection(null);
            case "change" -> {
                s.skipWhitespace();
                s.readIdentifier();
                s.skipWhitespace();
                if (s.peek() == '=') {
                    s.pos++;
                    s.skipWhitespace();
                }
                yield new LyMusic.ChangeStaff(s.peek() == '"' ? s.readString() : s.readIdentifier());
            }
            case "cadenzaOn" -> new LyMusic.Cadenza(true);
            case "cadenzaOff" -> new LyMusic.Cadenza(false);
            case "break", "pageBreak" -> new LyMusic.Break();
            case "numericTimeSignature" -> new LyMusic.NumericTime();
            case "autoBeamOff" -> new LyMusic.AutoBeam(false);
            case "autoBeamOn" -> new LyMusic.AutoBeam(true);
            case "hideNotes" -> new LyMusic.HideNotes(true);
            case "unHideNotes" -> new LyMusic.HideNotes(false);
            case "melisma" -> new LyMusic.Melisma(true);
            case "melismaEnd" -> new LyMusic.Melisma(false);
            case "divisioMinima", "divisioMaior", "divisioMaxima", "virgula_" -> new LyMusic.BarLine("|");
            case "finalis" -> new LyMusic.BarLine("||");
            case "[", "]" -> new LyMusic.Empty();
            default -> null;
        };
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
        LyMusic body = parseContextBody(baseType(type), mode);
        return new LyMusic.Context(type, name, create, with, body == null ? new LyMusic.Empty() : body);
    }

    /** The music of a context: chord, drum or lyric content as its type calls for. */
    private LyMusic parseContextBody(String base, Mode mode) {
        if (base.equals("Lyrics") || base.equals("FiguredBass")) {
            s.skipWhitespace();
            if (s.peek() != '{') {
                return p.parseMusic(mode);
            }
            if (base.equals("Lyrics")) {
                return p.lyricReader.parseLyricsBlock();
            }
            s.skipBalancedBlock();
            return new LyMusic.Empty();
        }
        Mode bodyMode = mode;
        if (base.equals(CHORDNAMES)) {
            bodyMode = Mode.CHORDS;
        } else if (base.equals(DRUMSTAFF) || base.equals("DrumVoice")) {
            bodyMode = Mode.DRUMS;
        }
        return p.parseMusicWithLyrics(bodyMode);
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
        String text = tempoText();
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
                perMinute = tempoRate();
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

    /** The words before a tempo's beat unit: a string, a markup, a markup variable or a word. */
    private String tempoText() {
        if (s.peek() == '"') {
            return s.readString();
        }
        if (s.peek() == '\\') {
            String command = s.peekCommandName();
            if (command.equals(MARKUP)) {
                s.readCommandName();
                return p.markupReader.parseMarkupArgument().text();
            }
            if (p.variables.get(command) instanceof Markup m) {
                s.readCommandName();
                return m.text();
            }
            return null;
        }
        return Character.isLetter(s.peek()) ? s.readWordToken() : null;
    }

    /** The beats per minute after '='; a range such as {@code 60-72} keeps its first value. */
    private int tempoRate() {
        s.pos++; // '='
        s.skipWhitespace();
        int perMinute = (int) s.readInt(0);
        s.skipWhitespace();
        if (s.peek() == '-' || s.peek() == '~') {
            s.pos++;
            s.skipWhitespace();
            s.readInt(0);
        }
        return perMinute;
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
        StringBuilder path = new StringBuilder(s.peek() == '#' ? s.skipSchemeAndReturn() : s.readPropertyPath());
        s.skipWhitespace();
        while (s.peek() == '#' && s.peek(1) == '\'') {
            path.append('.').append(s.skipSchemeAndReturn().substring(2));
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
        return new String[]{path.toString(), value};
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
            case HIDE, OMIT, "accidentalStyle" -> {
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
