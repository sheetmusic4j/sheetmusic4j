package com.sheetmusic4j.engraving.page;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.PartGroup;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.StaffLayout;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import com.sheetmusic4j.engraving.analysis.PartInfo;
import com.sheetmusic4j.engraving.analysis.ScoreAnalysis;

/**
 * Page-level text outside the staves: the title block, section titles,
 * words after the tune, and the instrument labels left of each system.
 */
public final class TextBlockLayout {

    /**
     * Multiplier applied to the staff-line gap to derive the part-label font
     * size. Matches the lyric font size so both share a visual weight class.
     */
    public static final double PART_LABEL_FONT_SIZE_GAPS = 1.4;

    /**
     * Small trailing gap (in staff-line gaps) added after the longest label
     * so labels never abut the system left barline.
     */
    private static final double PART_LABEL_TRAILING_PAD_GAPS = 1.2;

    private static final Set<String> RIGHT_ROLES = Set.of("composer", "arranger", "transcriber");

    private TextBlockLayout() {
    }

    /** The vertical position of the next row of the title block and the space used so far. */
    private static final class Cursor {
        private double y;
        private double consumed;

        Cursor(double y) {
            this.y = y;
        }

        void advance(double amount) {
            y += amount;
            consumed += amount;
        }
    }

    /**
     * Places the title, subtitle and creators at the top of the page, centred on the system, and returns the
     * vertical space they take, which pushes the first staves down (0 without metadata).
     */
    public static double layoutTitleBlock(Score score, LayoutOptions options, List<TextPlacement> texts) {
        if (!options.showTitleTexts()) {
            return 0.0;
        }
        double gap = options.staffLineGap();
        Cursor cursor = new Cursor(options.topMargin());
        String workTitle = score.workTitle().orElse(null);
        if (isShown(workTitle) && options.isVisible(MarkingCategory.TITLE)) {
            addCentered(texts, workTitle, options, cursor, gap * 2.4, 1.2, MarkingCategory.TITLE);
        }
        String movement = score.movementTitle().orElse(null);
        if (isShown(movement) && !movement.equals(workTitle) && options.isVisible(MarkingCategory.SUBTITLE)) {
            addCentered(texts, movement, options, cursor, gap * 1.6, 1.4, MarkingCategory.SUBTITLE);
        }
        if (options.isVisible(MarkingCategory.CREATOR)) {
            addCreators(score.creators(), options, texts, cursor);
        }
        return cursor.consumed > 0 ? cursor.consumed + breathingSpace(score, gap) : cursor.consumed;
    }

    private static boolean isShown(String text) {
        return text != null && !text.isBlank();
    }

    private static void addCentered(List<TextPlacement> texts, String text, LayoutOptions options, Cursor cursor,
                                    double fontSize, double advance, MarkingCategory category) {
        texts.add(new TextPlacement(text, options.systemWidth() / 2.0, cursor.y + fontSize, fontSize,
                TextPlacement.Align.CENTER, category));
        cursor.advance(fontSize * advance);
    }

    /** Composer, arranger and transcriber to the right; lyricist, poet, translator and others to the left. */
    private static void addCreators(List<Creator> creators, LayoutOptions options, List<TextPlacement> texts,
                                    Cursor cursor) {
        List<Creator> rightColumn = new ArrayList<>();
        List<Creator> leftColumn = new ArrayList<>();
        for (Creator creator : creators) {
            if (RIGHT_ROLES.contains(creator.role())) {
                rightColumn.add(creator);
            } else {
                leftColumn.add(creator);
            }
        }
        double fontSize = options.staffLineGap() * 1.1;
        double rightX = options.systemWidth() - options.rightMargin();
        for (int i = 0; i < Math.max(rightColumn.size(), leftColumn.size()); i++) {
            double baselineY = cursor.y + fontSize;
            if (i < rightColumn.size()) {
                texts.add(new TextPlacement(rightColumn.get(i).name(), rightX, baselineY, fontSize,
                        TextPlacement.Align.RIGHT, MarkingCategory.CREATOR));
            }
            if (i < leftColumn.size()) {
                texts.add(new TextPlacement(leftColumn.get(i).name(), options.leftMargin(), baselineY, fontSize,
                        TextPlacement.Align.LEFT, MarkingCategory.CREATOR));
            }
            cursor.advance(fontSize * 1.4);
        }
    }

    /**
     * The space between the title block and the first staff. Even a plain score needs more than one gap, since a
     * high note's stem can reach the title; marks above the staff, chord symbols and tuplet numbers need more.
     */
    private static double breathingSpace(Score score, double gap) {
        double breathing = 2.2;
        if (ScoreAnalysis.hasAboveStaffArticulation(score)) {
            breathing = Math.max(breathing, 2.5);
        }
        if (ScoreAnalysis.hasHarmony(score)) {
            breathing = Math.max(breathing, 2.7);
        }
        if (ScoreAnalysis.hasGraceNotes(score)) {
            breathing = Math.max(breathing, 3.2);
        }
        if (ScoreAnalysis.hasTuplets(score)) {
            breathing = Math.max(breathing, 3.0);
        }
        if (ScoreAnalysis.hasEndings(score)) {
            breathing = Math.max(breathing, 4.0);
        }
        return gap * breathing;
    }

    /**
     * Emit the section title (ABC mid-tune {@code T:}) that starts at the
     * row's first measure, if any, and return the staff top pushed down
     * below it.
     */
    public static double layoutSectionTitle(List<PartInfo> parts, int rowStart, double staffTop,
                                     LayoutOptions options, List<TextPlacement> texts) {
        String sectionTitle = sectionTitleAt(parts, rowStart);
        if (sectionTitle == null || !options.showTitleTexts() || !options.isVisible(MarkingCategory.SUBTITLE)) {
            return staffTop;
        }
        double gap = options.staffLineGap();
        double fontSize = gap * 1.8;
        texts.add(new TextPlacement(sectionTitle, options.systemWidth() / 2.0, staffTop + fontSize,
                fontSize, TextPlacement.Align.CENTER, MarkingCategory.SUBTITLE));
        // Clear not just the text itself but a typical beamed run's
        // stem height above the staff below it (the row's actual
        // note positions aren't known yet at this point).
        return staffTop + (fontSize + gap * 4.5);
    }

    /**
     * The section title carried by any part's measure at index {@code i},
     * the row's first measure - or {@code null} if none of them start a new
     * section there.
     */
    private static String sectionTitleAt(List<PartInfo> parts, int i) {
        for (PartInfo p : parts) {
            List<Measure> measures = p.measures();
            if (i < measures.size()) {
                String title = measures.get(i).sectionTitle().orElse(null);
                if (title != null) {
                    return title;
                }
            }
        }
        return null;
    }

    /**
     * Emit ABC {@code W:} "words after tune" text lines below the last
     * system. Returns the y coordinate reached after emitting the block
     * (equal to {@code startY} when no part carries post-tune text).
     *
     * <p>Lines are drawn left-aligned to the same margin used by the
     * title block so a reader sees the verses laid out like typeset
     * lyrics under the score, not squeezed into the last measure.
     */
    public static double layoutPostTuneText(Score score, LayoutOptions options,
                                     double startY, List<TextPlacement> texts) {
        if (!options.showTitleTexts() || !options.isVisible(MarkingCategory.LYRIC)) {
            return startY;
        }
        boolean any = false;
        for (Part part : score.parts()) {
            if (!part.postTuneText().isEmpty()) {
                any = true;
                break;
            }
        }
        if (!any) {
            return startY;
        }
        double gap = options.staffLineGap();
        double fontSize = gap * 1.4;
        double lineHeight = fontSize * 1.3;
        double x = options.leftMargin();
        double y = startY + gap * 1.5;
        for (Part part : score.parts()) {
            for (String line : part.postTuneText()) {
                y += lineHeight;
                texts.add(new TextPlacement(line == null ? "" : line, x, y,
                        fontSize, TextPlacement.Align.LEFT, MarkingCategory.LYRIC));
            }
        }
        return y + gap;
    }

    /**
     * Compute the horizontal space to reserve to the left of every system
     * for part-name / part-abbreviation labels and the bracket column.
     * Returns {@code 0} when no part carries a non-blank name or
     * abbreviation and there are no {@link PartGroup part groups}, so
     * single-part unlabeled scores keep their pre-existing layout.
     *
     * <p>Labels are measured with {@link LayoutOptions#textMetrics()} -
     * the same metrics the painter aligns text with - plus a small padding
     * so labels never abut the system barline. Group-name /
     * abbreviation lengths participate in the same longest-label search.
     * When any group is declared we additionally reserve room for the
     * bracket columns themselves, sized so the outermost column sits
     * {@code (maxGroupNestingDepth + 1) * gap * BRACKET_COLUMN_STEP_GAPS}
     * to the left of {@code contentLeft}.
     *
     * @param score                  the score to inspect
     * @param options                layout options; used for staff-line gap only
     * @param maxGroupNestingDepth   max container count across all groups
     *                               ({@code -1} when the score has none)
     * @return non-negative reserve in layout units
     */
    public static double computeLabelReserve(Score score, LayoutOptions options,
                                      int maxGroupNestingDepth) {
        double gap = options.staffLineGap();
        double fontSize = gap * PART_LABEL_FONT_SIZE_GAPS;
        double widest = 0.0;
        for (Part part : score.parts()) {
            widest = Math.max(widest, labelWidth(label(part, true), fontSize, options));
            widest = Math.max(widest, labelWidth(label(part, false), fontSize, options));
        }
        for (PartGroup group : score.partGroups()) {
            widest = Math.max(widest, labelWidth(group.name(), fontSize, options));
            widest = Math.max(widest, labelWidth(group.abbreviation(), fontSize, options));
        }
        double labelReserve = 0.0;
        if (widest > 0 && options.isVisible(MarkingCategory.PART_LABEL)) {
            labelReserve = widest + gap * PART_LABEL_TRAILING_PAD_GAPS;
        }
        double bracketReserve = 0.0;
        if (maxGroupNestingDepth >= 0) {
            bracketReserve = (maxGroupNestingDepth + 1) * gap * PartGroupLayout.BRACKET_COLUMN_STEP_GAPS;
        }
        return labelReserve + bracketReserve;
    }

    /**
     * Width of a label as measured by the layout's
     * {@link LayoutOptions#textMetrics()}; {@code 0} for {@code null} or
     * blank labels.
     */
    private static double labelWidth(String label, double fontSize, LayoutOptions options) {
        return label == null || label.isBlank() ? 0.0 : options.textMetrics().width(label, fontSize);
    }

    /**
     * Emit the instrument-label {@link TextPlacement} for a part at the
     * given row. Skipped silently when the part carries neither a name nor
     * an abbreviation. On the first row of the layout the full
     * {@code <part-name>} is used; on subsequent rows we prefer
     * {@code <part-abbreviation>} and fall back to the full name when the
     * source did not supply one.
     *
     * @param texts             collector for page-level text placements
     * @param part              the part being labeled
     * @param rowIdx            0-based row index within the layout
     * @param firstStaffOfPart  first staff belonging to the part in this row
     * @param lastStaffOfPart   last staff belonging to the part in this row
     * @param options           layout options; used for font sizing only
     */
    public static void emitPartLabel(List<TextPlacement> texts, Part part, int rowIdx,
                              StaffLayout firstStaffOfPart, StaffLayout lastStaffOfPart,
                              LayoutOptions options) {
        String labelText = label(part, rowIdx == 0);
        if (labelText == null || labelText.isBlank() || !options.isVisible(MarkingCategory.PART_LABEL)) {
            return;
        }
        double gap = options.staffLineGap();
        double fontSize = gap * PART_LABEL_FONT_SIZE_GAPS;
        double top = firstStaffOfPart.lineY(0);
        double bottom = lastStaffOfPart.bottomY();
        double labelY = (top + bottom) / 2.0 + fontSize / 2.0;
        texts.add(new TextPlacement(labelText, options.leftMargin(), labelY,
                fontSize, TextPlacement.Align.LEFT, MarkingCategory.PART_LABEL));
    }

    /** The label of a part on the first or a later system; {@code null} when it is not printed. */
    private static String label(Part part, boolean firstSystem) {
        if (!firstSystem && part.abbreviation() != null) {
            return part.abbreviationPrinted() ? part.abbreviation() : null;
        }
        return part.namePrinted() ? part.name() : null;
    }
}
