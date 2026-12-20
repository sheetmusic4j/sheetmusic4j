package com.sheetmusic4j.engraving.staff;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.engraving.layout.LayoutOptions;

import static com.sheetmusic4j.engraving.staff.StaffGeometry.MIDDLE_LINE_STAFF_STEP;
import static com.sheetmusic4j.engraving.staff.StaffGeometry.hasStemForType;
import static com.sheetmusic4j.engraving.staff.StaffGeometry.staffStep;

/**
 * Stem direction and tip for every time-consuming element of one measure on
 * one staff, indexed parallel to that element list.
 *
 * <p>Elements are first given their own {@link #naturalStem} independently
 * - in a measure where several voices share the staff, odd voices stem up
 * and even voices stem down unless the source says otherwise - then every
 * level-1 beam run (start..end, tracked per voice) shares one direction, and
 * its tips lie on one straight beam. The beam slants from the first note
 * towards the last by part of their distance, at most one staff space; it is
 * flat when an inner note reaches further than both ends. A beamed stem may be
 * half a staff space shorter than it would be on its own.
 */
public final class StemPlan {

    private static final double STEM_LENGTH_GAPS = 3.5;
    /** Share of the height difference between a run's end notes that its beam follows. */
    private static final double BEAM_SLANT_RATIO = 0.5;
    private static final double MAX_BEAM_SLANT_GAPS = 1.0;
    /** How much shorter than a lone stem a beamed stem may be. */
    private static final double BEAMED_STEM_ALLOWANCE_GAPS = 0.5;

    private final double[] tipY;
    private final boolean[] stemUp;
    private final boolean[] hasStem;

    private StemPlan(double[] tipY, boolean[] stemUp, boolean[] hasStem) {
        this.tipY = tipY;
        this.stemUp = stemUp;
        this.hasStem = hasStem;
    }

    /**
     * Stem of one element.
     *
     * @param present whether the element has a stem at all
     * @param up      stem direction (meaningless when not present)
     * @param tipY    y of the stem tip / beam (meaningless when not present)
     */
    public record Stem(boolean present, boolean up, double tipY) {
    }

    /**
     * Stem of the {@code i}-th element of the list the plan was computed for.
     */
    public Stem stem(int i) {
        return new Stem(hasStem[i], stemUp[i], tipY[i]);
    }

    /**
     * The highest point (smallest y) any up-stem or its beam reaches,
     * or {@code staffY} when nothing reaches above the staff top. Lets an
     * ABOVE-placed direction (a tempo marking, say) be pushed clear of it
     * instead of using a fixed offset from the staff - beams above notes
     * with several ledger lines can reach well above a "normal" fixed
     * clearance would assume.
     */
    public double topY(double staffY) {
        double top = staffY;
        for (int i = 0; i < tipY.length; i++) {
            if (hasStem[i] && stemUp[i]) {
                top = Math.min(top, tipY[i]);
            }
        }
        return top;
    }

    /**
     * @param elements    the staff's placed elements in this measure, in
     *                    document order
     * @param polyphonic  whether more than one voice shares the staff here
     * @param x           horizontal position of each element, parallel to {@code elements}
     */
    public static StemPlan compute(List<MusicElement> elements, Clef clef, double staffY, LayoutOptions options,
                                   boolean polyphonic, double[] x) {
        double[] outTipY = new double[elements.size()];
        boolean[] outStemUp = new boolean[elements.size()];
        boolean[] outHasStem = new boolean[elements.size()];
        for (int i = 0; i < elements.size(); i++) {
            NaturalStem ns = naturalStem(elements.get(i), staffY, clef, options, polyphonic, null);
            outHasStem[i] = ns != null;
            if (ns != null) {
                outStemUp[i] = ns.stemUp();
                outTipY[i] = ns.tipY();
            }
        }
        Map<MeasureTiming.VoiceKey, Integer> runStarts = new HashMap<>();
        for (int i = 0; i < elements.size(); i++) {
            Beam.State state = beamLevelState(elements.get(i), 1);
            if (state == null) {
                continue;
            }
            MeasureTiming.VoiceKey voice = MeasureTiming.voiceKey(elements.get(i));
            Integer open = runStarts.get(voice);
            if (state == Beam.State.BEGIN) {
                runStarts.put(voice, i);
            } else if (state == Beam.State.END && open != null) {
                int runStart = open;
                List<Integer> run = new ArrayList<>();
                for (int j = runStart; j <= i; j++) {
                    if (MeasureTiming.voiceKey(elements.get(j)).equals(voice)) {
                        run.add(j);
                    }
                }
                boolean up = runDirection(elements, run, clef, polyphonic, outStemUp[runStart]);
                for (int j : run) {
                    outStemUp[j] = up;
                    // The tip of a note whose own stem points the other way lies on the wrong side.
                    NaturalStem forced = naturalStem(elements.get(j), staffY, clef, options, polyphonic, up);
                    if (forced != null) {
                        outTipY[j] = forced.tipY();
                    }
                }
                beam(run, up, x, outTipY, outHasStem, options.staffLineGap());
                runStarts.remove(voice);
            }
        }
        return new StemPlan(outTipY, outStemUp, outHasStem);
    }

    /**
     * The one direction a beamed run shares: an explicit stem on any of its notes, else the voice when several
     * share the staff, else the note of the whole run farthest from the middle line (not just the first note).
     *
     * @param firstUp the direction the run's first element would have on its own
     */
    private static boolean runDirection(List<MusicElement> elements, List<Integer> run, Clef clef,
                                        boolean polyphonic, boolean firstUp) {
        int farthest = -1;
        int farthestStep = MIDDLE_LINE_STAFF_STEP;
        for (int j : run) {
            List<Note> notes = elements.get(j) instanceof Chord chord ? chord.notes()
                    : elements.get(j) instanceof Note note ? List.of(note) : List.<Note>of();
            for (Note note : notes) {
                if (note.stemUp().isPresent()) {
                    return note.stemUp().get();
                }
                int step = staffStep(note.pitch(), clef);
                int dist = Math.abs(step - MIDDLE_LINE_STAFF_STEP);
                if (dist > farthest) {
                    farthest = dist;
                    farthestStep = step;
                }
            }
        }
        return polyphonic || farthest < 0 ? firstUp : farthestStep >= MIDDLE_LINE_STAFF_STEP;
    }

    /** Moves the tips of a beamed run onto one line, lengthening stems where needed. */
    private static void beam(List<Integer> run, boolean up, double[] x, double[] tipY, boolean[] hasStem,
                             double gap) {
        List<Integer> stems = run.stream().filter(j -> hasStem[j]).toList();
        if (stems.isEmpty()) {
            return;
        }
        int first = stems.get(0);
        int last = stems.get(stems.size() - 1);
        // Positive "reach" means further in the stem direction.
        double sign = up ? -1 : 1;
        double ends = Math.max(sign * tipY[first], sign * tipY[last]);
        boolean concave = stems.stream().anyMatch(j -> j != first && j != last && sign * tipY[j] > ends);
        double slope = 0;
        if (!concave && x[last] > x[first]) {
            double difference = tipY[last] - tipY[first];
            double slant = Math.signum(difference)
                    * Math.min(Math.abs(difference) * BEAM_SLANT_RATIO, MAX_BEAM_SLANT_GAPS * gap);
            slope = slant / (x[last] - x[first]);
        }
        double start = -Double.MAX_VALUE;
        for (int j : stems) {
            start = Math.max(start, sign * (tipY[j] - slope * (x[j] - x[first])));
        }
        for (int j : run) {
            tipY[j] = sign * (start - BEAMED_STEM_ALLOWANCE_GAPS * gap) + slope * (x[j] - x[first]);
        }
    }

    /**
     * A note/chord's stem direction and tip, computed from its own pitch(es)
     * alone - before any beam-run-wide sharing is applied.
     */
    private record NaturalStem(boolean stemUp, double tipY) {
    }

    /**
     * Direction and length a single note or chord's stem would have in
     * isolation, or {@code null} for elements with no stem (rests,
     * whole/breve/long/maxima notes): explicit {@code <stem>} wins when
     * present (checking every note of a chord, since MusicXML normally
     * repeats the same value on each), otherwise the voice decides when
     * several voices share the staff, otherwise the pitch farthest from
     * the middle line decides. The tip is measured from the pitch
     * <em>extreme</em> in the stem direction - the highest notehead for
     * stem-up, lowest for stem-down - across every note of a chord, not
     * just one, so it's guaranteed to clear every notehead the stem passes
     * through.
     */
    private static NaturalStem naturalStem(MusicElement element, double staffY, Clef clef, LayoutOptions options,
                                           boolean polyphonic, Boolean beamUp) {
        double gap = options.staffLineGap();
        if (element instanceof Note note) {
            if (!hasStemForType(note.type())) {
                return null;
            }
            int step = staffStep(note.pitch(), clef);
            double y = staffY + step * (gap / 2.0);
            boolean stemUp = beamUp != null ? beamUp : note.stemUp().orElse(polyphonic
                    ? note.voice() % 2 == 1
                    : step >= MIDDLE_LINE_STAFF_STEP);
            double tipY = stemUp ? y - gap * STEM_LENGTH_GAPS : y + gap * STEM_LENGTH_GAPS;
            return new NaturalStem(stemUp, tipY);
        }
        if (element instanceof Chord chord) {
            List<Note> notes = chord.notes();
            if (notes.isEmpty() || !hasStemForType(notes.get(0).type())) {
                return null;
            }
            Note outerNote = notes.get(0);
            int outerDist = -1;
            Boolean explicitStemUp = null;
            double minY = Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            for (Note note : notes) {
                int step = staffStep(note.pitch(), clef);
                double noteY = staffY + step * (gap / 2.0);
                minY = Math.min(minY, noteY);
                maxY = Math.max(maxY, noteY);
                int dist = Math.abs(step - MIDDLE_LINE_STAFF_STEP);
                if (dist > outerDist) {
                    outerDist = dist;
                    outerNote = note;
                }
                if (explicitStemUp == null && note.stemUp().isPresent()) {
                    explicitStemUp = note.stemUp().get();
                }
            }
            boolean stemUp = beamUp != null
                    ? beamUp
                    : explicitStemUp != null
                    ? explicitStemUp
                    : polyphonic
                        ? chord.voice() % 2 == 1
                        : staffStep(outerNote.pitch(), clef) >= MIDDLE_LINE_STAFF_STEP;
            double tipY = stemUp ? minY - gap * STEM_LENGTH_GAPS : maxY + gap * STEM_LENGTH_GAPS;
            return new NaturalStem(stemUp, tipY);
        }
        return null;
    }

    /**
     * The given beam level's state on an element, or {@code null} if it
     * carries no such level (including rests, and chord members other than
     * whichever one MusicXML put the {@code <beam>} elements on).
     */
    private static Beam.State beamLevelState(MusicElement element, int level) {
        List<Beam> beamList;
        if (element instanceof Note note) {
            beamList = note.beams();
        } else if (element instanceof Chord chord) {
            beamList = List.of();
            for (Note note : chord.notes()) {
                if (!note.beams().isEmpty()) {
                    beamList = note.beams();
                    break;
                }
            }
        } else {
            return null;
        }
        for (Beam b : beamList) {
            if (b.number() == level) {
                return b.state();
            }
        }
        return null;
    }
}
