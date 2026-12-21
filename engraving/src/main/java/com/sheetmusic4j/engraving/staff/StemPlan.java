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
     * @param elements   the staff's placed elements in this measure, in document order
     * @param polyphonic whether more than one voice shares the staff here
     * @param x          horizontal position of each element, parallel to {@code elements}
     */
    public static StemPlan compute(List<MusicElement> elements, Clef clef, double staffY, LayoutOptions options,
                                   boolean polyphonic, double[] x) {
        int n = elements.size();
        double[] tipY = new double[n];
        boolean[] up = new boolean[n];
        boolean[] has = new boolean[n];
        for (int i = 0; i < n; i++) {
            NaturalStem ns = naturalStem(elements.get(i), staffY, clef, options, polyphonic, null);
            has[i] = ns != null;
            if (ns != null) {
                up[i] = ns.stemUp();
                tipY[i] = ns.tipY();
            }
        }
        Map<MeasureTiming.VoiceKey, Integer> runStarts = new HashMap<>();
        for (int i = 0; i < n; i++) {
            Beam.State state = beamLevelState(elements.get(i), 1);
            MeasureTiming.VoiceKey voice = MeasureTiming.voiceKey(elements.get(i));
            if (state == Beam.State.BEGIN) {
                runStarts.put(voice, i);
            } else if (state == Beam.State.END && runStarts.containsKey(voice)) {
                int start = runStarts.remove(voice);
                shareRun(elements, voice, start, i, new StemPlan(tipY, up, has), clef, staffY, options,
                        polyphonic, x);
            }
        }
        return new StemPlan(tipY, up, has);
    }

    /** Gives the beamed run {@code start..end} of one voice a common direction and a common beam line. */
    private static void shareRun(List<MusicElement> elements, MeasureTiming.VoiceKey voice, int start, int end,
                                 StemPlan plan, Clef clef, double staffY, LayoutOptions options,
                                 boolean polyphonic, double[] x) {
        List<Integer> run = new ArrayList<>();
        for (int j = start; j <= end; j++) {
            if (MeasureTiming.voiceKey(elements.get(j)).equals(voice)) {
                run.add(j);
            }
        }
        boolean up = runDirection(elements, run, clef, polyphonic, plan.stemUp[start]);
        for (int j : run) {
            plan.stemUp[j] = up;
            // The tip of a note whose own stem points the other way lies on the wrong side.
            NaturalStem forced = naturalStem(elements.get(j), staffY, clef, options, polyphonic, up);
            if (forced != null) {
                plan.tipY[j] = forced.tipY();
            }
        }
        beam(run, up, x, plan.tipY, plan.hasStem, options.staffLineGap());
    }

    /**
     * The direction a beamed run shares: an explicit stem on any of its notes, else the voice when several share
     * the staff, else the note of the whole run farthest from the middle line.
     *
     * @param firstUp the direction the run's first element would have on its own
     */
    private static boolean runDirection(List<MusicElement> elements, List<Integer> run, Clef clef,
                                        boolean polyphonic, boolean firstUp) {
        int farthest = -1;
        int farthestStep = MIDDLE_LINE_STAFF_STEP;
        for (int j : run) {
            for (Note note : notesOf(elements.get(j))) {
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

    private static List<Note> notesOf(MusicElement element) {
        return switch (element) {
            case Chord chord -> chord.notes();
            case Note note -> List.of(note);
            default -> List.of();
        };
    }

    /** Moves the tips of a beamed run onto one line, lengthening stems where needed. */
    private static void beam(List<Integer> run, boolean up, double[] x, double[] tipY, boolean[] hasStem,
                             double gap) {
        List<Integer> stems = run.stream().filter(j -> hasStem[j]).toList();
        if (stems.isEmpty()) {
            return;
        }
        int first = stems.get(0);
        // Positive "reach" means further in the stem direction.
        double sign = up ? -1 : 1;
        double slope = beamSlope(stems, sign, x, tipY, gap);
        double start = -Double.MAX_VALUE;
        for (int j : stems) {
            start = Math.max(start, sign * (tipY[j] - slope * (x[j] - x[first])));
        }
        for (int j : run) {
            tipY[j] = sign * (start - BEAMED_STEM_ALLOWANCE_GAPS * gap) + slope * (x[j] - x[first]);
        }
    }

    /** The beam's slope: a share of the end notes' height difference, flat for a concave run. */
    private static double beamSlope(List<Integer> stems, double sign, double[] x, double[] tipY, double gap) {
        int first = stems.get(0);
        int last = stems.get(stems.size() - 1);
        double ends = Math.max(sign * tipY[first], sign * tipY[last]);
        boolean concave = stems.stream().anyMatch(j -> j != first && j != last && sign * tipY[j] > ends);
        if (concave || x[last] <= x[first]) {
            return 0;
        }
        double difference = tipY[last] - tipY[first];
        double slant = Math.signum(difference)
                * Math.min(Math.abs(difference) * BEAM_SLANT_RATIO, MAX_BEAM_SLANT_GAPS * gap);
        return slant / (x[last] - x[first]);
    }

    /** A note or chord's stem direction and tip from its own pitches, before any beam run shares them. */
    private record NaturalStem(boolean stemUp, double tipY) {
    }

    /**
     * The stem a note or chord would have alone, or {@code null} without one (rests, whole notes and longer).
     * Direction: the beam run's if given, else an explicit {@code <stem>}, else the voice when several share the
     * staff, else the pitch farthest from the middle line. The tip clears every notehead of a chord.
     */
    private static NaturalStem naturalStem(MusicElement element, double staffY, Clef clef, LayoutOptions options,
                                           boolean polyphonic, Boolean beamUp) {
        List<Note> notes = notesOf(element);
        if (notes.isEmpty() || !hasStemForType(notes.get(0).type())) {
            return null;
        }
        double gap = options.staffLineGap();
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        Note outer = notes.get(0);
        int outerDistance = -1;
        Boolean explicit = null;
        for (Note note : notes) {
            int step = staffStep(note.pitch(), clef);
            double y = staffY + step * (gap / 2.0);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            if (Math.abs(step - MIDDLE_LINE_STAFF_STEP) > outerDistance) {
                outerDistance = Math.abs(step - MIDDLE_LINE_STAFF_STEP);
                outer = note;
            }
            if (explicit == null && note.stemUp().isPresent()) {
                explicit = note.stemUp().get();
            }
        }
        boolean byPosition = polyphonic ? outer.voice() % 2 == 1
                : staffStep(outer.pitch(), clef) >= MIDDLE_LINE_STAFF_STEP;
        Boolean fixed = beamUp != null ? beamUp : explicit;
        boolean up = fixed != null ? fixed : byPosition;
        return new NaturalStem(up, up ? minY - gap * STEM_LENGTH_GAPS : maxY + gap * STEM_LENGTH_GAPS);
    }

    /** The beam state of an element at the given level, or {@code null} when it has no such beam. */
    private static Beam.State beamLevelState(MusicElement element, int level) {
        for (Note note : notesOf(element)) {
            if (!note.beams().isEmpty()) {
                return note.beams().stream().filter(b -> b.number() == level).map(Beam::state).findFirst()
                        .orElse(null);
            }
        }
        return null;
    }
}
