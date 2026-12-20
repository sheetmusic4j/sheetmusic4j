package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A first or second ending stops at the next double, final or repeat bar line. */
class AbcEndingTest {

    @Test
    void endingsCloseAtTheirBarLine() {
        String tune = "X:1\nK:C\nCDEF|1 GABc:|2 cBAG|]\nCDEF|1 GABc|cBAG:|2 C4||\nD4|E4|\n";
        Score score = new AbcReader().read(new ByteArrayInputStream(tune.getBytes(StandardCharsets.UTF_8)));

        assertEquals(Arrays.asList(null, "1", "2", null, "1", "1", "2", null, null),
                score.parts().get(0).measures().stream().map(m -> m.ending().orElse(null)).toList());
    }
}
