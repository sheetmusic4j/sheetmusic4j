package com.sheetmusic4j.engraving.page;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.engraving.text.LyricText;
import com.sheetmusic4j.engraving.analysis.MeasureTimeline;
import com.sheetmusic4j.engraving.analysis.PartInfo;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.NoteAnchor;
import com.sheetmusic4j.engraving.layout.StaffLayout;
import com.sheetmusic4j.engraving.layout.SystemBarline;
import com.sheetmusic4j.engraving.layout.SystemLayout;
import com.sheetmusic4j.engraving.placement.BracketPlacement;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import com.sheetmusic4j.engraving.spacing.HorizontalSpacing;
import com.sheetmusic4j.engraving.spacing.MeasureColumns;
import com.sheetmusic4j.engraving.spacing.MeasureStart;
import com.sheetmusic4j.engraving.spacing.RowPlan;
import com.sheetmusic4j.engraving.staff.RowContext;
import com.sheetmusic4j.engraving.staff.StaffRowEngraver;

/**
 * Lays out each row of a {@link RowPlan} as one {@link SystemLayout}:
 * stacks every part's staves vertically (with room above and below for
 * markings), then adds part labels, the grand-staff brace, the system
 * barline and the part-group brackets.
 */
public final class SystemEngraver {

    /**
     * Additional vertical space (in staff-line gaps) reserved below the last
     * staff of a part when that part carries at least one verse-1 lyric.
     */
    private static final double LYRIC_RESERVE_GAPS = 3.2;

    /**
     * Additional vertical space (in staff-line gaps) reserved below the last
     * staff of a part when that part carries at least one direction placed
     * below the staff (e.g. a dynamic). Sized to match {@link
     * #LYRIC_RESERVE_GAPS} so lyrics and dynamics share the same slot for
     * the MVP; a fine-grained collision policy is a follow-up.
     */
    private static final double DIRECTION_BELOW_RESERVE_GAPS = 3.2;

    /**
     * Additional vertical space (in staff-line gaps) reserved above the top
     * staff of a system when at least one part in that system carries a
     * direction placed above the staff.
     */
    private static final double DIRECTION_ABOVE_RESERVE_GAPS = 3.0;

    /**
     * Additional vertical space (in staff-line gaps) reserved above the top
     * staff of a system when at least one part in that system carries a
     * chord symbol. When both {@link #DIRECTION_ABOVE_RESERVE_GAPS above
     * directions} and chord symbols are present in the same row we sum the
     * two reserves so the two categories don't visually overlap.
     */
    private static final double HARMONY_ABOVE_RESERVE_GAPS = 2.0;

    private final LayoutOptions options;
    private final List<PartInfo> parts;
    private final PartGroupLayout partGroups;
    private final RowPlan plan;
    private final MeasureTimeline timeline;
    private final List<MeasureColumns> columns;
    private final double contentLeft;
    private final List<TextPlacement> texts;
    private final List<NoteAnchor> anchors;
    private final List<SystemLayout> systems = new ArrayList<>();

    /**
     * @param options     layout options
     * @param parts       per-part metadata, in score order
     * @param partGroups  the score's part groups
     * @param plan        row ranges and measure widths
     * @param timeline    musical onset and duration per measure index
     * @param columns     onset columns per measure index
     * @param contentLeft x of the staff content edge / system barline
     * @param texts       page-level text collector
     * @param anchors     note-anchor collector
     */
    public SystemEngraver(LayoutOptions options, List<PartInfo> parts, PartGroupLayout partGroups,
                          RowPlan plan, MeasureTimeline timeline, List<MeasureColumns> columns,
                          double contentLeft,
                          List<TextPlacement> texts, List<NoteAnchor> anchors) {
        this.options = options;
        this.parts = parts;
        this.partGroups = partGroups;
        this.plan = plan;
        this.timeline = timeline;
        this.columns = columns;
        this.contentLeft = contentLeft;
        this.texts = texts;
        this.anchors = anchors;
    }

    /**
     * The systems laid out so far, in row order.
     */
    public List<SystemLayout> systems() {
        return systems;
    }

    /**
     * Lay out row {@code rowIdx} as one system whose content starts at
     * {@code y}, append it to {@link #systems()}, and return the y where the
     * next system starts.
     */
    public double layoutRow(int rowIdx, double y) {
        int[] range = plan.rows().get(rowIdx);
        int start = range[0];
        int endExclusive = range[1];

        double rowHeader = HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, start, options);
        List<Double> rowWidths = HorizontalSpacing.stretchRowWidths(plan.baseWidths(), start, endExclusive,
                Math.max(0, plan.staffWidth() - rowHeader), rowHeader);
        double[][] offsets = measureOffsets(start, endExclusive, rowIdx == 0);
        RowContext row = new RowContext(options, rowIdx == 0, start, endExclusive, rowWidths, rowHeader,
                timeline, plan.pixelsPerQuarter(), columns, offsets[0], offsets[1]);

        double staffTop = TextBlockLayout.layoutSectionTitle(parts, start, y, options, texts);
        RowState state = new RowState(reserveAboveStaves(start, endExclusive, staffTop), parts.size());
        for (int partIdx = 0; partIdx < parts.size(); partIdx++) {
            layoutPart(row, state, partIdx, rowIdx);
        }
        List<SystemBarline> barlinesForRow = new ArrayList<>();
        // A system barline joins staves; a lone staff has none.
        if (state.staves.size() > 1) {
            barlinesForRow.add(new SystemBarline(contentLeft, state.staves.get(0).lineY(0),
                    state.staves.get(state.staves.size() - 1).bottomY(), SystemBarline.LineStyle.THIN));
        }
        partGroups.emit(state.firstStaves, state.lastStaves, contentLeft, options, rowIdx,
                new PartGroupLayout.Output(state.brackets, barlinesForRow, texts));
        systems.add(new SystemLayout(0, y, plan.systemWidth(), state.staves, barlinesForRow, state.brackets));
        return state.staffTop;
    }

    /** What the parts of one row have laid out so far, and where the next staff goes. */
    private static final class RowState {
        final List<StaffLayout> staves = new ArrayList<>();
        final List<BracketPlacement> brackets = new ArrayList<>();
        /** The first and last staff of each part in this row, by part index (null when it has none). */
        final StaffLayout[] firstStaves;
        final StaffLayout[] lastStaves;
        int systemStaffIndex;
        double staffTop;

        RowState(double staffTop, int partCount) {
            this.staffTop = staffTop;
            this.firstStaves = new StaffLayout[partCount];
            this.lastStaves = new StaffLayout[partCount];
        }
    }

    /** Lays out the staves of one part (and its tablature and label) below those before it. */
    private void layoutPart(RowContext row, RowState state, int partIdx, int rowIdx) {
        PartInfo p = parts.get(partIdx);
        StaffLayout first = null;
        StaffLayout last = null;
        int firstAnchorOfPart = anchors.size();
        for (int staffIdx = 0; staffIdx < p.staveCount(); staffIdx++) {
            last = new StaffRowEngraver(row, p, staffIdx, partIdx, state.systemStaffIndex++, contentLeft,
                    state.staffTop, texts, anchors).layout();
            state.staves.add(last);
            first = first == null ? last : first;
            state.staffTop += options.staffHeight() + options.staffSpacing();
        }
        StaffLayout lastStandardStaff = last;
        if (p.tabStrings() > 0 && last != null) {
            last = TablatureLayout.layout(last, p.tabStrings(), state.staffTop, options,
                    anchors.subList(firstAnchorOfPart, anchors.size()), texts);
            state.staves.add(last);
            state.staffTop += last.bottomY() - last.y() + options.staffSpacing();
        }
        if (first != null) {
            TextBlockLayout.emitPartLabel(texts, p.part(), rowIdx, first, last, options);
            if (p.staveCount() > 1) {
                state.brackets.add(new BracketPlacement(contentLeft - options.staffLineGap() * 0.8,
                        first.lineY(0), lastStandardStaff.bottomY(), BracketPlacement.BracketShape.BRACE));
            }
            state.firstStaves[partIdx] = first;
            state.lastStaves[partIdx] = last;
        }
        state.staffTop += belowStaffReserve(p);
    }

    /**
     * For each measure of the row, the latest content start and the largest
     * trailing clearance across every staff of every part (see
     * {@link MeasureStart}), so all staves place their notes in the same
     * span: {@code [0]} holds content offsets, {@code [1]} trailing offsets.
     */
    private double[][] measureOffsets(int start, int endExclusive, boolean firstRow) {
        double[] content = new double[endExclusive - start];
        double[] trailing = new double[endExclusive - start];
        for (int idx = start; idx < endExclusive; idx++) {
            double contentOffset = options.staffLineGap();
            double trailingOffset = options.staffLineGap();
            for (PartInfo p : parts) {
                if (idx >= p.measures().size()) {
                    continue;
                }
                for (int staffIdx = 0; staffIdx < p.staveCount(); staffIdx++) {
                    MeasureStart measureStart = MeasureStart.of(p, staffIdx, idx, idx == start,
                            idx == endExclusive - 1, firstRow, options);
                    contentOffset = Math.max(contentOffset, measureStart.contentOffset());
                    trailingOffset = Math.max(trailingOffset, measureStart.trailingOffset());
                }
            }
            content[idx - start] = contentOffset;
            trailing[idx - start] = trailingOffset;
        }
        return new double[][]{content, trailing};
    }

    /**
     * Push the row's first staff down to make room for directions and chord
     * symbols drawn above it, when any part carries them within the row.
     */
    private double reserveAboveStaves(int start, int endExclusive, double staffTop) {
        boolean rowHasAboveDirections = false;
        boolean rowHasHarmony = false;
        for (PartInfo p : parts) {
            if (!rowHasAboveDirections && p.hasDirectionsAboveInRange(start, endExclusive)) {
                rowHasAboveDirections = true;
            }
            if (!rowHasHarmony && p.hasHarmonyInRange(start, endExclusive)) {
                rowHasHarmony = true;
            }
            if (rowHasAboveDirections && rowHasHarmony) {
                break;
            }
        }
        if (rowHasAboveDirections) {
            staffTop += options.staffLineGap() * DIRECTION_ABOVE_RESERVE_GAPS;
        }
        if (rowHasHarmony) {
            staffTop += options.staffLineGap() * HARMONY_ABOVE_RESERVE_GAPS;
        }
        return staffTop;
    }

    /**
     * Extra space below a part's last staff for its lyrics and below-staff
     * directions, which share one slot.
     */
    private double belowStaffReserve(PartInfo p) {
        double belowReserve = 0.0;
        if (p.hasLyrics()) {
            belowReserve = Math.max(belowReserve,
                    options.staffLineGap()
                            * (LYRIC_RESERVE_GAPS + (p.lyricVerses() - 1) * LyricText.VERSE_HEIGHT_GAPS));
        }
        if (p.hasDirectionsBelow()) {
            belowReserve = Math.max(belowReserve,
                    options.staffLineGap() * DIRECTION_BELOW_RESERVE_GAPS);
        }
        return belowReserve;
    }
}
