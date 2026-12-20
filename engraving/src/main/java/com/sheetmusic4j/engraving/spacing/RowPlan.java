package com.sheetmusic4j.engraving.spacing;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.engraving.analysis.MeasureTimeline;
import com.sheetmusic4j.engraving.analysis.PartInfo;
import com.sheetmusic4j.engraving.layout.LayoutMode;
import com.sheetmusic4j.engraving.layout.LayoutOptions;

/**
 * How the score's measures are split into rows (systems) and how wide each
 * measure is before per-row stretching.
 *
 * @param rows             {@code [start, endExclusive)} measure ranges, one per row
 * @param baseWidths       natural width per measure index (STRIP: time-proportional width)
 * @param staffWidth       width available to a staff (header + measures)
 * @param systemWidth      total width of a system including margins
 * @param pixelsPerQuarter global time scale in STRIP mode, {@code 0} in PAGE mode
 */
public record RowPlan(List<int[]> rows, List<Double> baseWidths, double staffWidth, double systemWidth,
                      double pixelsPerQuarter) {

    /** How far measures may be squeezed below their natural width to keep the source document's systems. */
    private static final double MAX_BREAK_COMPRESSION = 0.6;

    /**
     * Plan the rows for the given layout mode.
     *
     * <p>In STRIP mode the horizontal axis is time-proportional: every
     * measure is sized to its musical duration via one global
     * pixels-per-quarter, so a constant-tempo playback cursor moves at
     * constant pixel speed (equal note durations occupy equal width, with no
     * notation "fill" gap before a barline), and everything sits on one row.
     * In PAGE mode measures get their natural width (see
     * {@link MeasureColumns#naturalWidth}) and are packed greedily into rows
     * of {@link LayoutOptions#systemWidth()}, each row then being stretched
     * to fill the system.
     */
    public static RowPlan of(List<PartInfo> parts, List<MeasureColumns> columns, MeasureTimeline timeline,
                             int measureCount, double contentLeft, LayoutOptions options) {
        double firstSystemHeader = HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, 0, options);
        if (options.layoutMode() == LayoutMode.STRIP) {
            double pixelsPerQuarter = HorizontalSpacing.stripPixelsPerQuarter(columns, options);
            List<Double> baseWidths = new ArrayList<>(measureCount);
            double contentSum = 0.0;
            for (int m = 0; m < measureCount; m++) {
                double durQ = timeline.duration(m);
                double w = durQ > 0 ? durQ * pixelsPerQuarter : columns.get(m).minWidth(options);
                baseWidths.add(w);
                contentSum += w;
            }
            double systemWidth = contentLeft + firstSystemHeader + contentSum + options.rightMargin();
            double staffWidth = firstSystemHeader + contentSum;
            List<int[]> rows = new ArrayList<>();
            rows.add(new int[]{0, measureCount});
            return new RowPlan(rows, baseWidths, staffWidth, systemWidth, pixelsPerQuarter);
        }
        double systemWidth = options.systemWidth();
        double staffWidth = options.systemWidth() - contentLeft - options.rightMargin();
        List<Double> baseWidths = new ArrayList<>(measureCount);
        for (int m = 0; m < columns.size(); m++) {
            baseWidths.add(columns.get(m).naturalWidth(options) + MeasureStart.changeWidth(parts, m, options));
        }
        List<Double> squeezedWidths = new ArrayList<>(measureCount);
        for (int m = 0; m < columns.size(); m++) {
            squeezedWidths.add(Math.max(columns.get(m).minWidth(options) + MeasureStart.changeWidth(parts, m, options),
                    baseWidths.get(m) * MAX_BREAK_COMPRESSION));
        }
        List<int[]> rows = computeRowRanges(baseWidths, squeezedWidths, staffWidth, firstSystemHeader, parts,
                options);
        return new RowPlan(rows, baseWidths, staffWidth, systemWidth, 0.0);
    }

    /**
     * Greedy row-break: pack measures into rows so the sum of their base
     * widths plus the row's header does not exceed the available staff
     * width. Each row contains at least one measure.
     */
    private static List<int[]> computeRowRanges(List<Double> baseWidths, List<Double> squeezedWidths,
                                                double staffWidth,
                                                double firstSystemHeader, List<PartInfo> parts,
                                                LayoutOptions options) {
        List<int[]> rows = new ArrayList<>();
        int n = baseWidths.size();
        if (n == 0) {
            return rows;
        }
        // A document without breaks of its own says nothing about where its systems end.
        boolean followDocument = hasDocumentBreaks(parts, n) && documentBreaksFit(squeezedWidths, staffWidth, firstSystemHeader, parts, options);
        int start = 0;
        double header = firstSystemHeader;
        double cursor = header;
        for (int i = 0; i < n; i++) {
            double w = baseWidths.get(i);
            boolean full = !followDocument && cursor + w > staffWidth + 1e-6;
            if (i > start && (full || forcesBreak(parts, i) || followDocument && prefersBreak(parts, i))) {
                rows.add(new int[]{start, i});
                start = i;
                header = HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, start, options);
                cursor = header + w;
            } else {
                cursor += w;
            }
        }
        rows.add(new int[]{start, n});
        return rows;
    }

    /**
     * Whether every system of the source document's own layout fits the
     * staff width. Following only some of its breaks would leave stray short
     * rows, so they are followed either all or not at all.
     */
    private static boolean documentBreaksFit(List<Double> baseWidths, double staffWidth,
                                             double firstSystemHeader, List<PartInfo> parts,
                                             LayoutOptions options) {
        double cursor = firstSystemHeader;
        for (int i = 0; i < baseWidths.size(); i++) {
            if (i > 0 && (prefersBreak(parts, i) || forcesBreak(parts, i))) {
                cursor = HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, i, options);
            }
            cursor += baseWidths.get(i);
            if (cursor > staffWidth + 1e-6) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasDocumentBreaks(List<PartInfo> parts, int measureCount) {
        for (int i = 1; i < measureCount; i++) {
            if (prefersBreak(parts, i)) {
                return true;
            }
        }
        return false;
    }

    private static boolean prefersBreak(List<PartInfo> parts, int i) {
        return parts.stream().anyMatch(p -> i < p.measures().size() && p.measures().get(i).preferSystemBreak());
    }

    /**
     * Whether any part explicitly requires a fresh system to start at
     * measure index {@code i} (e.g. an ABC mid-tune section title), rather
     * than being packed onto the end of the previous row.
     */
    private static boolean forcesBreak(List<PartInfo> parts, int i) {
        for (PartInfo p : parts) {
            List<Measure> measures = p.measures();
            if (i < measures.size() && measures.get(i).forceSystemBreak()) {
                return true;
            }
        }
        return false;
    }
}
