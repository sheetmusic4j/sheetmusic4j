package com.sheetmusic4j.core.internal;

import java.util.ArrayList;
import java.util.List;

import com.sheetmusic4j.core.model.Beam;

/** Beams of a group of notes from how many beams each note carries: run by run at every level. */
public final class BeamRuns {

    private BeamRuns() {
    }

    /**
     * The beams of each note. At every level, consecutive notes that carry at least that many beams are joined
     * (begin, continue, end); a lone note gets a hook, pointing back unless it is the first of the group.
     *
     * @param levels the number of beams of each note (0 for none)
     * @return one list per note, level by level
     */
    public static List<List<Beam>> of(int[] levels) {
        List<List<Beam>> beams = new ArrayList<>();
        int deepest = 0;
        for (int level : levels) {
            beams.add(new ArrayList<>());
            deepest = Math.max(deepest, level);
        }
        for (int level = 1; level <= deepest; level++) {
            addLevel(beams, levels, level);
        }
        return beams;
    }

    private static void addLevel(List<List<Beam>> beams, int[] levels, int level) {
        int from = 0;
        while (from < levels.length) {
            if (levels[from] < level) {
                from++;
                continue;
            }
            int to = from;
            while (to + 1 < levels.length && levels[to + 1] >= level) {
                to++;
            }
            if (to == from) {
                beams.get(from).add(new Beam(level, from > 0 ? Beam.State.BACKWARD_HOOK : Beam.State.FORWARD_HOOK));
            } else {
                beams.get(from).add(new Beam(level, Beam.State.BEGIN));
                for (int k = from + 1; k < to; k++) {
                    beams.get(k).add(new Beam(level, Beam.State.CONTINUE));
                }
                beams.get(to).add(new Beam(level, Beam.State.END));
            }
            from = to + 1;
        }
    }
}
