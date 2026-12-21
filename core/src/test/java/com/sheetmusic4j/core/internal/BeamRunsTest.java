package com.sheetmusic4j.core.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.sheetmusic4j.core.model.Beam;

class BeamRunsTest {

    private static List<Beam.State> states(List<List<Beam>> beams, int note) {
        return beams.get(note).stream().map(Beam::state).toList();
    }

    @Test
    void eighthsAreJoinedFromBeginToEnd() {
        var beams = BeamRuns.of(new int[] {1, 1, 1});
        assertEquals(List.of(Beam.State.BEGIN), states(beams, 0));
        assertEquals(List.of(Beam.State.CONTINUE), states(beams, 1));
        assertEquals(List.of(Beam.State.END), states(beams, 2));
    }

    @Test
    void aSecondLevelRunCoversOnlyTheSixteenths() {
        var beams = BeamRuns.of(new int[] {1, 2, 2, 1});
        assertEquals(List.of(Beam.State.BEGIN), states(beams, 0));
        assertEquals(List.of(Beam.State.CONTINUE, Beam.State.BEGIN), states(beams, 1));
        assertEquals(List.of(Beam.State.CONTINUE, Beam.State.END), states(beams, 2));
        assertEquals(List.of(Beam.State.END), states(beams, 3));
    }

    @Test
    void aLoneSixteenthGetsAHookTowardsTheRunUnlessItStartsIt() {
        var dotted = BeamRuns.of(new int[] {1, 2});
        assertEquals(List.of(Beam.State.END, Beam.State.BACKWARD_HOOK), states(dotted, 1));
        var leading = BeamRuns.of(new int[] {2, 1});
        assertEquals(List.of(Beam.State.BEGIN, Beam.State.FORWARD_HOOK), states(leading, 0));
    }

    @Test
    void noBeamsMeansNoBeams() {
        assertEquals(List.of(List.of(), List.of()), BeamRuns.of(new int[] {0, 0}));
    }
}
