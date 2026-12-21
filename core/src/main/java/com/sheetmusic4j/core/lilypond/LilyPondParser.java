package com.sheetmusic4j.core.lilypond;

import static com.sheetmusic4j.core.lilypond.LyKeywords.HIDE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OMIT;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.sheetmusic4j.core.model.NoteType;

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
        } else if (c == '"') {
            s.readString();
        } else if (!(Character.isLetter(c) && parseNameLeadingStatement())
                && !(c == '\\' && parseCommandStatement(into, headerInto))) {
            // A bare music expression is an implicit \score.
            LyMusic music = parseMusicWithLyrics(Mode.NOTES);
            if (music != null && !(music instanceof LyMusic.Empty)) {
                into.add(new ScoreBlock(music, Map.of()));
            }
        }
    }

    /** {@code name = value} and {@code name.sub = value}; false (position restored) when it is neither. */
    private boolean parseNameLeadingStatement() {
        int save = s.pos;
        String name = s.readIdentifier();
        s.skipWhitespace();
        if (s.peek() == '=' && s.peek(1) != '=') {
            s.pos++;
            parseAssignment(name);
            return true;
        }
        if (s.peek() == '.') {
            // `name.sub = value`: a nested assignment we don't need.
            s.skipToLineEnd();
            return true;
        }
        s.pos = save;
        return false;
    }

    /** A top-level backslash command; false when it is not one (the text is then music). */
    private boolean parseCommandStatement(List<ScoreBlock> into, Map<String, String> headerInto) {
        String command = s.peekCommandName();
        switch (command) {
            case "version", "include", "sourcefilename", "sourcefileline" -> {
                s.readCommandName();
                s.skipWhitespace();
                if (s.peek() == '"') {
                    s.readString();
                }
            }
            case "language" -> {
                s.readCommandName();
                s.skipWhitespace();
                if (s.peek() == '"') {
                    setLanguage(s.readString());
                }
            }
            case HEADER -> {
                s.readCommandName();
                parseHeaderBlock(headerInto);
            }
            case PAPER, LAYOUT, "midi" -> {
                s.readCommandName();
                parseLayoutBlock();
            }
            case "score" -> {
                s.readCommandName();
                ScoreBlock block = parseScoreBlock();
                if (block != null) {
                    into.add(block);
                }
            }
            case "book", "bookpart" -> {
                s.readCommandName();
                parseBookBody(into, headerInto);
            }
            case MARKUP, MARKUPLIST -> {
                s.readCommandName();
                markupReader.parseMarkupArgument();
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** The statements of a {@code \book { ... }} block, which only groups scores. */
    private void parseBookBody(List<ScoreBlock> into, Map<String, String> headerInto) {
        if (s.enterBlock()) {
            s.eachInBlock(() -> parseTopLevelStatement(into, headerInto));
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
        if (!s.enterBlock()) {
            return null;
        }
        List<LyMusic> music = new ArrayList<>();
        Map<String, String> scoreHeader = new LinkedHashMap<>();
        s.eachInBlock(() -> parseScoreItem(music, scoreHeader));
        if (music.isEmpty()) {
            return null;
        }
        // A score holds one music expression; be lenient and play several together.
        return new ScoreBlock(music.size() == 1 ? music.get(0) : new LyMusic.Sim(music, false), scoreHeader);
    }

    private void parseScoreItem(List<LyMusic> music, Map<String, String> scoreHeader) {
        if (s.peek() == '\\') {
            String command = s.peekCommandName();
            if (command.equals(HEADER)) {
                s.readCommandName();
                parseHeaderBlock(scoreHeader);
                return;
            }
            if (command.equals(LAYOUT) || command.equals("midi") || command.equals(PAPER)) {
                s.readCommandName();
                parseLayoutBlock();
                return;
            }
        }
        LyMusic m = parseMusicWithLyrics(Mode.NOTES);
        if (m != null && !(m instanceof LyMusic.Empty)) {
            music.add(m);
        }
    }

    private void parseHeaderBlock(Map<String, String> into) {
        if (s.enterBlock()) {
            s.eachInBlock(() -> parseHeaderItem(into));
        }
    }

    private void parseHeaderItem(Map<String, String> into) {
        char c = s.peek();
        if (Character.isLetter(c)) {
            String key = s.readIdentifier();
            s.skipWhitespace();
            if (s.peek() != '=') {
                return;
            }
            s.pos++;
            s.skipWhitespace();
            String value = parseValueText();
            if (value != null && !value.isBlank() && !value.startsWith("#")) {
                into.put(key, value.strip());
            }
        } else if (c == '#' || c == '$') {
            s.skipScheme();
        } else if (c == '\\') {
            s.readCommandName();
        }
    }

    /**
     * Read a {@code \paper}/{@code \layout}/{@code \midi} block, remembering
     * the context types it declares with {@code \context { \Base \name New }}.
     */
    private void parseLayoutBlock() {
        if (s.enterBlock()) {
            s.eachInBlock(this::parseLayoutItem);
        }
    }

    private void parseLayoutItem() {
        if (s.peek() == '\\' && s.peekCommandName().equals("context")) {
            s.readCommandName();
            s.skipWhitespace();
            if (s.peek() == '{') {
                parseContextDefinition();
            }
        } else {
            s.skipToken();
        }
    }

    /** What a {@code \context} definition declares, collected while reading it. */
    private static final class ContextDefinition {
        String base;
        String name;
        String delimiter;
    }

    private void parseContextDefinition() {
        s.pos++; // '{'
        ContextDefinition definition = new ContextDefinition();
        s.eachInBlock(() -> parseContextItem(definition));
        if (definition.name != null && definition.base != null) {
            contextTypes.put(definition.name, new ContextType(definition.base, definition.delimiter));
        }
    }

    private void parseContextItem(ContextDefinition definition) {
        char c = s.peek();
        if (c == '\\') {
            parseContextCommand(s.readCommandName(), definition);
        } else if (Character.isLetter(c)) {
            parseContextAssignment(s.readIdentifier(), definition);
        } else {
            s.skipToken();
        }
    }

    private void parseContextAssignment(String key, ContextDefinition definition) {
        s.skipWhitespace();
        if (s.peek() != '=') {
            return;
        }
        s.pos++;
        s.skipWhitespace();
        String value = s.peek() == '#' ? s.skipSchemeAndReturn() : parseValueText();
        String style = key.equals("systemStartDelimiter") && value != null ? delimiterName(value) : null;
        if (style != null) {
            definition.delimiter = style;
        }
    }

    private void parseContextCommand(String command, ContextDefinition definition) {
        switch (command) {
            case "name" -> {
                s.skipWhitespace();
                definition.name = s.peek() == '"' ? s.readString() : s.readIdentifier();
            }
            case REMOVE, "consists", "accepts", "denies", "alias", "defaultchild", "type", "description" -> {
                s.skipWhitespace();
                String arg = contextArgument();
                if (command.equals(REMOVE) && arg.contains("System_start_delimiter")) {
                    definition.delimiter = "none";
                }
                if (command.equals(REMOVE) && arg.contains("Time_signature_engraver")) {
                    timeSignaturesHidden = true;
                }
            }
            case OVERRIDE, "set", REVERT, UNSET -> commandReader.skipPropertySetting(command);
            case OMIT -> {
                s.skipWhitespace();
                if (s.readPropertyPath().endsWith("TimeSignature")) {
                    timeSignaturesHidden = true;
                }
            }
            default -> {
                if (definition.base == null && !command.isEmpty() && Character.isUpperCase(command.charAt(0))) {
                    definition.base = command;
                }
            }
        }
    }

    private String contextArgument() {
        if (s.peek() == '"') {
            return s.readString();
        }
        return s.peek() == '#' ? s.skipSchemeAndReturn() : s.readIdentifier();
    }

    /** {@code \with { key = value ... }}: the plain-text values it assigns. */
    Map<String, String> parseWithBlock() {
        s.skipWhitespace();
        Map<String, String> out = new LinkedHashMap<>();
        if (s.peek() == '\\') {
            String name = s.readCommandName();
            if (variables.get(name) instanceof WithBlock(Map<String, String> values)) {
                out.putAll(values);
            }
        } else if (s.peek() == '{') {
            s.pos++;
            s.eachInBlock(() -> parseWithItem(out));
        }
        return out;
    }

    private void parseWithItem(Map<String, String> out) {
        char c = s.peek();
        if (c == '\\') {
            parseWithCommand(s.readCommandName(), out);
        } else if (Character.isLetter(c)) {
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
        } else {
            s.skipToken();
        }
    }

    private void parseWithCommand(String command, Map<String, String> out) {
        switch (command) {
            case OVERRIDE -> {
                String[] setting = commandReader.readOverride();
                if (setting[0].endsWith(STEM_DIRECTION) && setting[1] != null) {
                    out.put(STEM_DIRECTION, setting[1]);
                }
            }
            case "set", REVERT, UNSET -> commandReader.skipPropertySetting(command);
            case HIDE, OMIT -> {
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
            if (isMusicType(type)) {
                return;
            }
            s.skipWhitespace();
            if (!skipPlainArgument(type)) {
                return;
            }
        }
    }

    /** Whether an argument type takes music, which is read as usual rather than skipped. */
    private static boolean isMusicType(String type) {
        return type.contains("music") || type.contains("event") || type.contains("pitch")
                || type.contains("duration");
    }

    /** Skips one non-music argument; false when what follows is not one. */
    private boolean skipPlainArgument(String type) {
        char c = s.peek();
        if (c == '#' || c == '$') {
            s.skipScheme();
        } else if (c == '"') {
            s.readString();
        } else if (c == '\\') {
            return skipCommandArgument();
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
            return false;
        }
        return true;
    }

    /** A {@code \markup} or a markup variable as an argument; false for any other command. */
    private boolean skipCommandArgument() {
        String name = s.peekCommandName();
        if (name.equals(MARKUP)) {
            s.readCommandName();
            markupReader.parseMarkupArgument();
        } else if (variables.get(name) instanceof Markup) {
            s.readCommandName();
        } else {
            return false;
        }
        return true;
    }

    /** A {@code \with} block stored in a variable. */
    record WithBlock(Map<String, String> values) {
    }

    /**
     * The value of an assignment or property as plain text: a string, markup,
     * markup variable, number or word; Scheme values give {@code null}.
     */
    /** A Scheme string without its quotes; other Scheme values come back raw (e.g. "##f", "#11"). */
    private String schemeValueText() {
        int start = s.pos;
        s.skipScheme();
        String scheme = s.src.substring(start, s.pos).trim();
        return scheme.startsWith("#\"") && scheme.endsWith("\"")
                ? scheme.substring(2, scheme.length() - 1) : scheme;
    }

    /** The text of a markup, or of a variable holding one. */
    private String commandValueText() {
        String command = s.readCommandName();
        if (command.equals(MARKUP) || command.equals(MARKUPLIST)) {
            return markupReader.parseMarkupArgument().text();
        }
        return variables.get(command) instanceof Markup m ? m.text() : null;
    }

    String parseValueText() {
        s.skipWhitespace();
        char c = s.peek();
        if (c == '"') {
            return s.readString();
        }
        if (c == '#' || c == '$') {
            return schemeValueText();
        }
        if (c == '\\') {
            return commandValueText();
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
        return parseAtomicMusic(c, mode);
    }

    /** Music that is not a block or a command: values that are not music, notes, rests and chord names. */
    private LyMusic parseAtomicMusic(char c, Mode mode) {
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
            skipNumberArgument();
            return new LyMusic.Empty();
        }
        if (Character.isDigit(c)) {
            return digitMusic(mode);
        }
        if (Character.isLetter(c)) {
            return mode == Mode.CHORDS ? eventReader.parseChordModeEvent() : eventReader.parseNoteOrRest(mode);
        }
        return skipChar();
    }

    /** A number argument of a function we don't know: not music. */
    private void skipNumberArgument() {
        s.pos++;
        while (!s.atEnd() && (Character.isDigit(s.peek()) || s.peek() == '.')) {
            s.pos++;
        }
    }

    /** A chord-mode duration alone, or a repeated note in note mode. */
    private LyMusic digitMusic(Mode mode) {
        if (mode != Mode.CHORDS) {
            return eventReader.parseEvent(LyMusic.Event.Kind.REPEAT_NOTE, List.of());
        }
        Duration d = eventReader.parseDuration();
        return d == null ? skipChar() : new LyMusic.ChordSymbol(null, d.length());
    }

    LyMusic skipChar() {
        s.pos++;
        return new LyMusic.Empty();
    }

    private LyMusic parseSequential(Mode mode) {
        s.pos++; // '{'
        List<LyMusic> items = new ArrayList<>();
        boolean open = true;
        while (open) {
            s.skipWhitespace();
            if (s.atEnd()) {
                open = false;
            } else if (s.peek() == '}') {
                s.pos++;
                open = false;
            } else if (s.peek() == '>' && s.peek(1) == '>') {
                // Stray '>>' inside braces: consume and keep going.
                s.pos += 2;
            } else {
                int before = s.pos;
                LyMusic m = parseMusicWithLyrics(mode);
                if (m != null && !(m instanceof LyMusic.Empty)) {
                    items.add(m);
                }
                if (s.pos == before) {
                    s.pos++;
                }
            }
        }
        return new LyMusic.Seq(items);
    }

    private LyMusic parseSimultaneous(Mode mode) {
        s.pos += 2; // '<<'
        List<List<LyMusic>> groups = new ArrayList<>();
        List<LyMusic> current = new ArrayList<>();
        while (readSimultaneousItem(mode, groups, current)) {
            // The items are collected as they are read.
        }
        if (groups.isEmpty()) {
            return new LyMusic.Sim(current, false);
        }
        groups.add(current);
        List<LyMusic> voices = new ArrayList<>();
        for (List<LyMusic> group : groups) {
            voices.add(group.size() == 1 ? group.get(0) : new LyMusic.Seq(group));
        }
        return new LyMusic.Sim(voices, true);
    }

    /**
     * Reads one item of a {@code << >>} block into {@code current}; a voice separator closes {@code current}
     * into {@code groups} and opens a new one. False once the block ends (an unbalanced '}' is left to the caller).
     */
    private boolean readSimultaneousItem(Mode mode, List<List<LyMusic>> groups, List<LyMusic> current) {
        s.skipWhitespace();
        if (s.atEnd() || s.peek() == '}') {
            return false;
        }
        if (s.peek() == '>' && s.peek(1) == '>') {
            s.pos += 2;
            return false;
        }
        if (s.peek() == '\\' && s.peek(1) == '\\') {
            s.pos += 2;
            groups.add(new ArrayList<>(current));
            current.clear();
            return true;
        }
        int before = s.pos;
        LyMusic m = parseMusicWithLyrics(mode);
        if (m != null && !(m instanceof LyMusic.Empty)) {
            current.add(m);
        }
        if (s.pos == before) {
            s.pos++;
        }
        return true;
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
        for (String name : new String[] {"square", "brace", "bracket"}) {
            if (v.contains(name)) {
                return name;
            }
        }
        return v.contains("bar") ? "line" : null;
    }
}
