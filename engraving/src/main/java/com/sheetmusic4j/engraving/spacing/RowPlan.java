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

    /** How far measures may be squeezed below their natural width to avoid a last system of one bar. */
    private static final double PACK_COMPRESSION = 0.85;

    /** The share of the document's systems that must fit for its breaks to be followed at all. */
    private static final double MIN_FITTING_SYSTEMS = 0.75;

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
     * of {@link LayoutOptions#systemWidth()}, somewhat squeezed if that avoids a lone last bar, each row then being stretched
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
        List<Double> squeezedWidths = squeezed(parts, columns, baseWidths, MAX_BREAK_COMPRESSION, options);
        List<int[]> rows = computeRowRanges(baseWidths, squeezedWidths, staffWidth, firstSystemHeader, parts,
                options);
        if (rows.size() > 1 && rows.getLast()[1] - rows.getLast()[0] == 1) {
            List<int[]> tighter = computeRowRanges(squeezed(parts, columns, baseWidths, PACK_COMPRESSION, options),
                    squeezedWidths, staffWidth, firstSystemHeader, parts, options);
            if (tighter.size() < rows.size()) {
                rows = tighter;
            }
        }
        return new RowPlan(rows, baseWidths, staffWidth, systemWidth, 0.0);
    }

    /** Measure widths scaled down by {@code factor}, though never below what their notes need. */
    private static List<Double> squeezed(List<PartInfo> parts, List<MeasureColumns> columns, List<Double> baseWidths,
                                         double factor, LayoutOptions options) {
        List<Double> widths = new ArrayList<>(columns.size());
        for (int m = 0; m < columns.size(); m++) {
            widths.add(Math.max(columns.get(m).minWidth(options) + MeasureStart.changeWidth(parts, m, options),
                    baseWidths.get(m) * factor));
        }
        return widths;
    }

    /** The widths rows are packed with: each measure's base width, the staff width and the first row's header. */
    private record Packing(List<Double> baseWidths, double staffWidth, double firstSystemHeader) {
    }

    /**
     * Split the measures into rows. A document whose own systems mostly fit (squeezed if needed) keeps them,
     * and only a system that does not fit is split further; otherwise rows are packed by width, honouring
     * forced breaks only.
     */
    private static List<int[]> computeRowRanges(List<Double> baseWidths, List<Double> squeezedWidths,
                                                double staffWidth, double firstSystemHeader, List<PartInfo> parts,
                                                LayoutOptions options) {
        List<int[]> rows = new ArrayList<>();
        int n = baseWidths.size();
        if (n == 0) {
            return rows;
        }
        Packing packing = new Packing(baseWidths, staffWidth, firstSystemHeader);
        // A document without breaks of its own says nothing about where its systems end.
        List<int[]> systems = hasDocumentBreaks(parts, n) ? documentSystems(n, parts) : List.of();
        List<Boolean> fits = systems.stream()
                .map(system -> fits(system, squeezedWidths, packing, parts, options)).toList();
        if (!systems.isEmpty() && fits.stream().filter(f -> f).count() >= systems.size() * MIN_FITTING_SYSTEMS) {
            for (int k = 0; k < systems.size(); k++) {
                int[] system = systems.get(k);
                if (Boolean.TRUE.equals(fits.get(k))) {
                    rows.add(system);
                } else {
                    pack(rows, system[0], system[1], packing, parts, options);
                }
            }
        } else {
            pack(rows, 0, n, packing, parts, options);
        }
        return rows;
    }

    /** The systems the document itself breaks its measures into. */
    private static List<int[]> documentSystems(int measureCount, List<PartInfo> parts) {
        List<int[]> systems = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= measureCount; i++) {
            if (i == measureCount || prefersBreak(parts, i) || forcesBreak(parts, i)) {
                systems.add(new int[]{start, i});
                start = i;
            }
        }
        return systems;
    }

    private static boolean fits(int[] system, List<Double> squeezedWidths, Packing packing, List<PartInfo> parts,
                                LayoutOptions options) {
        int start = system[0];
        if (system[1] - start == 1) {
            return true;
        }
        double width = start == 0
                ? packing.firstSystemHeader()
                : HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, start, options);
        for (int m = start; m < system[1]; m++) {
            width += squeezedWidths.get(m);
        }
        return width <= packing.staffWidth() + 1e-6;
    }

    /**
     * Greedy row-break of measures {@code [from, to)}: pack measures into rows so the sum of their base
     * widths plus the row's header does not exceed the available staff width. Each row has at least one measure.
     */
    private static void pack(List<int[]> rows, int from, int to, Packing packing, List<PartInfo> parts,
                             LayoutOptions options) {
        int start = from;
        double cursor = from == 0
                ? packing.firstSystemHeader()
                : HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, from, options);
        for (int i = from; i < to; i++) {
            double w = packing.baseWidths().get(i);
            if (i > start && (cursor + w > packing.staffWidth() + 1e-6 || forcesBreak(parts, i))) {
                rows.add(new int[]{start, i});
                start = i;
                cursor = HorizontalSpacing.maxHeaderAdvanceAtRowStart(parts, start, options) + w;
            } else {
                cursor += w;
            }
        }
        rows.add(new int[]{start, to});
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
