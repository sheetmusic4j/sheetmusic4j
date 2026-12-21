package com.sheetmusic4j.engraving.staff;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.engraving.layout.TextMetrics;
import com.sheetmusic4j.engraving.placement.BeamPlacement;
import com.sheetmusic4j.engraving.placement.GlyphPlacement;
import com.sheetmusic4j.engraving.placement.StemPlacement;
import com.sheetmusic4j.engraving.placement.TextPlacement;
import com.sheetmusic4j.engraving.placement.TupletPlacement;

/** Lifts texts above a staff clear of the notation drawn there and of each other. */
final class TextCollisions {

    private static final int MAX_LIFTS = 12;
    /** Metric estimates run short for symbols such as the flat sign. */
    private static final double WIDTH_ALLOWANCE = 1.2;

    /** An axis-aligned area, y growing downwards. */
    record Box(double left, double top, double right, double bottom) {
        boolean overlaps(Box other, double margin) {
            return left < other.right + margin && right > other.left - margin
                    && top < other.bottom && bottom > other.top;
        }
    }

    private final double gap;
    private final TextMetrics metrics;
    private final List<Box> obstacles = new ArrayList<>();

    TextCollisions(double staffY, double gap, TextMetrics metrics, List<GlyphPlacement> glyphs,
                   List<StemPlacement> stems, List<BeamPlacement> beams, List<TupletPlacement> tuplets) {
        this.gap = gap;
        this.metrics = metrics;
        glyphs.stream().filter(g -> g.y() < staffY + gap).forEach(this::addGlyph);
        stems.forEach(this::addStem);
        beams.forEach(this::addBeam);
        tuplets.stream().filter(TupletPlacement::above).forEach(this::addTuplet);
    }

    /** The text moved up until it touches nothing; it then becomes an obstacle for the texts after it. */
    TextPlacement lift(TextPlacement text) {
        double width = metrics.width(text.text(), text.fontSize()) * WIDTH_ALLOWANCE;
        double left = switch (text.align()) {
            case LEFT -> text.x();
            case CENTER -> text.x() - width / 2.0;
            case RIGHT -> text.x() - width;
        };
        double y = text.y();
        for (int attempt = 0; attempt < MAX_LIFTS; attempt++) {
            Box hit = highestHit(boxOf(left, width, y, text.fontSize()));
            if (hit == null) {
                break;
            }
            y = hit.top() - 0.25 * text.fontSize() - 0.1 * gap;
        }
        obstacles.add(boxOf(left, width, y, text.fontSize()));
        return y == text.y() ? text : new TextPlacement(text.text(), text.x(), y, text.fontSize(), text.align(),
                text.category(), text.boxed());
    }

    private static Box boxOf(double left, double width, double baseline, double fontSize) {
        return new Box(left, baseline - 0.85 * fontSize, left + width, baseline + 0.25 * fontSize);
    }

    private Box highestHit(Box box) {
        Box hit = null;
        for (Box obstacle : obstacles) {
            if (box.overlaps(obstacle, 0.1 * gap) && (hit == null || obstacle.top() < hit.top())) {
                hit = obstacle;
            }
        }
        return hit;
    }

    private void addGlyph(GlyphPlacement g) {
        obstacles.add(new Box(g.x() - 0.1 * gap, g.y() - 0.75 * gap, g.x() + 1.3 * gap, g.y() + 0.5 * gap));
    }

    private void addStem(StemPlacement stem) {
        obstacles.add(new Box(stem.x() - 0.1 * gap, Math.min(stem.y1(), stem.y2()), stem.x() + 0.1 * gap,
                Math.max(stem.y1(), stem.y2())));
    }

    /** A beam is a slanted bar, so it is cut into pieces about a staff gap wide. */
    private void addBeam(BeamPlacement beam) {
        double length = beam.x2() - beam.x1();
        int pieces = Math.max(1, (int) Math.ceil(length / gap));
        for (int i = 0; i < pieces; i++) {
            double t0 = (double) i / pieces;
            double t1 = (double) (i + 1) / pieces;
            double y0 = beam.y1() + (beam.y2() - beam.y1()) * t0;
            double y1 = beam.y1() + (beam.y2() - beam.y1()) * t1;
            obstacles.add(new Box(beam.x1() + length * t0, Math.min(y0, y1) - 0.3 * gap,
                    beam.x1() + length * t1, Math.max(y0, y1) + 0.3 * gap));
        }
    }

    private void addTuplet(TupletPlacement tuplet) {
        double mid = (tuplet.x1() + tuplet.x2()) / 2.0;
        double left = tuplet.bracket() ? tuplet.x1() : mid - gap;
        double right = tuplet.bracket() ? tuplet.x2() : mid + gap;
        obstacles.add(new Box(left, tuplet.y() - 1.3 * gap, right, tuplet.y() + 0.5 * gap));
    }
}
