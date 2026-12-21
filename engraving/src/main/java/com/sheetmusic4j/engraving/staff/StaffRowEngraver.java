package com.sheetmusic4j.engraving.staff;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.engraving.analysis.PartInfo;
import com.sheetmusic4j.engraving.analysis.ScoreAnalysis;
import com.sheetmusic4j.engraving.glyph.Glyph;
import com.sheetmusic4j.engraving.glyph.GlyphMapper;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.KeySignatureLayout;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.MeasureLayout;
import com.sheetmusic4j.engraving.layout.NoteAnchor;
import com.sheetmusic4j.engraving.layout.StaffLayout;
import com.sheetmusic4j.engraving.placement.GlyphPlacement;
import com.sheetmusic4j.engraving.placement.GraceNotePlacement;
import com.sheetmusic4j.engraving.placement.StemPlacement;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import com.sheetmusic4j.engraving.spacing.MeasureColumns;
import com.sheetmusic4j.engraving.spacing.MeasureStart;
import com.sheetmusic4j.engraving.staff.StemPlan.Stem;

import static com.sheetmusic4j.engraving.glyph.GlyphMapper.articulationGlyph;
import static com.sheetmusic4j.engraving.glyph.GlyphMapper.clefGlyph;
import static com.sheetmusic4j.engraving.glyph.GlyphMapper.flagGlyph;
import static com.sheetmusic4j.engraving.glyph.GlyphMapper.noteheadGlyph;
import static com.sheetmusic4j.engraving.glyph.GlyphMapper.restGlyph;
import static com.sheetmusic4j.engraving.staff.StaffGeometry.clefAnchorLineIndex;
import static com.sheetmusic4j.engraving.staff.StaffGeometry.noteheadHalfWidth;
import static com.sheetmusic4j.engraving.staff.StaffGeometry.restStaffStep;
import static com.sheetmusic4j.engraving.staff.StaffGeometry.staffStep;

/**
 * Lays out one staff of one part across the measures of one row, producing
 * its {@link StaffLayout}. Stateful and single-use: it accumulates the
 * staff's placements while walking the measures, and owns the open spans
 * (beams, ties, slurs, tuplets, hairpins) that connect them.
 */
public final class StaffRowEngraver {

    /**
     * Stem length (in staff-line gaps) for the first/last grace note of a
     * run, measured from its own notehead - see
     * {@link #buildGraceNotePlacement}. The run's beam/stem-top line is
     * raked (sloped) between these two endpoints to follow the run's pitch
     * contour, the same way a beam over ordinary notes of varying pitch
     * would, rather than sitting flat.
     */
    private static final double GRACE_STEM_LENGTH_GAPS = 2.3;
    private static final double GRACE_BEAM_MAX_RISE_GAPS = 0.6;

    private final RowContext row;
    private final LayoutOptions options;
    private final PartInfo partInfo;
    private final int staffIdx;
    private final int staffNumber;
    private final int partIndex;
    private final int systemStaffIndex;
    private final double x;
    private final double staffY;
    private final List<NoteAnchor> anchors;

    private final List<MeasureLayout> measureLayouts = new ArrayList<>();
    private final List<GlyphPlacement> glyphs = new ArrayList<>();
    private final List<StemPlacement> stems = new ArrayList<>();
    private final List<GraceNotePlacement> graceNotePlacements = new ArrayList<>();
    private final SpanTracker spans;
    private final AnnotationLayout annotations;

    /**
     * @param row              row-wide context
     * @param partInfo         the part being laid out
     * @param staffIdx         0-based staff index within the part
     * @param partIndex        index of the part in the score
     * @param systemStaffIndex index of this staff within the system
     * @param x                left edge of the staff
     * @param staffY           y of the staff's top line
     * @param texts            page-level text collector
     * @param anchors          note-anchor collector
     */
    public StaffRowEngraver(RowContext row, PartInfo partInfo, int staffIdx, int partIndex,
                            int systemStaffIndex, double x, double staffY,
                            List<TextPlacement> texts, List<NoteAnchor> anchors) {
        this.row = row;
        this.options = row.options();
        this.partInfo = partInfo;
        this.staffIdx = staffIdx;
        this.staffNumber = staffIdx + 1;
        this.partIndex = partIndex;
        this.systemStaffIndex = systemStaffIndex;
        this.x = x;
        this.staffY = staffY;
        this.anchors = anchors;
        this.spans = new SpanTracker(options.staffLineGap());
        this.annotations = new AnnotationLayout(options, staffY, texts, glyphs);
    }

    public StaffLayout layout() {
        double cursorX = x;
        boolean firstMeasureInRow = true;
        // Layout x of musical time zero for the time-proportional STRIP path.
        double timeZeroX = x + row.rowHeader() + options.staffLineGap() * 0.5;

        for (int idx = row.start(); idx < row.endExclusive(); idx++) {
            if (idx >= partInfo.measures().size()) {
                break;
            }
            cursorX += layoutMeasure(idx, cursorX, firstMeasureInRow, timeZeroX);
            firstMeasureInRow = false;
        }

        annotations.avoidCollisions(stems, spans.beams(), spans.tuplets());
        return new StaffLayout(x, staffY, cursorX - x, options.staffLineGap(),
                measureLayouts, glyphs, spans.beams(), spans.ties(), spans.slurs(), spans.tuplets(),
                annotations.hairpins(), stems, graceNotePlacements);
    }

    /** Where one measure sits on this staff and how its onsets map to x. */
    private static final class Frame {
        private final int idx;
        private final Measure measure;
        private final Clef clef;
        private final MeasureColumns columns;
        private final double cursorX;
        private final double width;
        private final double startQ;
        private final double durQ;
        private final double contentStart;
        private final double[] columnX;

        Frame(int idx, Measure measure, Clef clef, MeasureColumns columns, double cursorX, double width, double startQ, double durQ, double contentStart, double[] columnX) {
            this.idx = idx;
            this.measure = measure;
            this.clef = clef;
            this.columns = columns;
            this.cursorX = cursorX;
            this.width = width;
            this.startQ = startQ;
            this.durQ = durQ;
            this.contentStart = contentStart;
            this.columnX = columnX;
        }

        int idx() {
            return idx;
        }

        Measure measure() {
            return measure;
        }

        Clef clef() {
            return clef;
        }

        MeasureColumns columns() {
            return columns;
        }

        double cursorX() {
            return cursorX;
        }

        double width() {
            return width;
        }

        double startQ() {
            return startQ;
        }

        double durQ() {
            return durQ;
        }

        double contentStart() {
            return contentStart;
        }

        double[] columnX() {
            return columnX;
        }
        double xAt(MeasureTiming.Timed timed) {
            return columns.xAt(columnX, timed.onset(), contentStart);
        }
    }

    /** Lays out one measure starting at {@code cursorX} and returns its width. */
    private double layoutMeasure(int idx, double cursorX, boolean firstMeasureInRow, double timeZeroX) {
        Measure measure = partInfo.measures().get(idx);
        MeasureColumns columns = row.columns(idx);
        double startQ = row.timeline().start(idx);
        double durQ = row.timeline().duration(idx);
        double width = measureWidth(idx, cursorX, columns, startQ, durQ, timeZeroX);
        boolean lastMeasureInRow = idx == row.endExclusive() - 1;
        MeasureStart start = MeasureStart.of(partInfo, staffIdx, idx, firstMeasureInRow, lastMeasureInRow,
                row.firstRow(), options);
        double leadingBarlineX = Double.isNaN(start.leadingBarlineOffset())
                ? cursorX : cursorX + start.leadingBarlineOffset();
        measureLayouts.add(new MeasureLayout(measure.number(), cursorX, width, startQ, startQ + durQ,
                MeasureStart.closingBarline(partInfo, idx, lastMeasureInRow),
                MeasureStart.openingBarline(partInfo, idx, firstMeasureInRow), leadingBarlineX,
                measure.ending().orElse(null)));

        Clef clef = partInfo.clefAt(idx, staffIdx);
        placeMeasureStart(start, idx, cursorX, clef);
        // Every staff places its notes from the system-wide content start, at its onset's column, so
        // simultaneous notes line up across staves and voices.
        double contentStart = cursorX + row.contentOffset(idx);
        double[] columnX = row.isStrip()
                ? columns.stripPositions(timeZeroX, startQ, row.pixelsPerQuarter())
                : columns.pagePositions(contentStart, (cursorX + width) - contentStart - row.trailingOffset(idx));
        placeContents(new Frame(idx, measure, clef, columns, cursorX, width, startQ, durQ, contentStart, columnX),
                elementsOnThisStaff(partInfo.timing(idx)));
        return width;
    }

    private double measureWidth(int idx, double cursorX, MeasureColumns columns, double startQ, double durQ,
                                double timeZeroX) {
        if (!row.isStrip()) {
            return row.rowWidths().get(idx - row.start());
        }
        // Notes are placed by absolute onset, independent of measure geometry, so the barline sits at the
        // midpoint of the whitespace between the system's last onset in this measure and the next downbeat.
        double trailingQ = Math.max(0.0, Math.min(columns.trailingQuarters(), durQ));
        double barlineX = timeZeroX + (startQ + durQ - trailingQ / 2.0) * row.pixelsPerQuarter();
        return Math.max(barlineX - cursorX, options.staffLineGap());
    }

    private void placeContents(Frame frame, List<MeasureTiming.Timed> elements) {
        List<MusicElement> placed = new ArrayList<>(elements.size());
        Set<Integer> voices = new HashSet<>();
        for (MeasureTiming.Timed timed : elements) {
            if (MeasureColumns.isPlaced(timed.element())) {
                placed.add(timed.element());
                voices.add(MeasureTiming.voiceKey(timed.element()).voice());
            }
        }
        boolean polyphonic = voices.size() > 1;
        double[] placedX = elements.stream()
                .filter(timed -> MeasureColumns.isPlaced(timed.element()))
                .mapToDouble(frame::xAt)
                .toArray();
        StemPlan stemPlan = StemPlan.compute(placed, frame.clef(), staffY, options, polyphonic, placedX);
        double measureTopY = stemPlan.topY(staffY);
        boolean hasChordSymbols = options.isVisible(MarkingCategory.CHORD_SYMBOL)
                && elements.stream().anyMatch(t -> t.element() instanceof Harmony);

        int placedIdx = 0;
        for (MeasureTiming.Timed timed : elements) {
            MusicElement element = timed.element();
            if (element instanceof Direction direction) {
                if (staffIdx == 0) {
                    placeDirection(frame, direction, timed, measureTopY, hasChordSymbols);
                }
            } else if (element instanceof Harmony harmony) {
                if (staffIdx == 0) {
                    annotations.placeHarmony(harmony, frame.xAt(timed));
                }
            } else if (MeasureColumns.isPlaced(element)) {
                placeTimed(frame, timed, stemPlan.stem(placedIdx++), polyphonic);
            }
        }
    }

    private void placeDirection(Frame frame, Direction direction, MeasureTiming.Timed timed, double measureTopY,
                                boolean hasChordSymbols) {
        // A hairpin that stops after the last note runs to the end of the measure, not back to that note;
        // so do words that follow the last note, such as "Fine".
        boolean atEnd = frame.durQ() > 0 && timed.onset().toDouble() >= frame.durQ() - 1e-9;
        boolean closesAtMeasureEnd = atEnd && (direction.type() instanceof DirectionType.Wedge wedge
                && wedge.type() == DirectionType.WedgeType.STOP
                || direction.type() instanceof DirectionType.Words);
        double x = closesAtMeasureEnd
                ? frame.cursorX() + frame.width() - row.trailingOffset(frame.idx())
                : frame.xAt(timed);
        // Words at the end of the bar are clear of the chord symbols at its notes.
        annotations.placeDirection(direction, x, measureTopY, closesAtMeasureEnd,
                !closesAtMeasureEnd && hasChordSymbols);
    }

    private void placeTimed(Frame frame, MeasureTiming.Timed timed, Stem stem, boolean polyphonic) {
        MusicElement element = timed.element();
        double elementX = frame.xAt(timed);
        placeElement(element, elementX, frame.clef(), stem, polyphonic);
        if (element instanceof Note note && !note.graceNotes().isEmpty()) {
            graceNotePlacements.add(buildGraceNotePlacement(note, elementX, frame.clef()));
        }
        if (staffIdx == 0) {
            annotations.placeLyrics(element, elementX);
        }
        NoteAnchors.emit(anchors, element, elementX, staffY, frame.clef(), options,
                stem.tipY(), stem.present(), polyphonic,
                new NoteAnchors.Position(partIndex, systemStaffIndex, frame.measure().number(),
                        frame.startQ() + timed.onset().toDouble(), element.duration().inQuarters()));
    }

    /**
     * The measure's elements that belong on this staff, in document order.
     * In a single-staff part that is all of them; in a multi-staff part,
     * directions and chord symbols (which carry no staff) go with staff 1.
     */
    private List<MeasureTiming.Timed> elementsOnThisStaff(MeasureTiming timing) {
        if (partInfo.staveCount() <= 1) {
            return timing.elements();
        }
        List<MeasureTiming.Timed> result = new ArrayList<>();
        for (MeasureTiming.Timed timed : timing.elements()) {
            if (MeasureTiming.voiceKey(timed.element()).staff() == staffNumber) {
                result.add(timed);
            }
        }
        return result;
    }

    /**
     * Draw what goes at the start of a measure - on the row's first measure
     * the clef, key signature and time signature - at the offsets computed
     * by {@link MeasureStart}.
     */
    private void placeMeasureStart(MeasureStart start, int idx, double cursorX, Clef currentClef) {
        double gap = options.staffLineGap();
        if (!Double.isNaN(start.clefOffset())) {
            double clefY = staffY + clefAnchorLineIndex(currentClef) * gap;
            glyphs.add(new GlyphPlacement(cursorX + start.clefOffset(), clefY, clefGlyph(currentClef), 4));
        }
        if (!Double.isNaN(start.keyOffset())) {
            KeySignature key = partInfo.keyAt(idx);
            if (key.fifths() == 0 && idx > 0) {
                placeNaturals(partInfo.keyAt(idx - 1), currentClef, cursorX + start.keyOffset());
            } else {
                placeKeySignature(key, currentClef, cursorX + start.keyOffset());
            }
        }
        TimeSignature time = partInfo.timeAt(idx);
        if (!Double.isNaN(start.timeOffset()) && time != null) {
            placeTimeSignature(time, cursorX + start.timeOffset());
        }
    }

    /**
     * Place the key-signature accidentals from {@code startX}.
     */
    private void placeKeySignature(KeySignature key, Clef clef, double startX) {
        Glyph glyph = KeySignatureLayout.glyphFor(key);
        double advance = MeasureStart.keySignatureAdvance(options);
        double gx = startX;
        for (int step : KeySignatureLayout.positions(clef, key)) {
            double gy = staffY + step * (options.staffLineGap() / 2.0);
            glyphs.add(new GlyphPlacement(gx, gy, glyph, step));
            gx += advance;
        }
    }

    /** Naturals that cancel {@code previous}, printed where the music changes to a key without accidentals. */
    private void placeNaturals(KeySignature previous, Clef clef, double startX) {
        double gx = startX;
        for (int step : KeySignatureLayout.positions(clef, previous)) {
            double gy = staffY + step * (options.staffLineGap() / 2.0);
            glyphs.add(new GlyphPlacement(gx, gy, Glyph.ACCIDENTAL_NATURAL, step));
            gx += MeasureStart.keySignatureAdvance(options);
        }
    }

    /**
     * Place the time-signature digits from {@code startX}.
     */
    private void placeTimeSignature(TimeSignature timeSignature, double startX) {
        if (timeSignature.symbol() != TimeSignature.Symbol.NUMBERS) {
            Glyph symbol = timeSignature.symbol() == TimeSignature.Symbol.COMMON ? Glyph.TIME_COMMON : Glyph.TIME_CUT;
            glyphs.add(new GlyphPlacement(startX + options.staffLineGap() * 0.2, staffY + options.staffLineGap() * 2,
                    symbol, 4));
            return;
        }
        String beats = Integer.toString(timeSignature.beats());
        String beatType = Integer.toString(timeSignature.beatType());
        int maxLen = Math.max(beats.length(), beatType.length());
        double digitWidth = MeasureStart.timeDigitWidth(options);
        double topY = staffY + options.staffLineGap();
        double bottomY = staffY + options.staffLineGap() * 3;

        int lenDiff = maxLen - beats.length();
        for (int i = 0; i < beats.length(); i++) {
            int digit = beats.charAt(i) - '0';
            glyphs.add(new GlyphPlacement(startX + (i + lenDiff) * digitWidth, topY,
                    Glyph.timeDigit(digit), 2));
        }
        lenDiff = maxLen - beatType.length();
        for (int i = 0; i < beatType.length(); i++) {
            int digit = beatType.charAt(i) - '0';
            glyphs.add(new GlyphPlacement(startX + (i + lenDiff) * digitWidth, bottomY,
                    Glyph.timeDigit(digit), 6));
        }
    }

    private void placeElement(MusicElement element, double noteX, Clef clef, Stem stem, boolean polyphonic) {
        if (element instanceof Note note) {
            placeNote(note, noteX, clef, stem, new NoteRole(false, true, true, Double.NaN));
        } else if (element instanceof Chord chord) {
            placeChord(chord, noteX, clef, stem);
        } else if (element instanceof Rest rest) {
            placeRest(rest, noteX, polyphonic);
        }
    }

    /**
     * A stacked chord shares exactly one stem (and one beam/flag) across all
     * its notes, anchored at whichever notehead sits closest to the stem
     * tip - not one independent stem per note. MusicXML also puts
     * {@code <beam>} elements only on one representative note per chord
     * (usually the first non-{@code <chord/>}-tagged one); the other stacked
     * notes carry an empty beams() list even though the whole chord is
     * beamed. Direction and tip are precomputed (see {@link StemPlan}) from
     * the true pitch extreme across the whole beamed run, not just this one
     * chord.
     */
    private void placeChord(Chord chord, double noteX, Clef clef, Stem stem) {
        List<Note> notes = chord.notes();
        Note beamDataNote = null;
        boolean chordBeamed = false;
        for (Note note : notes) {
            if (note.isBeamed()) {
                chordBeamed = true;
                if (beamDataNote == null) {
                    beamDataNote = note;
                }
            }
        }
        // The stem is drawn once, anchored at whichever notehead is
        // geometrically nearest the stem tip - the lowest pitch (largest
        // staffStep) for stem-up, the highest pitch (smallest staffStep)
        // for stem-down - regardless of which note happens to carry the
        // real <beam> data. MusicXML tags exactly one representative
        // note per chord with <beam> elements (commonly always the same
        // member, e.g. the lowest, irrespective of stem direction), so
        // that note is NOT reliably the geometric anchor: using it as
        // the anchor for a stem-down chord would start the stem at the
        // wrong end, leaving the actual near notehead disconnected
        // rather than merely under-clearing it.
        Note stemNote = notes.get(0);
        int nearStep = staffStep(stemNote.pitch(), clef);
        for (Note note : notes) {
            int step = staffStep(note.pitch(), clef);
            if (stem.up() ? step > nearStep : step < nearStep) {
                nearStep = step;
                stemNote = note;
            }
        }
        // Marks such as accents belong beyond the whole chord, at the end opposite the stem tip.
        double markY = staffY + staffStep(stemNote.pitch(), clef) * (options.staffLineGap() / 2.0);
        for (Note note : notes) {
            placeNote(note, noteX, clef, stem,
                    new NoteRole(chordBeamed, note == stemNote, note == beamDataNote, markY));
        }
    }

    private void placeRest(Rest rest, double noteX, boolean polyphonic) {
        double gap = options.staffLineGap();
        int restStep = restStaffStep(rest, polyphonic);
        double y = staffY + restStep * (gap / 2.0);
        glyphs.add(new GlyphPlacement(noteX, y, restGlyph(rest.type()), restStep, MarkingCategory.NOTE, rest));
        for (int i = 0; i < rest.dots(); i++) {
            double dx = noteX + gap * 1.2 + i * gap * 0.6;
            glyphs.add(new GlyphPlacement(dx, y, Glyph.AUG_DOT, restStep, MarkingCategory.NOTE, rest));
        }
        spans.tuplets(rest.voice(), rest.tuplets(), rest.timeModification(), noteX, y, y, null);
    }

    /**
     * What a note is responsible for within its chord.
     *
     * @param chordBeamed           whether any note of the chord is beamed
     * @param stemResponsible       whether this note draws the shared stem and flag (the notehead nearest the tip)
     * @param beamDataResponsible   whether this note's beam data drives the beam (the one MusicXML tagged)
     * @param markY                 y its articulations are placed from, or NaN for the note's own y
     */
    private record NoteRole(boolean chordBeamed, boolean stemResponsible, boolean beamDataResponsible,
                            double markY) {
    }

    /** Places one note, standalone or as a member of a chord. */
    private void placeNote(Note note, double noteX, Clef clef, Stem stem, NoteRole role) {
        double gap = options.staffLineGap();
        int staffStep = staffStep(note.pitch(), clef);
        double y = staffY + staffStep * (gap / 2.0);

        // Only an explicit displayed accidental is shown (it may be a natural): the pitch's alter just encodes
        // the sounding pitch and is no sign to display one (see ScoreAnalysis.hasAccidental).
        Glyph accidental = note.displayedAccidental().map(GlyphMapper::accidentalGlyph).orElse(null);
        if (accidental != null) {
            glyphs.add(new GlyphPlacement(noteX - gap * 1.5, y, accidental, staffStep, MarkingCategory.NOTE, note));
        }
        glyphs.add(new GlyphPlacement(noteX, y, noteheadGlyph(note.type()), staffStep, MarkingCategory.NOTE, note));

        // A chord shares one stem, drawn once by its stem-responsible note. It is inset slightly from the
        // notehead's edge: a straight stem touches an elliptical head at one point only, so another head the
        // stem passes through would show a sliver of gap otherwise.
        double stemInset = noteheadHalfWidth(note.type(), gap) * 0.8;
        double stemX = stem.up() ? noteX + stemInset : noteX - stemInset;
        if (stem.present() && role.stemResponsible()) {
            stems.add(new StemPlacement(stemX, y, stem.tipY(), note));
        }
        placeArticulations(note, noteX, Double.isNaN(role.markY()) ? y : role.markY(), staffStep, stem.up());
        placeDots(note, noteX, staffStep);
        placeFlagOrBeam(note, stem, stemX, staffStep, role);

        spans.tie(note, staffStep, noteX, y);
        spans.slurs(note, staffStep, noteX, y);
        // The stem or beam tip counts, not just the notehead, so a tuplet number on the stem side clears the beam.
        double topY = stem.present() && stem.up() ? Math.min(stem.tipY(), y) : y;
        double bottomY = stem.present() && !stem.up() ? Math.max(stem.tipY(), y) : y;
        spans.tuplets(note.voice(), note.tuplets(), note.timeModification(), noteX, topY, bottomY,
                stem.present() ? stem.up() : null);
    }

    /**
     * A chord note without {@code <beam>} elements of its own (MusicXML tags one note per chord) is still beamed
     * when another note of the chord is; the note carrying the beam data drives the beam, which need not be the
     * note that anchors the stem.
     */
    private void placeFlagOrBeam(Note note, Stem stem, double stemX, int staffStep, NoteRole role) {
        boolean beamed = note.isBeamed() || role.chordBeamed();
        if (!beamed && stem.present() && role.stemResponsible()) {
            Glyph flag = flagGlyph(note.type(), stem.up());
            if (flag != null) {
                glyphs.add(new GlyphPlacement(stemX, stem.tipY(), flag, staffStep, MarkingCategory.NOTE, note));
            }
        } else if (note.isBeamed() && stem.present() && role.beamDataResponsible()) {
            spans.beams(note.voice(), note.beams(), stemX, stem.tipY(), stem.up());
        }
    }

    /**
     * Staccato and accent sit on the side opposite the stem; bowing and ornament marks always above the note.
     * Several marks stack outward.
     */
    private void placeArticulations(Note note, double noteX, double y, int staffStep, boolean stemUp) {
        int index = 0;
        for (Articulation articulation : note.articulations()) {
            Glyph glyph = articulationGlyph(articulation);
            if (stemUp && glyph == Glyph.ARTICULATION_STACCATISSIMO && !ScoreAnalysis.isAlwaysAbove(articulation)) {
                glyph = Glyph.ARTICULATION_STACCATISSIMO_BELOW;
            }
            glyphs.add(new GlyphPlacement(noteX, articulationY(articulation, index, y, stemUp), glyph, staffStep,
                    MarkingCategory.NOTE, note));
            index++;
        }
    }

    private double articulationY(Articulation articulation, int index, double y, boolean stemUp) {
        double gap = options.staffLineGap();
        if (ScoreAnalysis.isAlwaysAbove(articulation)) {
            // Clear the staff top as well as the notehead (a low note's own clearance may not reach above it).
            return Math.min(staffY, y) - gap * (1.0 + index);
        }
        double stack = index * 0.6;
        if (articulation == Articulation.ACCENT) {
            // An accent never sits between the staff lines, where it is lost: just outside the staff, with
            // a clear space from the notehead, as MuseScore draws it.
            double fromNote = gap * (1.5 + stack);
            double fromStaff = gap * (1.6 + stack);
            return stemUp
                    ? Math.max(y + fromNote, staffY + options.staffHeight() + fromStaff)
                    : Math.min(y - fromNote, staffY - fromStaff);
        }
        // Staccato and the like hug the notehead, just past its edge.
        double offset = gap * (0.8 + stack);
        return stemUp ? y + offset : y - offset;
    }

    /**
     * Augmentation dots, nudged up into the space when the note sits on a
     * line.
     */
    private void placeDots(Note note, double noteX, int staffStep) {
        double gap = options.staffLineGap();
        for (int i = 0; i < note.dots(); i++) {
            int dotStep = staffStep % 2 == 0 ? staffStep - 1 : staffStep;
            double dx = noteX + gap * 1.2 + i * gap * 0.6;
            double dy = staffY + dotStep * (gap / 2.0);
            glyphs.add(new GlyphPlacement(dx, dy, Glyph.AUG_DOT, dotStep, MarkingCategory.NOTE, note));
        }
    }

    /**
     * Lay out a note's grace-note run: small noteheads spaced immediately
     * before it, oldest furthest left, under a nearly level beam.
     */
    private GraceNotePlacement buildGraceNotePlacement(Note note, double mainNoteX, Clef clef) {
        double gap = options.staffLineGap();
        List<Pitch> pitches = note.graceNotes();
        int count = pitches.size();
        double spacing = gap * MeasureColumns.GRACE_NOTE_SPACING_GAPS;
        List<Double> xs = new ArrayList<>(count);
        List<Double> ys = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            xs.add(mainNoteX - spacing * (count - i));
            double graceY = staffY + staffStep(pitches.get(i), clef) * (gap / 2.0);
            ys.add(graceY);
        }
        // The beam follows the run's direction only slightly, and every stem keeps at least the grace length.
        double stemLen = gap * GRACE_STEM_LENGTH_GAPS;
        double maxRise = gap * GRACE_BEAM_MAX_RISE_GAPS;
        double rise = Math.max(-maxRise, Math.min(maxRise, ys.get(count - 1) - ys.get(0)));
        double first = Double.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            double t = count == 1 ? 0.0 : (double) i / (count - 1);
            first = Math.min(first, ys.get(i) - stemLen - rise * t);
        }
        List<Double> stemTops = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double t = count == 1 ? 0.0 : (double) i / (count - 1);
            stemTops.add(first + rise * t);
        }
        double mainNoteY = staffY + staffStep(note.pitch(), clef) * (gap / 2.0);
        return new GraceNotePlacement(xs, ys, stemTops, mainNoteX, mainNoteY);
    }
}
