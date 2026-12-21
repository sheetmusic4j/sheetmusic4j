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
 * State machine that walks body characters and emits model objects into a
 * {@link Part.Builder}. One instance per tune.
 */
final class AbcBodyParser {

    private final Part.Builder part;
    private Fraction unitLength;
    private KeySignature key;
    private final Clef clef;
    private TimeSignature timeSignature;
    private DirectionType.Metronome pendingTempo;
    private boolean firstMeasureFlushed;

    /** Pending measure being filled by the tokenizer. */
    private PendingMeasure currentMeasure;
    /** Reference to {@code currentMeasure.elements}; refreshed on each measure start. */
    private List<MusicElement> pendingElements;
    /** Pending measures collected during the current music line. */
    private final List<PendingMeasure> lineMeasures = new ArrayList<>();
    private int measureNumber = 1;
    private final List<Note> lyricNoteAnchors = new ArrayList<>();

    // Barline / repeat / ending bookkeeping. A repeat-start ("|:") has
    // nothing to attach trailing dots to on the measure it follows (it
    // may be the very first measure of the part), so it is carried
    // forward as a leading barline on the next measure instead - as is
    // a heavy-light "[|" opening the tune. An ending label stays active
    // on every subsequent measure until a new bar token introduces a
    // different one (see applyBarToken).
    private Barline pendingLeadingBarline;
    private String currentEndingLabel;

    /** Grace-note pitches captured from a "{...}" run, attached to the next emitted note. */
    private final List<Pitch> pendingGraceNotes = new ArrayList<>();

    // Pending broken rhythm to apply to the next emitted note (from > or <
    // encountered immediately after a note).
    private Fraction nextLengthMultiplier;

    // Tie: whether the next emitted note should receive tieStop=true.
    private boolean tieToNext;

    // Slur bookkeeping.
    private int slurDepth;

    // Tuplet bookkeeping.
    private int tupletCountRemaining;
    private int tupletActualNotes;
    private int tupletNormalNotes;
    private boolean tupletStartPending;
    private int tupletNumberCounter;
    private int currentTupletNumber;
    /**
     * Whether the current tuplet needs an explicit bracket line: true
     * unless a lookahead at the tuplet's start found its whole run
     * beaming cleanly together (matching the ABC/notation convention of
     * showing just the number over an already-beamed tuplet).
     */
    private boolean tupletBracket = true;

    // Chord accumulation.
    private boolean inChord;
    private final List<Note> chordNotes = new ArrayList<>();

    // Beam grouping: notes accumulated since the last beam break (a rest,
    // whitespace, bar line, or a note too long to beam). Flushed into
    // Beam entries once the group is known to be complete.
    private final List<Note> beamGroup = new ArrayList<>();

    // Within-measure explicit accidentals; keyed by pitch-letter+octave.
    private final Map<String, Integer> measureAccidentals = new HashMap<>();

    // Whether the last music line ended with a continuation backslash.
    private boolean lineContinued;
    /** Where in {@link #lyricNoteAnchors} each bar of the music line starts, and the verse last applied. */
    private final List<Integer> lyricBarStarts = new ArrayList<>();
    private int lyricVerse;
    private boolean lineBreakPending;

    // Post-tune W: text lines collected while parsing the body.
    private final List<String> postTuneText = new ArrayList<>();

    AbcBodyParser(AbcReader.TuneHeader header, boolean isPrimaryTune) {
        String id = "P" + header.referenceNumber;
        // The primary tune's title already renders as the score's work
        // title (see AbcReader#parseTune); reusing it as the part name
        // too would print it a second time as a per-system staff label.
        // Later tunes in a multi-tune file have no such heading, so their
        // titles double as the part label that tells them apart.
        this.part = Part.builder(id).name(isPrimaryTune ? null : header.title);
        this.unitLength = header.unitLength != null
                ? header.unitLength
                : AbcReader.defaultUnitLength(header.timeSignature);
        this.key = header.key != null ? header.key : KeySignature.cMajor();
        this.timeSignature = header.timeSignature != null
                ? header.timeSignature
                : new TimeSignature(4, 4);
        this.pendingTempo = header.tempo;
        this.clef = header.clef;
        startMeasure();
    }

    Part buildPart() {
        commitLine();
        for (String line : postTuneText) {
            part.addPostTuneText(line);
        }
        return part.build();
    }

    void finish() {
        closeChordIfOpen();
        flushBeamGroup();
        closeMeasure();
        commitLine();
    }

    /** Append a raw {@code W:} field value to the part-level post-tune text. */
    void addPostTuneText(String line) {
        postTuneText.add(line == null ? "" : line);
    }

    private void startMeasure() {
        currentMeasure = new PendingMeasure(measureNumber);
        pendingElements = currentMeasure.elements;
        currentMeasure.ending = currentEndingLabel;
        if (pendingLeadingBarline != null) {
            currentMeasure.leadingBarline = pendingLeadingBarline;
            pendingLeadingBarline = null;
        }
        if (!firstMeasureFlushed && lineMeasures.isEmpty()) {
            currentMeasure.attributes = Attributes.builder()
                    .divisions(AbcReader.DIVISIONS)
                    .keySignature(key)
                    .timeSignature(timeSignature)
                    .clef(clef)
                    .build();
            if (pendingTempo != null) {
                currentMeasure.elements.add(new Direction(pendingTempo,
                        com.sheetmusic4j.core.model.Placement.ABOVE));
                pendingTempo = null;
            }
        }
    }

    /** Close the current measure and add it to the line's queue. */
    private void closeMeasure() {
        if (currentMeasure == null) {
            return;
        }
        measureAccidentals.clear();
        // A barline with no preceding notes at the very start of the
        // tune (e.g. a decorative leading "[|", or a repeat-start "|:"
        // opening the whole part) is not itself an empty pickup measure
        // - drop it and let the next startMeasure() re-derive the same
        // opening attributes.
        boolean leadingDecorative = currentMeasure.elements.isEmpty()
                && lineMeasures.isEmpty() && !firstMeasureFlushed;
        if (!leadingDecorative && (!currentMeasure.elements.isEmpty() || currentMeasure.attributes != null)) {
            currentMeasure.preferSystemBreak |= lineBreakPending;
            lineBreakPending = false;
            lineMeasures.add(currentMeasure);
            measureNumber++;
        }
        currentMeasure = null;
    }

    /** Emit all measures buffered during the current music line. */
    private void commitLine() {
        for (PendingMeasure pm : lineMeasures) {
            Measure.Builder b = Measure.builder(pm.number);
            if (pm.attributes != null) {
                b.attributes(pm.attributes);
            }
            for (MusicElement el : pm.elements) {
                b.addElement(el);
            }
            if (pm.barline != null) {
                b.barline(pm.barline);
            }
            b.leadingBarline(pm.leadingBarline);
            if (pm.ending != null) {
                b.ending(pm.ending);
            }
            if (pm.sectionTitle != null) {
                b.sectionTitle(pm.sectionTitle);
            }
            b.forceSystemBreak(pm.forceSystemBreak);
            b.preferSystemBreak(pm.preferSystemBreak);
            part.addMeasure(b.build());
            firstMeasureFlushed = true;
        }
        lineMeasures.clear();
    }

    /**
     * Classify a captured bar-line token and apply its style/repeat to
     * the measure being closed. A bare "|:" has nothing to attach
     * trailing dots to (see {@link #pendingLeadingBarline}), so it only
     * sets a pending barline consumed by the next {@link #startMeasure()};
     * so does a "[|" opening the tune before any note.
     */
    private void applyBarToken(String token) {
        boolean tuneStart = currentMeasure.elements.isEmpty() && lineMeasures.isEmpty() && !firstMeasureFlushed;
        switch (token) {
            case "[|" -> {
                Barline heavyLight = new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.NONE);
                if (tuneStart) {
                    pendingLeadingBarline = heavyLight;
                } else {
                    currentMeasure.barline = heavyLight;
                }
            }
            case "||" -> currentMeasure.barline = new Barline(Barline.Style.DOUBLE, Barline.Repeat.NONE);
            case "|]" -> currentMeasure.barline = new Barline(Barline.Style.FINAL, Barline.Repeat.NONE);
            case ":|" -> currentMeasure.barline = new Barline(Barline.Style.FINAL, Barline.Repeat.BACKWARD);
            case "::" -> currentMeasure.barline = new Barline(Barline.Style.DOUBLE, Barline.Repeat.BOTH);
            case "|:" -> pendingLeadingBarline = new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.FORWARD);
            default -> {
                // "|" or an unrecognized run of bar punctuation: a plain
                // barline.
            }
        }
    }

    /** Mutable measure state accumulated during a music line. */
    private static final class PendingMeasure {
        final int number;
        Attributes attributes;
        final List<MusicElement> elements = new ArrayList<>();
        Barline barline;
        Barline leadingBarline;
        String ending;
        String sectionTitle;
        boolean forceSystemBreak;
        boolean preferSystemBreak;

        PendingMeasure(int number) {
            this.number = number;
        }
    }

    /**
     * A mid-tune K:/M: change must show up as a fresh {@code <attributes>}
     * block, same as MusicXML represents an attribute change mid-piece -
     * otherwise the new key/time signature is tracked in parser state but
     * never reaches the model. {@code currentMeasure} is always the
     * not-yet-populated measure this change applies to: {@link #startMeasure()}
     * already ran for it (from the previous line's closing barline) before
     * this field line is seen, same as the {@code T:} mid-tune handling
     * above mutates {@code currentMeasure} directly.
     */
    private void applyMidTuneAttributesChange() {
        if (currentMeasure == null) {
            return;
        }
        currentMeasure.attributes = Attributes.builder()
                .divisions(AbcReader.DIVISIONS)
                .keySignature(key)
                .timeSignature(timeSignature)
                .clef(clef)
                .build();
    }

    void applyMidTuneField(char field, String value) {
        switch (field) {
            case 'K' -> {
                KeySignature ks = AbcKey.parse(value);
                if (ks != null) {
                    this.key = ks;
                    applyMidTuneAttributesChange();
                }
            }
            case 'M' -> {
                TimeSignature ts = AbcReader.parseMeter(value);
                if (ts != null) {
                    this.timeSignature = ts;
                    applyMidTuneAttributesChange();
                }
            }
            case 'L' -> {
                Fraction f = AbcReader.parseUnitLength(value);
                if (f != null) {
                    this.unitLength = f;
                }
            }
            case 'Q' -> {
                DirectionType.Metronome m = AbcReader.parseTempo(value);
                if (m != null) {
                    pendingElements.add(new Direction(m, com.sheetmusic4j.core.model.Placement.ABOVE));
                }
            }
            case 'T' -> {
                // A mid-tune T: is a section title: displayed above the
                // system that starts with the current measure (already
                // open and still empty - T: only ever appears at a
                // measure boundary), forced onto a fresh row so the
                // title reads as a heading rather than floating over
                // mid-line content.
                if (!value.isBlank() && currentMeasure != null) {
                    currentMeasure.sectionTitle = value;
                    currentMeasure.forceSystemBreak = true;
                }
            }
            default -> {
                // ignored
            }
        }
    }

    /**
     * Put the syllables of a {@code w:} line under the notes of the music line before it. Each further
     * {@code w:} line of that music line is the next verse. Rests take no syllable.
     */
    void applyLyrics(String line) {
        if (line == null || line.isEmpty() || lyricNoteAnchors.isEmpty()) {
            return;
        }
        lyricVerse++;
        int idx = 0;
        int bar = 0;
        boolean inWord = false;
        for (String syllable : splitLyricSyllables(line)) {
            if (syllable.equals("|")) {
                while (bar < lyricBarStarts.size() && lyricBarStarts.get(bar) < idx) {
                    bar++;
                }
                if (bar < lyricBarStarts.size()) {
                    idx = lyricBarStarts.get(bar++);
                }
                continue;
            }
            if (idx >= lyricNoteAnchors.size()) {
                continue;
            }
            // '*' skips a note; '_' and a lone '-' hold the syllable over one.
            if (syllable.equals("*") || syllable.equals("_") || syllable.equals("-")) {
                idx++;
                continue;
            }
            boolean continues = syllable.endsWith("-");
            String text = continues ? syllable.substring(0, syllable.length() - 1) : syllable;
            Syllabic syllabic = continues
                    ? (inWord ? Syllabic.MIDDLE : Syllabic.BEGIN)
                    : (inWord ? Syllabic.END : Syllabic.SINGLE);
            inWord = continues;
            // An escaped hyphen is part of the text.
            text = text.replace(AbcReader.ESCAPED_HYPHEN, '-');
            Note replaced = attachLyric(lyricNoteAnchors.get(idx), new Lyric(text, syllabic, lyricVerse));
            replaceAnchor(idx, replaced);
            idx++;
        }
    }

    /** The syllables and control characters of a {@code w:} line; a continuing syllable ends in '-'. */
    private List<String> splitLyricSyllables(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int n = line.length();
        for (int i = 0; i < n; i++) {
            char c = line.charAt(i);
            if (c == ' ' || c == '\t') {
                flushSyllable(out, sb);
            } else if (c == '~') {
                // '~' is a hard space within a syllable in ABC lyrics.
                sb.append(' ');
            } else if (c == '\\' && i + 1 < n) {
                char escaped = line.charAt(++i);
                sb.append(escaped == '-' ? AbcReader.ESCAPED_HYPHEN : escaped);
            } else if (c == '-') {
                // Ends the syllable it follows; a further one holds over a note.
                sb.append('-');
                flushSyllable(out, sb);
            } else if (c == '_' || c == '|' || c == '*') {
                flushSyllable(out, sb);
                out.add(String.valueOf(c));
            } else {
                sb.append(c);
            }
        }
        flushSyllable(out, sb);
        return out;
    }

    private static void flushSyllable(List<String> out, StringBuilder syllable) {
        if (!syllable.isEmpty()) {
            out.add(syllable.toString());
            syllable.setLength(0);
        }
    }

    private Note attachLyric(Note note, Lyric lyric) {
        List<Lyric> merged = new ArrayList<>(note.lyrics());
        merged.add(lyric);
        return AbcReader.rebuildNote(note, b -> b.lyrics(merged));
    }

    private void replaceAnchor(int idx, Note replaced) {
        Note original = lyricNoteAnchors.get(idx);
        lyricNoteAnchors.set(idx, replaced);
        // Search across all pending measures for the original note
        // reference and substitute the rebuilt one. Lyric application
        // happens after the whole music line has been parsed, so the
        // target note may live in an earlier bar of the current line.
        if (replaceIn(pendingElements, original, replaced)) {
            return;
        }
        for (PendingMeasure pm : lineMeasures) {
            if (replaceIn(pm.elements, original, replaced)) {
                return;
            }
        }
    }

    private static boolean replaceIn(List<MusicElement> list, Note original, Note replaced) {
        for (int i = list.size() - 1; i >= 0; i--) {
            MusicElement el = list.get(i);
            if (el == original) {
                list.set(i, replaced);
                return true;
            }
            if (el instanceof Chord chord) {
                List<Note> notes = chord.notes();
                for (int j = 0; j < notes.size(); j++) {
                    if (notes.get(j) == original) {
                        List<Note> newNotes = new ArrayList<>(notes);
                        newNotes.set(j, replaced);
                        list.set(i, new Chord(newNotes));
                        return true;
                    }
                }
            }
        }
        return false;
    }

    void parseLine(String line) {
        // Committing any measures from the previous music line now (before
        // clearing anchors) means any pending w: line has already been
        // consumed via applyLyrics.
        commitLine();
        // A line of music is a line of the score, unless the previous one ended in a backslash.
        // The flag waits for the first measure with content: a line may open with a bar line.
        if (firstMeasureFlushed && !lineContinued && currentMeasure != null && currentMeasure.elements.isEmpty()) {
            lineBreakPending = true;
        }
        // Drop a trailing line-continuation backslash if present.
        String work = line;
        boolean continuesPrevious = lineContinued;
        lineContinued = work.endsWith("\\");
        if (lineContinued) {
            work = work.substring(0, work.length() - 1);
        }
        // Reset the lyric anchor list at the start of each music line so
        // a following w: line attaches only to notes on the current line.
        // A continued line is one line of music to the w: lines after it.
        if (!continuesPrevious) {
            lyricNoteAnchors.clear();
            lyricBarStarts.clear();
        }
        lyricVerse = 0;
        Line cur = new Line(work);
        while (cur.i < cur.n) {
            char c = cur.work.charAt(cur.i);
            if (c == '%') {
                break;
            }
            if (!readToken(cur, c)) {
                // Unknown character - skip conservatively.
                cur.i++;
            }
        }
        flushBeamGroup();
    }

    /** Reads the token starting at the cursor; false when none is recognised there. */
    private boolean readToken(Line cur, char c) {
        return handleWhitespace(cur, c)
                || handleBarLine(cur, c)
                || handleInlineField(cur, c)
                || handleEndingMarker(cur, c)
                || handleChordStart(cur, c)
                || handleChordEnd(cur, c)
                || handleTupletOrSlurStart(cur, c)
                || handleSlurEnd(cur, c)
                || handleGraceNotes(cur, c)
                || handleQuotedText(cur, c)
                || handleDecoration(cur, c)
                || handleShorthandDecoration(cur, c)
                || handleBrokenRhythm(cur, c)
                || handleTie(cur, c)
                || handleOverlay(cur, c)
                || handleBackslash(cur, c)
                || handleNote(cur, c);
    }

    /** The line of music being read: the text, the position in it, and whether a note was just read. */
    private static final class Line {
        final String work;
        final int n;
        int i;
        boolean lastWasNote;

        Line(String work) {
            this.work = work;
            this.n = work.length();
        }
    }

    private boolean handleWhitespace(Line cur, char c) {
        if (!(c == ' ' || c == '\t')) {
            return false;
        }
        // Whitespace is the primary ABC beam break: end whatever
        // beam group is in progress.
        cur.i++;
        cur.lastWasNote = false;
        flushBeamGroup();
        return true;
    }

    private boolean handleBarLine(Line cur, char c) {
        if (!(c == '|' || c == ':' || (c == '[' && cur.i + 1 < cur.n && cur.work.charAt(cur.i + 1) == '|'))) {
            return false;
        }
        // Bar line: '|', '||', '|]', '|:', ':|', '::', or a
        // decorative leading '[|' (thick-thin mark occasionally
        // used to open a tune) - never a chord, even though it
        // starts with '['.
        int j = cur.i;
        while (j < cur.n && (cur.work.charAt(j) == '|' || cur.work.charAt(j) == ':'
                || cur.work.charAt(j) == ']' || cur.work.charAt(j) == '[')) {
            // A '[' beyond the very first character could be an
            // inline field abutting the barline with no space
            // (e.g. "|[K:D]") - stop before swallowing it.
            // Nor the '[' of an ending, as in ":|[2".
            if (j > cur.i && cur.work.charAt(j) == '[' && (isInlineField(cur.work, j)
                    || j + 1 < cur.n && Character.isDigit(cur.work.charAt(j + 1)))) {
                break;
            }
            j++;
        }
        String token = cur.work.substring(cur.i, j);
        // A first/second-ending number immediately follows some
        // bar tokens (e.g. "|1", ":|2") with no separating space.
        int k = j;
        while (k < cur.n && Character.isDigit(cur.work.charAt(k))) {
            k++;
        }
        String endingLabel = k > j ? cur.work.substring(j, k) : null;
        closeChordIfOpen();
        flushBeamGroup();
        applyBarToken(token);
        lyricBarStarts.add(lyricNoteAnchors.size());
        // A bar in the middle of a body closes the current
        // measure and starts a new one.
        closeMeasure();
        // Any bar line but a plain one closes a first or second ending.
        if (!"|".equals(token)) {
            currentEndingLabel = null;
        }
        if (endingLabel != null) {
            currentEndingLabel = endingLabel;
        }
        startMeasure();
        cur.lastWasNote = false;
        cur.i = k;
        return true;
    }

    private boolean handleInlineField(Line cur, char c) {
        if (!(c == '[' && isInlineField(cur.work, cur.i))) {
            return false;
        }
        // Inline field like [K:...], [M:...], [L:...], [Q:...]
        int close = cur.work.indexOf(']', cur.i);
        if (close < 0) {
            cur.i = cur.n;
            return true;
        }
        String content = cur.work.substring(cur.i + 1, close);
        if (content.length() >= 2 && content.charAt(1) == ':') {
            applyMidTuneField(content.charAt(0), content.substring(2).trim());
        }
        cur.i = close + 1;
        cur.lastWasNote = false;
        return true;
    }

    private boolean handleEndingMarker(Line cur, char c) {
        if (!(c == '[' && cur.i + 1 < cur.n && Character.isDigit(cur.work.charAt(cur.i + 1)))) {
            return false;
        }
        // A first/second-ending marker ("[1", "[2", ...) landing
        // at the start of a fresh line, with no preceding bar
        // token on this same line for the bar-line scan above to
        // fuse it with (the usual case, e.g. "...D2:|[1 ...", is
        // already handled there). currentMeasure was already
        // started - by the previous line's closing bar - and
        // stamped with the *previous* ending label before this
        // marker was seen, so it needs updating directly too, not
        // just currentEndingLabel for measures still to come.
        int j = cur.i + 1;
        while (j < cur.n && Character.isDigit(cur.work.charAt(j))) {
            j++;
        }
        currentEndingLabel = cur.work.substring(cur.i + 1, j);
        if (currentMeasure != null) {
            currentMeasure.ending = currentEndingLabel;
        }
        cur.i = j;
        cur.lastWasNote = false;
        return true;
    }

    private boolean handleChordStart(Line cur, char c) {
        if (!(c == '[')) {
            return false;
        }
        // Start of a chord.
        closeChordIfOpen();
        inChord = true;
        chordNotes.clear();
        cur.i++;
        return true;
    }

    private boolean handleChordEnd(Line cur, char c) {
        if (!(c == ']')) {
            return false;
        }
        // "[CEG]4": a length after the chord applies to all of its notes.
        AbcNoteLength.Parsed length = AbcNoteLength.parseSuffix(cur.work, cur.i + 1);
        if (inChord) {
            scaleChord(length.multiplier());
        }
        closeChordIfOpen();
        cur.i += 1 + length.consumed();
        cur.lastWasNote = false;
        return true;
    }

    private boolean handleTupletOrSlurStart(Line cur, char c) {
        if (c != '(') {
            return false;
        }
        // A tuplet "(3", "(2:3" or "(3:2:6", or else a slur "(".
        if (cur.i + 1 < cur.n && Character.isDigit(cur.work.charAt(cur.i + 1))) {
            startTuplet(cur);
            return true;
        }
        slurDepth++;
        // Attach the slur start to the next emitted note by remembering depth changes per note.
        pendingSlurStart = true;
        cur.i++;
        return true;
    }

    /** A number read from a line and the position after it; the value is -1 when no digit was there. */
    private record Number(int value, int end) {
    }

    private static Number numberAt(String text, int from) {
        int end = from;
        int value = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            value = value * 10 + (text.charAt(end) - '0');
            end++;
        }
        return new Number(end > from ? value : -1, end);
    }

    /** {@code (p:q:r}: p notes in the time of q (a default for the meter), over the next r notes. */
    private void startTuplet(Line cur) {
        Number actualNumber = numberAt(cur.work, cur.i + 1);
        int actual = actualNumber.value();
        int normal = defaultNormalNotes(actual, timeSignature);
        int count = actual;
        int j = actualNumber.end();
        if (j < cur.n && cur.work.charAt(j) == ':') {
            Number second = numberAt(cur.work, j + 1);
            j = second.end();
            normal = second.value() >= 0 ? second.value() : normal;
            if (j < cur.n && cur.work.charAt(j) == ':') {
                Number third = numberAt(cur.work, j + 1);
                j = third.end();
                count = third.value() >= 0 ? third.value() : count;
            }
        }
        tupletActualNotes = actual;
        tupletNormalNotes = normal;
        tupletCountRemaining = count;
        tupletStartPending = true;
        tupletBracket = !tupletRunBeamsCleanly(cur.work, j, count);
        tupletNumberCounter++;
        currentTupletNumber = tupletNumberCounter;
        cur.i = j;
    }

    private boolean handleSlurEnd(Line cur, char c) {
        if (!(c == ')')) {
            return false;
        }
        if (slurDepth > 0) {
            slurDepth--;
            // Retroactively attach the slur stop to the last
            // emitted note (ABC convention: ')' closes the slur
            // that ends on the note immediately preceding it).
            setLastNoteSlurStop();
        }
        cur.i++;
        return true;
    }

    private boolean handleGraceNotes(Line cur, char c) {
        if (!(c == '{')) {
            return false;
        }
        // Grace notes: one or more small ornamental pitches
        // played before the next real note. Captured as plain
        // pitches (their own length markers are ignored - grace
        // notes always render as small flagged/beamed eighths)
        // and attached to whichever note is emitted next.
        int close = cur.work.indexOf('}', cur.i);
        String content = close < 0 ? cur.work.substring(cur.i + 1) : cur.work.substring(cur.i + 1, close);
        pendingGraceNotes.clear();
        int gi = 0;
        int gn = content.length();
        while (gi < gn) {
            char gc = content.charAt(gi);
            if (isNoteStartChar(gc)) {
                ParsedNote parsed = parseNote(content, gi);
                gi = parsed.consumed;
                if (!parsed.isRest) {
                    pendingGraceNotes.add(new Pitch(parsed.step, parsed.octave, parsed.alter));
                }
            } else {
                gi++;
            }
        }
        cur.i = close < 0 ? cur.n : close + 1;
        return true;
    }

    private boolean handleQuotedText(Line cur, char c) {
        if (!(c == '"')) {
            return false;
        }
        // Guitar chord symbol (e.g. "Gm7") or a positioned
        // annotation string (e.g. "^fine", free text).
        int close = cur.work.indexOf('"', cur.i + 1);
        String content = close < 0 ? cur.work.substring(cur.i + 1) : cur.work.substring(cur.i + 1, close);
        Harmony harmony = AbcReader.parseChordSymbol(content);
        if (harmony != null) {
            pendingElements.add(harmony);
        } else if (content.length() > 1 && "^_<>@".indexOf(content.charAt(0)) >= 0) {
            // '_' places the words below the staff; we have no left or right of a note.
            pendingElements.add(new Direction(
                    new DirectionType.Words(content.substring(1), false, false),
                    content.charAt(0) == '_' ? Placement.BELOW : Placement.ABOVE));
        }
        cur.i = close < 0 ? cur.n : close + 1;
        return true;
    }

    private boolean handleDecoration(Line cur, char c) {
        if (!(c == '!' || c == '+')) {
            return false;
        }
        // Decoration wrapped in the same delimiter.
        int close = cur.work.indexOf(c, cur.i + 1);
        if (close >= 0) {
            Articulation decoration = switch (cur.work.substring(cur.i + 1, close)) {
                case "fermata" -> Articulation.FERMATA;
                case "tenuto" -> Articulation.TENUTO;
                case "accent", ">", "emphasis" -> Articulation.ACCENT;
                case "wedge" -> Articulation.STACCATISSIMO;
                case "^", "marcato" -> Articulation.MARCATO;
                default -> null;
            };
            DirectionType direction = AbcReader.directionDecoration(cur.work.substring(cur.i + 1, close));
            if (direction != null) {
                pendingElements.add(new Direction(direction,
                        com.sheetmusic4j.core.model.Placement.DEFAULT));
            }
            if (decoration != null) {
                pendingArticulations.add(decoration);
            }
        }
        cur.i = close < 0 ? cur.n : close + 1;
        return true;
    }

    private boolean handleShorthandDecoration(Line cur, char c) {
        if (!(c == '.' || c == '~' || c == 'H' || c == 'L' || c == 'M' || c == 'O' || c == 'P' || c == 'R' || c == 'S' || c == 'T' || c == 'u' || c == 'v')) {
            return false;
        }
        // ABC shorthand decorations attached to the following
        // note. Only consume when clearly a decoration prefix
        // (single char followed by a note letter or accidental).
        // Beware: capital A-G are note letters — do NOT skip those.
        // '.', '~', 'u', 'v', 'H' map to a known Articulation; L, M,
        // O, P, R, S, T are legacy decorations with no model
        // representation yet and are just consumed. We check the
        // next char: if it's a note letter/accidental/octave-mark,
        // we treat as a decoration; otherwise fall through so
        // unrelated characters aren't lost.
        if (cur.i + 1 < cur.n && isNoteStartChar(cur.work.charAt(cur.i + 1))) {
            Articulation articulation = switch (c) {
                case '.' -> Articulation.STACCATO;
                case '~' -> Articulation.ROLL;
                case 'v' -> Articulation.DOWN_BOW;
                case 'u' -> Articulation.UP_BOW;
                case 'H' -> Articulation.FERMATA;
                default -> null;
            };
            if (articulation != null) {
                pendingArticulations.add(articulation);
            }
            cur.i++;
            return true;
        }
        return false;
    }

    private boolean handleBrokenRhythm(Line cur, char c) {
        if (!(c == '>' || c == '<')) {
            return false;
        }
        // Broken rhythm applied to the just-emitted note and the
        // next note. Repeating the marker (">>", "<<<", ...)
        // double/triple-dots instead of just single-dotting, so
        // count the run of identical markers and apply the
        // compound ratio once rather than the single-dot ratio
        // once per character.
        char marker = c;
        int j = cur.i;
        while (j < cur.n && cur.work.charAt(j) == marker) {
            j++;
        }
        int count = Math.min(j - cur.i, 20);
        if (cur.lastWasNote) {
            long pow = 1L << count;
            Fraction longer = Fraction.of(2 * pow - 1, pow);
            Fraction shorter = Fraction.of(1, pow);
            if (marker == '>') {
                applyBrokenRhythmLeft(longer);
                nextLengthMultiplier = shorter;
            } else {
                applyBrokenRhythmLeft(shorter);
                nextLengthMultiplier = longer;
            }
        }
        cur.i = j;
        return true;
    }

    private boolean handleTie(Line cur, char c) {
        if (!(c == '-')) {
            return false;
        }
        // Tie start on the previously emitted note.
        if (cur.lastWasNote) {
            setLastNoteTieStart();
        }
        cur.i++;
        tieToNext = true;
        return true;
    }

    private boolean handleOverlay(Line cur, char c) {
        if (!(c == '&')) {
            return false;
        }
        // Voice overlay — MVP treats as end-of-line and continues
        // in the same measure. Consume.
        cur.i++;
        return true;
    }

    private boolean handleBackslash(Line cur, char c) {
        if (!(c == '\\')) {
            return false;
        }
        cur.i++;
        return true;
    }

    private boolean handleNote(Line cur, char c) {
        if (!(isNoteStartChar(c) || c == 'z' || c == 'x' || c == 'Z' || c == 'X')) {
            return false;
        }
        ParsedNote parsed = parseNote(cur.work, cur.i);
        cur.i = parsed.consumed;
        if (parsed.isRest) {
            emitRest(parsed);
            // A rest breaks the beam group it interrupts.
            flushBeamGroup();
        } else {
            emitNote(parsed);
        }
        cur.lastWasNote = true;
        return true;
    }


    private boolean pendingSlurStart;

    private final List<Articulation> pendingArticulations = new ArrayList<>();

    private static boolean isInlineField(String line, int at) {
        // Detects [X:...] where X is a single ASCII letter and ':' follows.
        if (at + 2 >= line.length()) {
            return false;
        }
        char c = line.charAt(at + 1);
        if (line.charAt(at + 2) != ':') {
            return false;
        }
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isNoteStartChar(char c) {
        return (c >= 'A' && c <= 'G') || (c >= 'a' && c <= 'g')
                || c == '^' || c == '_' || c == '=';
    }

    /**
     * Side-effect-free lookahead: whether the next {@code count} note
     * tokens starting at {@code from} form one unbroken run - no
     * whitespace, barline, or rest between them - so the beam grouping
     * logic (whitespace/rest flush the beam) will draw them as a single
     * beamed group. Matches the ABC/notation convention of showing just
     * the tuplet number over an already-beamed group, and a full
     * bracket only when the beam wouldn't otherwise make the grouping
     * clear.
     */
    private static boolean tupletRunBeamsCleanly(String line, int from, int count) {
        int i = from;
        int n = line.length();
        int found = 0;
        while (i < n && found < count) {
            char c = line.charAt(i);
            if (c == ' ' || c == '\t' || c == '|' || c == ':' || c == '[' || c == ']'
                    || c == 'z' || c == 'x' || c == 'Z' || c == 'X') {
                return false;
            }
            if (isNoteStartChar(c)) {
                int consumed = skipNoteToken(line, i);
                if (consumed == i) {
                    return false;
                }
                i = consumed;
                found++;
                continue;
            }
            if (c == '{') {
                int close = line.indexOf('}', i);
                i = close < 0 ? n : close + 1;
            } else if (c == '"') {
                int close = line.indexOf('"', i + 1);
                i = close < 0 ? n : close + 1;
            } else if (c == '!' || c == '+') {
                int close = line.indexOf(c, i + 1);
                i = close < 0 ? n : close + 1;
            } else {
                i++;
            }
        }
        return found >= count;
    }

    /** Side-effect-free scan over one note token's accidental/letter/octave/length span. */
    private static int skipNoteToken(String line, int start) {
        int i = start;
        int n = line.length();
        while (i < n && (line.charAt(i) == '^' || line.charAt(i) == '_' || line.charAt(i) == '=')) {
            i++;
        }
        if (i >= n || !Character.isLetter(line.charAt(i))) {
            return start;
        }
        i++;
        while (i < n && (line.charAt(i) == '\'' || line.charAt(i) == ',')) {
            i++;
        }
        AbcNoteLength.Parsed p = AbcNoteLength.parseSuffix(line, i);
        return i + p.consumed();
    }

    /** All data captured for a single ABC note or rest token. */
    private static final class ParsedNote {
        Step step;
        int octave;
        int alter;
        boolean explicitAccidental;
        Fraction length;
        boolean isRest;
        boolean isInvisibleRest;
        boolean isMeasureRest;
        int consumed;
    }

    private ParsedNote parseNote(String line, int start) {
        ParsedNote out = new ParsedNote();
        int i = start;
        int n = line.length();

        // Accidental prefix: ^, ^^, =, _, __
        int alter = 0;
        boolean hasAccidental = false;
        while (i < n) {
            char c = line.charAt(i);
            if (c == '^') {
                alter += 1;
                hasAccidental = true;
                i++;
            } else if (c == '_') {
                alter -= 1;
                hasAccidental = true;
                i++;
            } else if (c == '=') {
                alter = 0;
                hasAccidental = true;
                i++;
            } else {
                break;
            }
        }
        if (i >= n) {
            out.consumed = i;
            return out;
        }
        char letter = line.charAt(i);
        i++;

        if (letter == 'z' || letter == 'x') {
            out.isRest = true;
            out.isInvisibleRest = letter == 'x';
            AbcNoteLength.Parsed p = AbcNoteLength.parseSuffix(line, i);
            i += p.consumed();
            out.length = p.multiplier();
            out.consumed = i;
            return out;
        }
        if (letter == 'Z' || letter == 'X') {
            // Whole-measure rest (Z), possibly repeated (Z2 = 2 measures).
            out.isRest = true;
            out.isInvisibleRest = letter == 'X';
            out.isMeasureRest = true;
            AbcNoteLength.Parsed p = AbcNoteLength.parseSuffix(line, i);
            i += p.consumed();
            // For simplicity multiply the multiplier by the number of
            // measures the rest spans in the numerator; downstream we
            // convert this to full-measure durations.
            out.length = p.multiplier();
            out.consumed = i;
            return out;
        }

        Step step;
        int octave;
        if (letter >= 'A' && letter <= 'G') {
            step = Step.valueOf(String.valueOf(letter));
            octave = 4;
        } else if (letter >= 'a' && letter <= 'g') {
            step = Step.valueOf(String.valueOf(Character.toUpperCase(letter)));
            octave = 5;
        } else {
            // Unknown letter — treat as rest to keep parser moving.
            out.isRest = true;
            out.length = Fraction.of(1, 1);
            out.consumed = i;
            return out;
        }

        // Octave marks: ' raises, , lowers (only immediately after letter).
        while (i < n) {
            char c = line.charAt(i);
            if (c == '\'') {
                octave++;
                i++;
            } else if (c == ',') {
                octave--;
                i++;
            } else {
                break;
            }
        }

        AbcNoteLength.Parsed p = AbcNoteLength.parseSuffix(line, i);
        i += p.consumed();

        if (!hasAccidental) {
            // Resolve alteration from measure carry, then key signature.
            String carryKey = step.name() + octave;
            Integer carry = measureAccidentals.get(carryKey);
            if (carry != null) {
                alter = carry;
            } else {
                alter = this.key.alter(step);
            }
        } else {
            // Remember the explicit accidental for subsequent notes in
            // this measure (same letter + octave).
            measureAccidentals.put(step.name() + octave, alter);
        }

        out.step = step;
        out.octave = octave;
        out.alter = alter;
        out.explicitAccidental = hasAccidental;
        out.length = p.multiplier();
        out.consumed = i;
        return out;
        }

    private void emitRest(ParsedNote parsed) {
        Fraction m = parsed.length;
        if (parsed.isMeasureRest) {
            // Full-measure rest — one measure per unit of the numerator (denominator
            // ignored). Emit that many measures, each holding one measure-long
            // rest, but at minimum one.
            int measures = (int) Math.max(1, m.numerator());
            for (int k = 0; k < measures; k++) {
                Rest rest = Rest.builder()
                        .duration(measureDuration())
                        .type(NoteType.WHOLE)
                        .visible(!parsed.isInvisibleRest)
                        .build();
                pendingElements.add(rest);
                if (k < measures - 1) {
                    closeMeasure();
                    startMeasure();
                }
            }
            return;
        }
        Fraction effective = m;
        if (nextLengthMultiplier != null) {
            effective = effective.times(nextLengthMultiplier);
            nextLengthMultiplier = null;
        }
        // The written length determines the displayed rest type/dots; a
        // tuplet's ratio only scales the *sounding* duration used for
        // timing (see emitNote for the matching note-side fix), it does
        // not change how the rest is notated.
        Duration writtenDuration = toDuration(effective);
        if (tupletCountRemaining > 0) {
            effective = effective.times(Fraction.of(tupletNormalNotes, tupletActualNotes));
        }
        Duration duration = toDuration(effective);
        Rest.Builder rb = Rest.builder().duration(duration).visible(!parsed.isInvisibleRest);
        setTypeAndDots(rb, writtenDuration);
        pendingElements.add(rb.build());
    }

    private void emitNote(ParsedNote parsed) {
        Fraction m = parsed.length;
        if (nextLengthMultiplier != null) {
            m = m.times(nextLengthMultiplier);
            nextLengthMultiplier = null;
        }
        // The written length determines the displayed notehead type/dots;
        // a tuplet's ratio only scales the *sounding* duration used for
        // timing, it does not change how the note is notated (a "2 in
        // the time of 3" tuplet still shows plain eighth noteheads, not
        // dotted ones, even though 2/3 of an eighth happens to equal a
        // dotted eighth's duration).
        Duration writtenDuration = toDuration(m);
        TimeModification timeMod = null;
        List<Tuplet> tuplets = new ArrayList<>();
        if (tupletCountRemaining > 0) {
            m = m.times(Fraction.of(tupletNormalNotes, tupletActualNotes));
            timeMod = new TimeModification(tupletActualNotes, tupletNormalNotes);
            if (tupletStartPending) {
                tuplets.add(new Tuplet(currentTupletNumber, Tuplet.Type.START, tupletBracket));
                tupletStartPending = false;
            }
            if (tupletCountRemaining == 1) {
                tuplets.add(new Tuplet(currentTupletNumber, Tuplet.Type.STOP, tupletBracket));
            }
            // A chord is one member of the tuplet, counted when it closes.
            if (!inChord) {
                tupletCountRemaining--;
            }
        }
        Duration duration = toDuration(m);
        Pitch pitch = new Pitch(parsed.step, parsed.octave, parsed.alter);
        Note.Builder b = Note.builder()
                .pitch(pitch)
                .duration(duration);
        setTypeAndDots(b, writtenDuration);
        if (parsed.explicitAccidental) {
            b.displayedAccidental(Accidental.fromAlter(parsed.alter));
        }
        if (timeMod != null) {
            b.timeModification(timeMod);
            for (Tuplet t : tuplets) {
                b.addTuplet(t);
            }
        }
        if (tieToNext) {
            b.tieStop(true);
            tieToNext = false;
        }
        if (pendingSlurStart) {
            b.addSlur(new Slur(1, Slur.Type.START, com.sheetmusic4j.core.model.Placement.DEFAULT));
            pendingSlurStart = false;
        }
        if (!pendingArticulations.isEmpty()) {
            for (Articulation articulation : pendingArticulations) {
                b.addArticulation(articulation);
            }
            pendingArticulations.clear();
        }
        if (!inChord && !pendingGraceNotes.isEmpty()) {
            b.graceNotes(pendingGraceNotes);
            pendingGraceNotes.clear();
        }
        Note note = b.build();
        if (inChord) {
            chordNotes.add(note);
        } else {
            pendingElements.add(note);
            lyricNoteAnchors.add(note);
            addToBeamGroup(note);
        }
    }

    private void scaleChord(Fraction multiplier) {
        chordNotes.replaceAll(note -> {
            Duration sounding = scale(note.duration(), multiplier);
            // Type and dots show the written length, which a tuplet does not shorten.
            Duration written = note.timeModification()
                    .map(t -> scale(sounding, Fraction.of(t.actualNotes(), t.normalNotes())))
                    .orElse(sounding);
            return AbcReader.rebuildNote(note, b -> {
                b.duration(sounding);
                setTypeAndDots(b, written);
            });
        });
    }

    private void closeChordIfOpen() {
        if (!inChord) {
            return;
        }
        inChord = false;
        if (chordNotes.isEmpty()) {
            return;
        }
        if (tupletCountRemaining > 0) {
            tupletCountRemaining--;
        }
        if (chordNotes.size() == 1) {
            Note only = chordNotes.get(0);
            pendingElements.add(only);
            lyricNoteAnchors.add(only);
            addToBeamGroup(only);
        } else {
            Chord chord = new Chord(chordNotes);
            pendingElements.add(chord);
            lyricNoteAnchors.add(chordNotes.get(0));
            // MusicXML tags exactly one representative note per chord
            // with <beam> data (see Engraver#placeElement); mirror that
            // here by beaming only the chord's first note.
            addToBeamGroup(chordNotes.get(0));
        }
        chordNotes.clear();
    }

    private void applyBrokenRhythmLeft(Fraction mul) {
        // Find the last emitted note/rest and rescale its duration.
        for (int i = pendingElements.size() - 1; i >= 0; i--) {
            MusicElement el = pendingElements.get(i);
            if (el instanceof Note note) {
                Duration scaled = scale(note.duration(), mul);
                Note replaced = AbcReader.rebuildNote(note, nb -> {
                    nb.duration(scaled);
                    setTypeAndDots(nb, scaled);
                });
                pendingElements.set(i, replaced);
                updateBeamGroupReference(note, replaced);
                // Update lyric anchor too if the same note reference.
                for (int j = 0; j < lyricNoteAnchors.size(); j++) {
                    if (lyricNoteAnchors.get(j) == note) {
                        lyricNoteAnchors.set(j, replaced);
                    }
                }
                return;
            }
            if (el instanceof Rest rest) {
                Duration scaled = scale(rest.duration(), mul);
                Rest.Builder rb = Rest.builder().duration(scaled).visible(rest.visible());
                setTypeAndDots(rb, scaled);
                pendingElements.set(i, rb.build());
                return;
            }
            if (el instanceof Chord chord) {
                List<Note> newNotes = new ArrayList<>();
                for (Note note : chord.notes()) {
                    Duration scaled = scale(note.duration(), mul);
                    newNotes.add(AbcReader.rebuildNote(note, nb -> {
                        nb.duration(scaled);
                        setTypeAndDots(nb, scaled);
                    }));
                }
                pendingElements.set(i, new Chord(newNotes));
                if (!chord.notes().isEmpty()) {
                    updateBeamGroupReference(chord.notes().get(0), newNotes.get(0));
                }
                return;
            }
        }
    }

    /**
     * Add a note to the beam group in progress, or flush the group first
     * if the note is too long to beam (a quarter note or longer).
     */
    private void addToBeamGroup(Note note) {
        if (beamLevelsFor(note.type()) >= 1) {
            beamGroup.add(note);
        } else {
            flushBeamGroup();
        }
    }

    /** Keep the beam group's reference in sync after a note is rebuilt in place. */
    private void updateBeamGroupReference(Note original, Note replaced) {
        if (!beamGroup.isEmpty() && beamGroup.get(beamGroup.size() - 1) == original) {
            beamGroup.set(beamGroup.size() - 1, replaced);
        }
    }

    /**
     * Turn the accumulated beam group into {@link Beam} entries and
     * splice the rebuilt notes back into {@code pendingElements}. A
     * group of fewer than two notes is left unbeamed (a lone eligible
     * note just gets a flag).
     *
     * <p>Beam levels follow the same convention as MusicXML {@code
     * <beam number="N">}: level 1 is the primary beam spanning the whole
     * group, level 2 the secondary beam needed by sixteenths, etc. A
     * note needing a level that a neighbour doesn't gets a hook instead
     * of a shared beam segment for that level.
     */
    private void flushBeamGroup() {
        int size = beamGroup.size();
        if (size < 2) {
            beamGroup.clear();
            return;
        }
        int[] levels = new int[size];
        int maxLevel = 0;
        for (int i = 0; i < size; i++) {
            levels[i] = beamLevelsFor(beamGroup.get(i).type());
            maxLevel = Math.max(maxLevel, levels[i]);
        }
        List<List<Beam>> perNoteBeams = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            perNoteBeams.add(new ArrayList<>());
        }
        for (int level = 1; level <= maxLevel; level++) {
            addBeamLevelRuns(levels, level, perNoteBeams);
        }
        for (int i = 0; i < size; i++) {
            List<Beam> beams = perNoteBeams.get(i);
            if (beams.isEmpty()) {
                continue;
            }
            Note original = beamGroup.get(i);
            Note replaced = AbcReader.rebuildNote(original, nb -> nb.beams(beams));
            if (replaceIn(pendingElements, original, replaced)) {
                for (int j = 0; j < lyricNoteAnchors.size(); j++) {
                    if (lyricNoteAnchors.get(j) == original) {
                        lyricNoteAnchors.set(j, replaced);
                    }
                }
            }
        }
        beamGroup.clear();
    }

    /** Assign one beam level's BEGIN/CONTINUE/END runs (or hooks for isolated notes). */
    private static void addBeamLevelRuns(int[] levels, int level, List<List<Beam>> perNoteBeams) {
        int size = levels.length;
        int i = 0;
        while (i < size) {
            if (levels[i] < level) {
                i++;
                continue;
            }
            int start = i;
            int end = i;
            while (end + 1 < size && levels[end + 1] >= level) {
                end++;
            }
            if (end > start) {
                perNoteBeams.get(start).add(new Beam(level, Beam.State.BEGIN));
                for (int k = start + 1; k < end; k++) {
                    perNoteBeams.get(k).add(new Beam(level, Beam.State.CONTINUE));
                }
                perNoteBeams.get(end).add(new Beam(level, Beam.State.END));
            } else {
                boolean hasPrevInGroup = start > 0;
                Beam.State hookState = hasPrevInGroup ? Beam.State.BACKWARD_HOOK : Beam.State.FORWARD_HOOK;
                perNoteBeams.get(start).add(new Beam(level, hookState));
            }
            i = end + 1;
        }
    }

    private void setLastNoteSlurStop() {
        for (int i = pendingElements.size() - 1; i >= 0; i--) {
            MusicElement el = pendingElements.get(i);
            if (el instanceof Note note) {
                Note replaced = AbcReader.rebuildNote(note, nb -> nb.addSlur(
                        new Slur(1, Slur.Type.STOP, com.sheetmusic4j.core.model.Placement.DEFAULT)));
                pendingElements.set(i, replaced);
                updateBeamGroupReference(note, replaced);
                for (int j = 0; j < lyricNoteAnchors.size(); j++) {
                    if (lyricNoteAnchors.get(j) == note) {
                        lyricNoteAnchors.set(j, replaced);
                    }
                }
                return;
            }
            if (el instanceof Chord chord) {
                List<Note> newNotes = new ArrayList<>();
                Note first = chord.notes().get(0);
                for (int k = 0; k < chord.notes().size(); k++) {
                    Note note = chord.notes().get(k);
                    if (k == 0) {
                        newNotes.add(AbcReader.rebuildNote(note, nb -> nb.addSlur(
                                new Slur(1, Slur.Type.STOP, com.sheetmusic4j.core.model.Placement.DEFAULT))));
                    } else {
                        newNotes.add(note);
                    }
                    // reference first only
                    if (note != first) {
                        // keep other notes as-is
                    }
                }
                pendingElements.set(i, new Chord(newNotes));
                return;
            }
        }
    }

    private void setLastNoteTieStart() {
        for (int i = pendingElements.size() - 1; i >= 0; i--) {
            MusicElement el = pendingElements.get(i);
            if (el instanceof Note note) {
                Note replaced = AbcReader.rebuildNote(note, nb -> nb.tieStart(true));
                pendingElements.set(i, replaced);
                updateBeamGroupReference(note, replaced);
                for (int j = 0; j < lyricNoteAnchors.size(); j++) {
                    if (lyricNoteAnchors.get(j) == note) {
                        lyricNoteAnchors.set(j, replaced);
                    }
                }
                return;
            }
            if (el instanceof Chord chord) {
                List<Note> newNotes = new ArrayList<>();
                for (Note note : chord.notes()) {
                    newNotes.add(AbcReader.rebuildNote(note, nb -> nb.tieStart(true)));
                }
                pendingElements.set(i, new Chord(newNotes));
                return;
            }
        }
    }

    private Duration toDuration(Fraction m) {
        // quarters = m * 4 * unit
        // value = quarters * AbcReader.DIVISIONS
        long numerator = m.numerator() * 4L * unitLength.numerator() * AbcReader.DIVISIONS;
        long denominator = m.denominator() * unitLength.denominator();
        long value = numerator / denominator;
        if (value <= 0) {
            value = 1;
        }
        return new Duration((int) value, AbcReader.DIVISIONS);
    }

    private Duration measureDuration() {
        long value = Math.round(timeSignature.measureLengthInQuarters() * AbcReader.DIVISIONS);
        return new Duration((int) Math.max(1, value), AbcReader.DIVISIONS);
    }

    private static Duration scale(Duration d, Fraction m) {
        long v = d.value() * m.numerator() / m.denominator();
        return new Duration((int) Math.max(1, v), d.divisions());
    }

    private static int defaultNormalNotes(int actual, TimeSignature ts) {
        // ABC default (per spec): (2 in triple time, 3 in duple)
        // (2 → 3, (3 → 2, (4 → 3, (5 → n, (6 → 2, (7 → n, (8 → 3, (9 → n
        boolean compound = ts != null && (ts.beats() % 3 == 0 && ts.beats() > 3);
        return switch (actual) {
            case 2 -> 3;
            case 3 -> 2;
            case 4 -> 3;
            case 6 -> 2;
            case 8 -> 3;
            case 5, 7, 9 -> compound ? 3 : 2;
            default -> 2;
        };
    }

    /**
     * Number of beam lines a note of this type needs (1 for an eighth, 2
     * for a sixteenth, ...); {@code 0} for a quarter note or longer,
     * meaning it cannot be part of a beamed group at all.
     */
    private static int beamLevelsFor(NoteType type) {
        int diff = type.ordinal() - NoteType.EIGHTH.ordinal();
        return diff >= 0 ? diff + 1 : 0;
    }

    /** The written note type and dot count closest to a duration expressed in quarters. */
    private record TypeAndDots(NoteType type, int dots) {
    }

    /**
     * Picks the (type, dots) pair whose value is closest to {@code
     * quarters}, checking up to 3 dots per candidate type. Unlike
     * {@link NoteType#fromQuarterValue}, this accounts for dots so a
     * dotted eighth is reported as {@code (EIGHTH, 1)} rather than the
     * dot-less closest type.
     */
    private static TypeAndDots typeAndDotsFor(double quarters) {
        NoteType bestType = NoteType.QUARTER;
        int bestDots = 0;
        double bestDiff = Double.MAX_VALUE;
        for (NoteType type : NoteType.values()) {
            double value = type.quarterValue();
            for (int dots = 0; dots <= 3; dots++) {
                double diff = Math.abs(value - quarters);
                if (diff < bestDiff - 1e-9) {
                    bestDiff = diff;
                    bestType = type;
                    bestDots = dots;
                }
                value += type.quarterValue() / (1 << (dots + 1));
            }
        }
        return new TypeAndDots(bestType, bestDots);
    }

    private static void setTypeAndDots(Note.Builder b, Duration duration) {
        TypeAndDots td = typeAndDotsFor(duration.inQuarters());
        b.type(td.type()).dots(td.dots());
    }

    private static void setTypeAndDots(Rest.Builder b, Duration duration) {
        TypeAndDots td = typeAndDotsFor(duration.inQuarters());
        b.type(td.type()).dots(td.dots());
    }
}
