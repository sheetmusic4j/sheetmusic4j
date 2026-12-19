package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbcDynamicsTest {

    @Test
    void readsDynamicsAndHairpins() throws Exception {
        String abc = "X:1\nM:4/4\nL:1/4\nK:C\n!mf!c !<(!d e !<)!f|!>(!g f e !>)!d|]\n";

        List<DirectionType> directions = new AbcReader()
                .read(new ByteArrayInputStream(abc.getBytes(StandardCharsets.UTF_8)))
                .parts().get(0).measures().stream()
                .flatMap(m -> m.elements().stream())
                .filter(Direction.class::isInstance)
                .map(e -> ((Direction) e).type())
                .toList();

        assertEquals(List.of(
                new DirectionType.Dynamic(DynamicMark.MF),
                new DirectionType.Wedge(DirectionType.WedgeType.CRESCENDO, 1),
                new DirectionType.Wedge(DirectionType.WedgeType.STOP, 1),
                new DirectionType.Wedge(DirectionType.WedgeType.DIMINUENDO, 1),
                new DirectionType.Wedge(DirectionType.WedgeType.STOP, 1)), directions);
    }
}
