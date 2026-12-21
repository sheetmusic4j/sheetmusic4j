package com.sheetmusic4j.core.lilypond;

import static com.sheetmusic4j.core.lilypond.LyKeywords.HEADER;
import static com.sheetmusic4j.core.lilypond.LyKeywords.LAYOUT;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUP;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUPLIST;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OVERRIDE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.PAPER;
import static com.sheetmusic4j.core.lilypond.LyKeywords.REMOVE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.REVERT;
import static com.sheetmusic4j.core.lilypond.LyKeywords.STEM_DIRECTION;
import static com.sheetmusic4j.core.lilypond.LyKeywords.UNSET;
import com.sheetmusic4j.core.lilypond.LyEvents.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Step;

/**
 * Recursive-descent parser for the LilyPond input language, producing a
 * {@link LyMusic} tree per score.
 *
 * <p>Everything LilyPond resolves while reading the file is resolved here:
 * the note-name language, default durations (a note without a duration takes
 * the previous one in the file), variables (parsed once, where they are
 * defined), markup (reduced to plain text) and context types declared in
 * {@code \layout} blocks. Engraving-only syntax ({@code \override},
 * {@code \tweak}, Scheme expressions, ...) is skipped with its arguments.
 */
final class LilyPondParser {

    /** A parsed file: its header and the scores it contains. */
    record Document(Map<String, String> header, List<ScoreBlock> scores, Map<String, ContextType> contextTypes,
                    boolean timeSignaturesHidden) {
    }

    /** One {@code \score} (or a top-level music expression). */
    record ScoreBlock(LyMusic music, Map<String, String> header) {
    }

    /**
     * A context type declared in a {@code \layout} block with {@code \name},
     * derived from {@code base}; {@code delimiter} is its system-start
     * delimiter when it sets or removes one (e.g. {@code "square"}, {@code "none"}).
     */
    record ContextType(String base, String delimiter) {
    }

    /** Markup reduced to text, with the font flags we can show. */
    record Markup(String text, boolean bold, boolean italic) {
    }

    enum Mode {
        NOTES,
        DRUMS,
        CHORDS
    }


    /** Post-event commands with no visible counterpart in the model. */

    /** Commands that only switch a layout setting on or off: no arguments, no effect. */

    final LyScanner s;
    final LyEvents eventReader;
    final LyCommands commandReader;
    final LyLyrics lyricReader;
    final LyMarkupReader markupReader;
    String language = LilyPondPitch.DEFAULT_LANGUAGE;
    final Map<String, Object> variables = new HashMap<>();
    final Map<String, ContextType> contextTypes = new LinkedHashMap<>();
    final Map<String, String> header = new LinkedHashMap<>();
    final List<ScoreBlock> scores = new ArrayList<>();
    /** A {@code \layout} block omits time signatures or removes their engraver. */
    boolean timeSignaturesHidden;

    // Default duration: a note written without one takes the previous note's.
    NoteType defaultType = NoteType.QUARTER;
    int defaultDots;

    private LilyPondParser(String src) {
        this.s = new LyScanner(src);
        this.eventReader = new LyEvents(this);
        this.commandReader = new LyCommands(this);
        this.lyricReader = new LyLyrics(this);
        this.markupReader = new LyMarkupReader(this);
    }

    /** Parse a file whose comments and includes have already been dealt with. */
    static Document parse(String text) {
        LilyPondParser parser = new LilyPondParser(text);
        parser.parseTopLevel();
        return new Document(parser.header, parser.scores, parser.contextTypes, parser.timeSignaturesHidden);
    }

    // ----- top level -----------------------------------------------------------------------------

    private void parseTopLevel() {
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                return;
            }
            int before = s.pos;
            parseTopLevelStatement(scores, header);
            if (s.pos == before) {
                s.pos++;
            }
        }
    }

    /**
     * One statement at file, {@code \book} or {@code \bookpart} level: an
     * assignment, a block, or a music expression standing for a score.
     */
    private void parseTopLevelStatement(List<ScoreBlock> into, Map<String, String> headerInto) {
        char c = s.peek();
        if (c == '#' || c == '$') {
            s.skipScheme();
            return;
        }
        if (c == '"') {
            s.readString();
            return;
        }
        if (Character.isLetter(c)) {
            int save = s.pos;
            String name = s.readIdentifier();
            s.skipWhitespace();
            if (s.peek() == '=' && s.peek(1) != '=') {
                s.pos++;
                parseAssignment(name);
                return;
            }
            if (s.peek() == '.') {
                // `name.sub = value`: a nested assignment we don't need.
                s.skipToLineEnd();
                return;
            }
            s.pos = save;
        }
        if (c == '\\') {
            String command = s.peekCommandName();
            switch (command) {
                case "version", "include", "sourcefilename", "sourcefileline" -> {
                    s.readCommandName();
                    s.skipWhitespace();
                    if (s.peek() == '"') {
                        s.readString();
                    }
                    return;
                }
                case "language" -> {
                    s.readCommandName();
                    s.skipWhitespace();
                    if (s.peek() == '"') {
                        setLanguage(s.readString());
                    }
                    return;
                }
                case HEADER -> {
                    s.readCommandName();
                    parseHeaderBlock(headerInto);
                    return;
                }
                case PAPER, LAYOUT, "midi" -> {
                    s.readCommandName();
                    parseLayoutBlock();
                    return;
                }
                case "score" -> {
                    s.readCommandName();
                    ScoreBlock block = parseScoreBlock();
                    if (block != null) {
                        into.add(block);
                    }
                    return;
                }
                case "book", "bookpart" -> {
                    s.readCommandName();
                    s.skipWhitespace();
                    if (s.peek() != '{') {
                        return;
                    }
                    s.pos++;
                    while (true) {
                        s.skipWhitespace();
                        if (s.atEnd()) {
                            return;
                        }
                        if (s.peek() == '}') {
                            s.pos++;
                            return;
                        }
                        int before = s.pos;
                        parseTopLevelStatement(into, headerInto);
                        if (s.pos == before) {
                            s.pos++;
                        }
                    }
                }
                case MARKUP, MARKUPLIST -> {
                    s.readCommandName();
                    markupReader.parseMarkupArgument();
                    return;
                }
                default -> {
                    // A bare music expression is an implicit \score.
                }
            }
        }
        LyMusic music = parseMusicWithLyrics(Mode.NOTES);
        if (music != null && !(music instanceof LyMusic.Empty)) {
            into.add(new ScoreBlock(music, Map.of()));
        }
    }

    void parseAssignment(String name) {
        s.skipWhitespace();
        char c = s.peek();
        if (c == '#' || c == '$') {
            String scheme = s.skipSchemeAndReturn();
            MusicFunction function = MusicFunction.of(scheme);
            if (function != null) {
                variables.put(name, function);
            }
            return;
        }
        if (c == '"') {
            variables.put(name, new Markup(s.readString(), false, false));
            return;
        }
        if (Character.isDigit(c) || c == '-') {
            s.readNumberToken();
            return;
        }
        if (c == '\\') {
            String command = s.peekCommandName();
            switch (command) {
                case MARKUP, MARKUPLIST -> {
                    s.readCommandName();
                    variables.put(name, markupReader.parseMarkupArgument());
                    return;
                }
                case LAYOUT, "midi", PAPER, HEADER -> {
                    s.readCommandName();
                    s.skipBalancedBlock();
                    return;
                }
                case "with" -> {
                    s.readCommandName();
                    variables.put(name, parseWithBlock());
                    return;
                }
                default -> {
                    // Other values need no handling.
                }
            }
        }
        LyMusic music = parseMusicWithLyrics(Mode.NOTES);
        if (music != null) {
            variables.put(name, music);
        }
    }

    private ScoreBlock parseScoreBlock() {
        s.skipWhitespace();
        if (s.peek() != '{') {
            return null;
        }
        s.pos++;
        List<LyMusic> music = new ArrayList<>();
        Map<String, String> scoreHeader = new LinkedHashMap<>();
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                break;
            }
            if (s.peek() == '}') {
                s.pos++;
                break;
            }
            if (s.peek() == '\\') {
                String command = s.peekCommandName();
                if (command.equals(HEADER)) {
                    s.readCommandName();
                    parseHeaderBlock(scoreHeader);
                    continue;
                }
                if (command.equals(LAYOUT) || command.equals("midi") || command.equals(PAPER)) {
                    s.readCommandName();
                    parseLayoutBlock();
                    continue;
                }
            }
            int before = s.pos;
            LyMusic m = parseMusicWithLyrics(Mode.NOTES);
            if (m != null && !(m instanceof LyMusic.Empty)) {
                music.add(m);
            }
            if (s.pos == before) {
                s.pos++;
            }
        }
        if (music.isEmpty()) {
            return null;
        }
        // A score holds one music expression; be lenient and play several together.
        return new ScoreBlock(music.size() == 1 ? music.get(0) : new LyMusic.Sim(music, false), scoreHeader);
    }

    private void parseHeaderBlock(Map<String, String> into) {
        s.skipWhitespace();
        if (s.peek() != '{') {
            return;
        }
        s.pos++;
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                return;
            }
            char c = s.peek();
            if (c == '}') {
                s.pos++;
                return;
            }
            if (Character.isLetter(c)) {
                String key = s.readIdentifier();
                s.skipWhitespace();
                if (s.peek() != '=') {
                    continue;
                }
                s.pos++;
                s.skipWhitespace();
                String value = parseValueText();
                if (value != null && !value.isBlank() && !value.startsWith("#")) {
                    into.put(key, value.strip());
                }
                continue;
            }
            if (c == '#' || c == '$') {
                s.skipScheme();
                continue;
            }
            if (c == '\\') {
                s.readCommandName();
                continue;
            }
            s.pos++;
        }
    }

    /**
     * Read a {@code \paper}/{@code \layout}/{@code \midi} block, remembering
     * the context types it declares with {@code \context { \Base \name New }}.
     */
    private void parseLayoutBlock() {
        s.skipWhitespace();
        if (s.peek() != '{') {
            return;
        }
        s.pos++;
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                return;
            }
            char c = s.peek();
            if (c == '}') {
                s.pos++;
                return;
            }
            if (c == '\\' && s.peekCommandName().equals("context")) {
                s.readCommandName();
                s.skipWhitespace();
                if (s.peek() == '{') {
                    parseContextDefinition();
                }
                continue;
            }
            s.skipToken();
        }
    }

    private void parseContextDefinition() {
        s.pos++; // '{'
        String base = null;
        String name = null;
        String delimiter = null;
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                break;
            }
            char c = s.peek();
            if (c == '}') {
                s.pos++;
                break;
            }
            if (c == '\\') {
                String command = s.readCommandName();
                switch (command) {
                    case "name" -> {
                        s.skipWhitespace();
                        name = s.peek() == '"' ? s.readString() : s.readIdentifier();
                    }
                    case REMOVE, "consists", "accepts", "denies", "alias", "defaultchild", "type",
                         "description" -> {
                        s.skipWhitespace();
                        String arg = s.peek() == '"' ? s.readString()
                                : s.peek() == '#' ? s.skipSchemeAndReturn() : s.readIdentifier();
                        if (command.equals(REMOVE) && arg.contains("System_start_delimiter")) {
                            delimiter = "none";
                        }
                        if (command.equals(REMOVE) && arg.contains("Time_signature_engraver")) {
                            timeSignaturesHidden = true;
                        }
                    }
                    case OVERRIDE, "set", REVERT, UNSET -> commandReader.skipPropertySetting(command);
                    case "omit" -> {
                        s.skipWhitespace();
                        if (s.readPropertyPath().endsWith("TimeSignature")) {
                            timeSignaturesHidden = true;
                        }
                    }
                    default -> {
                        if (base == null && !command.isEmpty() && Character.isUpperCase(command.charAt(0))) {
                            base = command;
                        }
                    }
                }
                continue;
            }
            if (Character.isLetter(c)) {
                String key = s.readIdentifier();
                s.skipWhitespace();
                if (s.peek() == '=') {
                    s.pos++;
                    s.skipWhitespace();
                    String value = s.peek() == '#' ? s.skipSchemeAndReturn() : parseValueText();
                    if (key.equals("systemStartDelimiter") && value != null) {
                        String style = delimiterName(value);
                        delimiter = style != null ? style : delimiter;
                    }
                }
                continue;
            }
            s.skipToken();
        }
        if (name != null && base != null) {
            contextTypes.put(name, new ContextType(base, delimiter));
        }
    }

    /** {@code \with { key = value ... }}: the plain-text values it assigns. */
    Map<String, String> parseWithBlock() {
        s.skipWhitespace();
        Map<String, String> out = new LinkedHashMap<>();
        if (s.peek() == '\\') {
            String name = s.readCommandName();
            if (variables.get(name) instanceof WithBlock block) {
                out.putAll(block.values());
            }
            return out;
        }
        if (s.peek() != '{') {
            return out;
        }
        s.pos++;
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                return out;
            }
            char c = s.peek();
            if (c == '}') {
                s.pos++;
                return out;
            }
            if (c == '\\') {
                String command = s.readCommandName();
                switch (command) {
                    case OVERRIDE -> {
                        String[] setting = commandReader.readOverride();
                        if (setting[0].endsWith(STEM_DIRECTION) && setting[1] != null) {
                            out.put(STEM_DIRECTION, setting[1]);
                        }
                    }
                    case "set", REVERT, UNSET -> commandReader.skipPropertySetting(command);
                    case "hide", "omit" -> {
                        s.skipWhitespace();
                        String path = s.readPropertyPath();
                        out.put("hide." + path.substring(path.lastIndexOf('.') + 1), "##t");
                    }
                    case "consists", REMOVE, "accepts", "denies", "name", "alias" -> {
                        s.skipWhitespace();
                        if (s.peek() == '"') {
                            s.readString();
                        } else if (s.peek() == '#') {
                            s.skipScheme();
                        } else {
                            s.readIdentifier();
                        }
                    }
                    default -> {
                        // Other values need no handling.
                    }
                }
                continue;
            }
            if (Character.isLetter(c)) {
                String key = s.readPropertyPath();
                s.skipWhitespace();
                if (s.peek() == '=') {
                    s.pos++;
                    s.skipWhitespace();
                    String value = parseValueText();
                    if (value != null) {
                        out.put(key, value);
                    }
                }
                continue;
            }
            s.skipToken();
        }
    }

    /**
     * A function defined in Scheme ({@code define-music-function} and
     * friends): the type predicates of its arguments, so calls can be skipped.
     */
    record MusicFunction(List<String> argumentTypes, boolean event) {

        static MusicFunction of(String scheme) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("define-(music|event|scheme|void)-function\\s*\\([^)]*\\)\\s*\\(([^)]*)\\)")
                    .matcher(scheme);
            if (!m.find()) {
                return null;
            }
            List<String> types = new ArrayList<>();
            for (String t : m.group(2).trim().split("\\s+")) {
                if (!t.isEmpty()) {
                    types.add(t);
                }
            }
            return new MusicFunction(types, m.group(1).equals("event"));
        }
    }

    /** Skip the arguments of a Scheme-defined function up to its first music argument. */
    void skipFunctionArguments(MusicFunction function) {
        for (String type : function.argumentTypes()) {
            if (type.contains("music") || type.contains("event") || type.contains("pitch")
                    || type.contains("duration")) {
                return;
            }
            s.skipWhitespace();
            char c = s.peek();
            if (c == '#' || c == '$') {
                s.skipScheme();
            } else if (c == '"') {
                s.readString();
            } else if (c == '\\' && (s.peekCommandName().equals(MARKUP))) {
                s.readCommandName();
                markupReader.parseMarkupArgument();
            } else if (c == '\\' && variables.get(s.peekCommandName()) instanceof Markup) {
                s.readCommandName();
            } else if (c == '{' && type.contains(MARKUP)) {
                markupReader.parseMarkupArgument();
            } else if (Character.isDigit(c) || c == '-' || c == '+' || c == '.') {
                s.pos++;
                while (!s.atEnd() && (Character.isDigit(s.peek()) || s.peek() == '.' || s.peek() == '/')) {
                    s.pos++;
                }
            } else if (Character.isLetter(c)) {
                s.readPropertyPath();
            } else {
                return;
            }
        }
    }

    /** A {@code \with} block stored in a variable. */
    record WithBlock(Map<String, String> values) {
    }

    /**
     * The value of an assignment or property as plain text: a string, markup,
     * markup variable, number or word; Scheme values give {@code null}.
     */
    String parseValueText() {
        s.skipWhitespace();
        char c = s.peek();
        if (c == '"') {
            return s.readString();
        }
        if (c == '#' || c == '$') {
            int start = s.pos;
            s.skipScheme();
            String scheme = s.src.substring(start, s.pos).trim();
            if (scheme.startsWith("#\"") && scheme.endsWith("\"")) {
                return scheme.substring(2, scheme.length() - 1);
            }
            // Other Scheme values come back raw (e.g. "##f", "#11").
            return scheme;
        }
        if (c == '\\') {
            String command = s.peekCommandName();
            if (command.equals(MARKUP) || command.equals(MARKUPLIST)) {
                s.readCommandName();
                return markupReader.parseMarkupArgument().text();
            }
            s.readCommandName();
            Object value = variables.get(command);
            if (value instanceof Markup m) {
                return m.text();
            }
            return null;
        }
        if (Character.isLetterOrDigit(c) || c == '-') {
            int start = s.pos;
            while (!s.atEnd() && !Character.isWhitespace(s.peek()) && "{}\\\"#".indexOf(s.peek()) < 0) {
                s.pos++;
            }
            return s.src.substring(start, s.pos);
        }
        return null;
    }

    // ----- music ---------------------------------------------------------------------------------

    /** A music expression, plus any {@code \addlyrics} blocks following it. */
    LyMusic parseMusicWithLyrics(Mode mode) {
        LyMusic music = parseMusic(mode);
        if (music == null) {
            return null;
        }
        List<LyMusic.Lyrics> lyrics = new ArrayList<>();
        while (true) {
            int save = s.pos;
            s.skipWhitespace();
            if (s.peek() == '\\' && s.peekCommandName().equals("addlyrics")) {
                s.readCommandName();
                lyrics.add(lyricReader.parseLyricsArgument());
            } else {
                s.pos = save;
                break;
            }
        }
        return lyrics.isEmpty() ? music : new LyMusic.AddLyrics(music, lyrics);
    }

    /**
     * One music expression, or {@code null} at a closing delimiter or the end
     * of input.
     */
    LyMusic parseMusic(Mode mode) {
        s.skipWhitespace();
        if (s.atEnd()) {
            return null;
        }
        char c = s.peek();
        if (c == '}' || (c == '>' && s.peek(1) == '>')) {
            return null;
        }
        if (c == '{') {
            return parseSequential(mode);
        }
        if (c == '<' && s.peek(1) == '<') {
            return parseSimultaneous(mode);
        }
        if (c == '<' && mode != Mode.CHORDS) {
            return eventReader.parseChord();
        }
        if (c == '\\') {
            if (s.peek(1) == '\\') {
                // Voice separator outside << >>: meaningless here.
                s.pos += 2;
                return new LyMusic.Empty();
            }
            return commandReader.parseCommand(mode);
        }
        if (c == '#' || c == '$') {
            s.skipScheme();
            return new LyMusic.Empty();
        }
        if (c == '"') {
            s.readString();
            return new LyMusic.Empty();
        }
        if (c == '|') {
            s.pos++;
            return new LyMusic.Empty();
        }
        if ((c == '-' || c == '+') && (Character.isDigit(s.peek(1)) || s.peek(1) == '.')) {
            // A number argument of a function we don't know: not music.
            s.pos++;
            while (!s.atEnd() && (Character.isDigit(s.peek()) || s.peek() == '.')) {
                s.pos++;
            }
            return new LyMusic.Empty();
        }
        if (Character.isDigit(c)) {
            if (mode == Mode.CHORDS) {
                Duration d = eventReader.parseDuration();
                return d == null ? skipChar() : new LyMusic.ChordSymbol(null, d.length());
            }
            return eventReader.parseEvent(LyMusic.Event.Kind.REPEAT_NOTE, List.of());
        }
        if (Character.isLetter(c)) {
            if (mode == Mode.CHORDS) {
                return eventReader.parseChordModeEvent();
            }
            return eventReader.parseNoteOrRest(mode);
        }
        return skipChar();
    }

    LyMusic skipChar() {
        s.pos++;
        return new LyMusic.Empty();
    }

    private LyMusic parseSequential(Mode mode) {
        s.pos++; // '{'
        List<LyMusic> items = new ArrayList<>();
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                break;
            }
            if (s.peek() == '}') {
                s.pos++;
                break;
            }
            if (s.peek() == '>' && s.peek(1) == '>') {
                // Stray '>>' inside braces: consume and keep going.
                s.pos += 2;
                continue;
            }
            int before = s.pos;
            LyMusic m = parseMusicWithLyrics(mode);
            if (m != null && !(m instanceof LyMusic.Empty)) {
                items.add(m);
            }
            if (s.pos == before) {
                s.pos++;
            }
        }
        return new LyMusic.Seq(items);
    }

    private LyMusic parseSimultaneous(Mode mode) {
        s.pos += 2; // '<<'
        List<List<LyMusic>> groups = new ArrayList<>();
        List<LyMusic> current = new ArrayList<>();
        boolean separated = false;
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                break;
            }
            if (s.peek() == '>' && s.peek(1) == '>') {
                s.pos += 2;
                break;
            }
            if (s.peek() == '\\' && s.peek(1) == '\\') {
                s.pos += 2;
                separated = true;
                groups.add(current);
                current = new ArrayList<>();
                continue;
            }
            if (s.peek() == '}') {
                // Unbalanced '}' inside << >>: leave it to the caller.
                break;
            }
            int before = s.pos;
            LyMusic m = parseMusicWithLyrics(mode);
            if (m != null && !(m instanceof LyMusic.Empty)) {
                current.add(m);
            }
            if (s.pos == before) {
                s.pos++;
            }
        }
        groups.add(current);
        if (!separated) {
            return new LyMusic.Sim(current, false);
        }
        List<LyMusic> voices = new ArrayList<>();
        for (List<LyMusic> group : groups) {
            voices.add(group.size() == 1 ? group.get(0) : new LyMusic.Seq(group));
        }
        return new LyMusic.Sim(voices, true);
    }

    private void setLanguage(String name) {
        String lang = LilyPondPitch.language(name);
        if (lang != null) {
            language = lang;
        }
    }

    /** The delimiter a {@code systemStartDelimiter} value such as {@code #'SystemStartSquare} names, or null. */
    static String delimiterName(String value) {
        if (value == null) {
            return null;
        }
        String v = value.toLowerCase(Locale.ROOT);
        return v.contains("square") ? "square"
                : v.contains("brace") ? "brace"
                : v.contains("bracket") ? "bracket"
                : v.contains("bar") ? "line" : null;
    }
}
