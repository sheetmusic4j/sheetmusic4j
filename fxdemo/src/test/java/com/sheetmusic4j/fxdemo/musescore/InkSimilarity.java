package com.sheetmusic4j.fxdemo.musescore;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;

/**
 * Ink-based similarity of two engravings drawn at the same scale.
 *
 * <p>Only dark pixels count, so white paper cannot inflate the score (a blank page scores 0). Both
 * images are aligned on the start of their first staff, without any scaling. The score is the F1
 * of "our ink that has reference ink within {@link #TOLERANCE_PX}" and the reverse.
 *
 * <p>{@code symbols} ignores long horizontal runs (staff lines), which otherwise dominate the ink
 * and hide misplaced notes; {@code full} keeps them and so also reflects staff and system placement.
 */
final class InkSimilarity {

    /** 0.2 staff spaces at the fixtures' 10 px staff space. */
    static final int TOLERANCE_PX = 2;
    private static final int STAFF_LINE_MIN_RUN = 40;
    private static final int STAFF_ANCHOR_MIN_RUN = 200;
    /** The fixtures and Sheetmusic4J's default layout both use this staff line distance. */
    private static final int STAFF_SPACE_PX = 10;
    private static final int INK_LUMINANCE = 160;

    record Result(double symbols, double full, BufferedImage overlay) {
    }

    private InkSimilarity() {
    }

    static Result compare(BufferedImage ours, BufferedImage reference) {
        return compare(ours, reference, Integer.MAX_VALUE);
    }

    /**
     * Like {@link #compare(BufferedImage, BufferedImage)}, but only the ink within {@code width} pixels of the
     * start of the first staff counts: the clef, key, time signature, barline and the first notes.
     */
    static Result compare(BufferedImage ours, BufferedImage reference, int width) {
        return compare(ours, reference, width, Integer.MAX_VALUE);
    }

    /**
     * Like {@link #compare(BufferedImage, BufferedImage, int)}, and only the ink down to {@code height} pixels
     * below the top line of the first staff counts: the first system of a page of several.
     */
    static Result compare(BufferedImage ours, BufferedImage reference, int width, int height) {
        boolean[][] a = mask(ours);
        boolean[][] b = mask(reference);
        Point originA = staffOrigin(a);
        Point originB = staffOrigin(b);
        // Shift both so the first staff starts at the same pixel, on a canvas that holds both.
        int left = Math.max(originA.x, originB.x);
        int top = Math.max(originA.y, originB.y);
        int w = left + Math.max(a[0].length - originA.x, b[0].length - originB.x);
        int h = top + Math.max(a.length - originA.y, b.length - originB.y);
        a = shift(a, left - originA.x, top - originA.y, w, h);
        b = shift(b, left - originB.x, top - originB.y, w, h);
        a = cutBelow(cutRightOf(a, saturatedSum(left, width)), saturatedSum(top, height));
        b = cutBelow(cutRightOf(b, saturatedSum(left, width)), saturatedSum(top, height));
        return new Result(f1(withoutStaffLines(a), withoutStaffLines(b)), f1(a, b), overlay(a, b));
    }

    private static int saturatedSum(int a, int b) {
        return (int) Math.min(Integer.MAX_VALUE, (long) a + b);
    }

    /** The ink above row {@code y}; the rest is cleared. */
    private static boolean[][] cutBelow(boolean[][] m, int y) {
        if (y >= m.length) {
            return m;
        }
        boolean[][] out = new boolean[m.length][];
        for (int row = 0; row < m.length; row++) {
            out[row] = row < y ? m[row] : new boolean[m[row].length];
        }
        return out;
    }

    /** The ink left of column {@code x}; the rest is cleared. */
    private static boolean[][] cutRightOf(boolean[][] m, int x) {
        if (x >= m[0].length) {
            return m;
        }
        boolean[][] out = new boolean[m.length][];
        for (int y = 0; y < m.length; y++) {
            out[y] = m[y].clone();
            java.util.Arrays.fill(out[y], Math.max(0, x), out[y].length, false);
        }
        return out;
    }

    /** Left end of the top line of the first five-line staff, or (0, 0) without one. */
    private static Point staffOrigin(boolean[][] m) {
        for (int y = 0; y + 4 * STAFF_SPACE_PX + 1 < m.length; y++) {
            int x = longRunStart(m[y]);
            if (x >= 0 && linesBelow(m, y, x)) {
                return new Point(x, y);
            }
        }
        return new Point(0, 0);
    }

    /** Whether four more lines follow, starting at the same x; a beam near a staff does not. */
    private static boolean linesBelow(boolean[][] m, int y, int x) {
        for (int line = 1; line < 5; line++) {
            int at = y + line * STAFF_SPACE_PX;
            if (!startsAt(m[at - 1], x) && !startsAt(m[at], x) && !startsAt(m[at + 1], x)) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsAt(boolean[] row, int x) {
        int start = longRunStart(row);
        return start >= 0 && Math.abs(start - x) <= TOLERANCE_PX;
    }

    private static int longRunStart(boolean[] row) {
        int start = 0;
        for (int x = 0; x < row.length; x++) {
            if (!row[x]) {
                start = x + 1;
            } else if (x - start >= STAFF_ANCHOR_MIN_RUN) {
                return start;
            }
        }
        return -1;
    }

    private static boolean[][] shift(boolean[][] m, int dx, int dy, int w, int h) {
        boolean[][] out = new boolean[h][w];
        for (int y = 0; y < m.length; y++) {
            System.arraycopy(m[y], 0, out[y + dy], dx, m[y].length);
        }
        return out;
    }

    private static double f1(boolean[][] a, boolean[][] b) {
        double precision = covered(a, b);
        double recall = covered(b, a);
        return precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
    }

    /** Fraction of the ink in {@code from} that has ink in {@code in} nearby. */
    private static double covered(boolean[][] from, boolean[][] in) {
        long total = 0;
        long hit = 0;
        for (int y = 0; y < from.length; y++) {
            for (int x = 0; x < from[y].length; x++) {
                if (from[y][x]) {
                    total++;
                    if (near(in, x, y)) {
                        hit++;
                    }
                }
            }
        }
        return total == 0 ? 0 : (double) hit / total;
    }

    private static boolean near(boolean[][] m, int x, int y) {
        for (int yy = Math.max(0, y - TOLERANCE_PX); yy <= Math.min(m.length - 1, y + TOLERANCE_PX); yy++) {
            for (int xx = Math.max(0, x - TOLERANCE_PX); xx <= Math.min(m[yy].length - 1, x + TOLERANCE_PX); xx++) {
                if (m[yy][xx]) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean[][] mask(BufferedImage image) {
        BufferedImage flat = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = flat.createGraphics();
        g.setColor(Color.WHITE); // MuseScore PNGs have a transparent background
        g.fillRect(0, 0, flat.getWidth(), flat.getHeight());
        g.drawImage(image, 0, 0, null);
        g.dispose();
        boolean[][] mask = new boolean[flat.getHeight()][flat.getWidth()];
        for (int y = 0; y < mask.length; y++) {
            for (int x = 0; x < mask[y].length; x++) {
                int rgb = flat.getRGB(x, y);
                double lum = 0.299 * ((rgb >> 16) & 0xFF) + 0.587 * ((rgb >> 8) & 0xFF) + 0.114 * (rgb & 0xFF);
                mask[y][x] = lum < INK_LUMINANCE;
            }
        }
        return mask;
    }

    private static boolean[][] withoutStaffLines(boolean[][] m) {
        boolean[][] out = new boolean[m.length][];
        for (int y = 0; y < m.length; y++) {
            out[y] = m[y].clone();
            int start = 0;
            for (int x = 0; x <= m[y].length; x++) {
                if (x == m[y].length || !m[y][x]) {
                    if (x - start >= STAFF_LINE_MIN_RUN) {
                        java.util.Arrays.fill(out[y], start, x, false);
                    }
                    start = x + 1;
                }
            }
        }
        return out;
    }

    /** Black: both. Red: only Sheetmusic4J. Blue: only MuseScore. */
    private static BufferedImage overlay(boolean[][] ours, boolean[][] reference) {
        BufferedImage image = new BufferedImage(ours[0].length, ours.length, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < ours.length; y++) {
            for (int x = 0; x < ours[y].length; x++) {
                Color c = ours[y][x] && reference[y][x] ? Color.BLACK
                        : ours[y][x] ? Color.RED
                        : reference[y][x] ? Color.BLUE : Color.WHITE;
                image.setRGB(x, y, c.getRGB());
            }
        }
        return image;
    }
}
