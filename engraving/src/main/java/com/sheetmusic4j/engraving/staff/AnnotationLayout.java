package com.sheetmusic4j.engraving.staff;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.engraving.glyph.Glyph;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.placement.BeamPlacement;
import com.sheetmusic4j.engraving.placement.GlyphPlacement;
import com.sheetmusic4j.engraving.placement.HairpinPlacement;
import com.sheetmusic4j.engraving.placement.StemPlacement;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import com.sheetmusic4j.engraving.placement.TupletPlacement;
import com.sheetmusic4j.engraving.analysis.ScoreAnalysis;
import com.sheetmusic4j.engraving.glyph.GlyphMapper;
import com.sheetmusic4j.engraving.text.LyricText;

/**
 * Markings attached to a staff rather than drawn as part of a note:
 * directions (words, tempo, dynamics, rehearsal marks, hairpins), chord
 * symbols and lyrics. One instance per staff row, since an open hairpin
 * can span measures.
 */
public final class AnnotationLayout {

    /**
     * Distance (in staff-line gaps) from the top staff line to the baseline
     * of a chord-symbol label. Chord symbols conventionally sit closer to the
     * staff than tempo/words directions so performers can read them alongside
     * the notes - smaller than {@link #DIRECTION_OFFSET_GAPS}, not larger.
     */
    private static final double HARMONY_OFFSET_GAPS = 1.2;

    /**
     * Multiplier applied to the staff-line gap to derive the chord-symbol
     * font size.
     */
    private static final double HARMONY_FONT_SIZE_GAPS = 1.6;

    /**
     * Distance (in staff-line gaps) from a staff to a direction's baseline
     * anchor. Words/metronome sit above; dynamics sit below.
     */
    private static final double DIRECTION_OFFSET_GAPS = 1.5;

    /**
     * Half the maximum opening height (in staff-line gaps) of a crescendo/
     * diminuendo hairpin.
     */
    private static final double HAIRPIN_HALF_HEIGHT_GAPS = 0.6;

    /**
     * Multiplier applied to the staff-line gap to derive the direction text
     * font size (words / metronome).
     */
    private static final double DIRECTION_FONT_SIZE_GAPS = 1.6;

    /**
     * Multiplier applied to the staff-line gap to derive the rehearsal-mark
     * font size. Slightly larger than words to stand out visually alongside
     * the box outline.
     */
    private static final double REHEARSAL_FONT_SIZE_GAPS = 1.8;

    /**
     * Distance (in staff-line gaps) from the bottom staff line to the baseline
     * of the first lyric row.
     */
    private static final double LYRIC_BASELINE_OFFSET_GAPS = 2.2;

    private final LayoutOptions options;
    private final double staffY;
    private final List<TextPlacement> texts;
    private final List<GlyphPlacement> glyphs;
    private final List<HairpinPlacement> hairpins = new ArrayList<>();
    private final Map<Integer, WedgeStart> wedgeCandidates = new HashMap<>();
    /** Indices in {@link #texts} of the texts above the staff that {@link #avoidCollisions} may lift. */
    private final List<Integer> liftable = new ArrayList<>();

    /**
     * @param options layout options
     * @param staffY  y of the staff's top line
     * @param texts   page-level text collector
     * @param glyphs  the staff's glyph collector (dynamics are glyphs)
     */
    public AnnotationLayout(LayoutOptions options, double staffY,
                     List<TextPlacement> texts, List<GlyphPlacement> glyphs) {
        this.options = options;
        this.staffY = staffY;
        this.texts = texts;
        this.glyphs = glyphs;
    }

    public List<HairpinPlacement> hairpins() {
        return hairpins;
    }

    /**
     * Places a direction at {@code x}: words, tempo and rehearsal marks above the staff, dynamics below, unless the
     * placement says otherwise.
     *
     * @param measureTopY highest point any stem or beam reaches in this measure (see {@link StemPlan#topY})
     */
    public void placeDirection(Direction direction, double x, double measureTopY, boolean endsMeasure,
                               boolean chordSymbols) {
        if (!options.isVisible(ScoreAnalysis.categoryOf(direction.type()))) {
            return;
        }
        Placement side = ScoreAnalysis.resolvedPlacement(direction);
        // Stay clear of the highest stem, beam or tuplet number of the measure, but only when something reaches
        // above the staff: otherwise the normal fixed offset must not change.
        double aboveFloor = measureTopY < staffY
                ? measureTopY - options.staffLineGap() * (SpanTracker.TUPLET_ABOVE_GAP + 1.5)
                : Double.POSITIVE_INFINITY;
        switch (direction.type()) {
            case DirectionType.Words(String text, boolean italic, boolean bold) ->
                placeWords(text, x, side, aboveFloor, endsMeasure, chordSymbols);
            case DirectionType.Metronome metronome -> placeDirectionText(metronomeText(metronome), x, side,
                    aboveFloor, TextPlacement.Align.LEFT, MarkingCategory.TEMPO, false, DIRECTION_FONT_SIZE_GAPS);
            case DirectionType.Rehearsal(String label) -> placeDirectionText(label, x, side, aboveFloor,
                    TextPlacement.Align.LEFT, MarkingCategory.REHEARSAL, true, REHEARSAL_FONT_SIZE_GAPS);
            case DirectionType.Dynamic(DynamicMark mark) -> placeDynamic(mark, x, side, aboveFloor);
            case DirectionType.Wedge wedge -> placeWedge(wedge, x, side);
        }
    }

    private void placeWords(String text, double x, Placement side, double aboveFloor, boolean endsMeasure,
                            boolean chordSymbols) {
        double gap = options.staffLineGap();
        double fontSize = gap * DIRECTION_FONT_SIZE_GAPS;
        double y = textBaseline(side, aboveFloor, fontSize);
        // Words go over the chord symbols of their bar, which take the row next to the staff.
        if (side != Placement.BELOW && chordSymbols) {
            y = Math.min(y, staffY - gap * (HARMONY_OFFSET_GAPS + HARMONY_FONT_SIZE_GAPS + 0.3));
        }
        addText(new TextPlacement(text, x, y, fontSize,
                endsMeasure ? TextPlacement.Align.RIGHT : TextPlacement.Align.LEFT, MarkingCategory.DIRECTION),
                side != Placement.BELOW);
    }

    private void placeDirectionText(String text, double x, Placement side, double aboveFloor,
                                    TextPlacement.Align align, MarkingCategory category, boolean boxed,
                                    double fontSizeGaps) {
        double fontSize = options.staffLineGap() * fontSizeGaps;
        double y = textBaseline(side, aboveFloor, fontSize);
        // A rehearsal box sits on top of the offset, not around it.
        if (boxed && side != Placement.BELOW) {
            y -= fontSize;
        }
        addText(new TextPlacement(text, x, y, fontSize, align, category, boxed), side != Placement.BELOW);
    }

    private double textBaseline(Placement side, double aboveFloor, double fontSize) {
        double gap = options.staffLineGap();
        return side == Placement.BELOW
                ? staffY + options.staffHeight() + gap * DIRECTION_OFFSET_GAPS + fontSize
                : Math.min(staffY - gap * DIRECTION_OFFSET_GAPS, aboveFloor);
    }

    private void placeDynamic(DynamicMark mark, double x, Placement side, double aboveFloor) {
        double gap = options.staffLineGap();
        boolean above = side == Placement.ABOVE;
        double y = above
                ? Math.min(staffY - gap * DIRECTION_OFFSET_GAPS - gap, aboveFloor - gap)
                : staffY + options.staffHeight() + gap * DIRECTION_OFFSET_GAPS + gap;
        // A staff step well outside the staff keeps ledger-line hinting from engaging.
        glyphs.add(new GlyphPlacement(x, y, GlyphMapper.dynamicGlyph(mark), above ? -6 : 12,
                MarkingCategory.DYNAMIC));
    }

    private void placeWedge(DirectionType.Wedge wedge, double x, Placement side) {
        double gap = options.staffLineGap();
        if (wedge.type() == DirectionType.WedgeType.STOP) {
            WedgeStart start = wedgeCandidates.remove(wedge.number());
            if (start != null) {
                hairpins.add(new HairpinPlacement(start.x(), x, start.y(), gap * HAIRPIN_HALF_HEIGHT_GAPS,
                        start.crescendo()));
            }
            return;
        }
        double y = side == Placement.BELOW
                ? staffY + options.staffHeight() + gap * DIRECTION_OFFSET_GAPS + gap
                : staffY - gap * DIRECTION_OFFSET_GAPS - gap;
        wedgeCandidates.put(wedge.number(),
                new WedgeStart(x, y, wedge.type() == DirectionType.WedgeType.CRESCENDO));
    }

    /**
     * Emit the chord-symbol {@link TextPlacement} for a {@link Harmony} at
     * the given anchor x. Chord symbols sit above the staff, higher than
     * words/tempo directions so the two categories don't overlap when both
     * appear on the same measure.
     */
    public void placeHarmony(Harmony harmony, double x) {
        if (!options.isVisible(MarkingCategory.CHORD_SYMBOL)) {
            return;
        }
        double gap = options.staffLineGap();
        double fontSize = gap * HARMONY_FONT_SIZE_GAPS;
        double y = staffY - gap * HARMONY_OFFSET_GAPS;
        addText(new TextPlacement(harmony.displayLabel(), x, y, fontSize,
                TextPlacement.Align.LEFT, MarkingCategory.CHORD_SYMBOL, false), true);
    }

    private void addText(TextPlacement text, boolean aboveStaff) {
        if (aboveStaff) {
            liftable.add(texts.size());
        }
        texts.add(text);
    }

    /**
     * Lifts the texts above the staff clear of high notes, stems, beams, accents, tuplet numbers and each other.
     * Call once the staff is complete.
     */
    public void avoidCollisions(List<StemPlacement> stems, List<BeamPlacement> beams,
                                List<TupletPlacement> tuplets) {
        if (liftable.isEmpty()) {
            return;
        }
        TextCollisions collisions = new TextCollisions(staffY, options.staffLineGap(), options.textMetrics(),
                glyphs, stems, beams, tuplets);
        for (int index : liftable) {
            texts.set(index, collisions.lift(texts.get(index)));
        }
    }

    /**
     * Emit lyric {@link TextPlacement}s for the given measure element, one row per verse.
     */
    public void placeLyrics(MusicElement element, double noteX) {
        Note note = ScoreAnalysis.lyricCarrier(element);
        if (note == null || note.lyrics().isEmpty() || !options.isVisible(MarkingCategory.LYRIC)) {
            return;
        }
        double gap = options.staffLineGap();
        double fontSize = gap * LyricText.FONT_SIZE_GAPS;
        double baselineY = staffY + options.staffHeight()
                + gap * LYRIC_BASELINE_OFFSET_GAPS + fontSize;
        for (Lyric lyric : note.lyrics()) {
            String text = lyric.text();
            if (text.isEmpty()) {
                continue;
            }
            String rendered = LyricText.of(lyric);
            texts.add(new TextPlacement(rendered, noteX,
                    baselineY + (lyric.verse() - 1) * gap * LyricText.VERSE_HEIGHT_GAPS, fontSize,
                    TextPlacement.Align.CENTER, MarkingCategory.LYRIC));
        }
    }

    /**
     * Render a metronome mark as a plain unicode string, e.g. {@code ♩ = 60}.
     * A proper engraved metronome (SMuFL note glyph + digit glyphs) is a
     * follow-up.
     */
    private static String metronomeText(DirectionType.Metronome metronome) {
        String beatChar = switch (metronome.beatUnit()) {
            case WHOLE -> "𝅝";
            case HALF -> "♩";
            case QUARTER -> "♩";
            case EIGHTH -> "♪";
            case SIXTEENTH -> "♬";
            default -> "♩";
        };
        String dotSuffix = metronome.dotted() ? "." : "";
        return beatChar + dotSuffix + " = " + metronome.perMinute();
    }

    private record WedgeStart(double x, double y, boolean crescendo) {
    }
}
