package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbcClefTest {

    @Test
    void readsTheClefOfAKeyOrVoiceField() {
        assertEquals(Optional.of(Clef.bass()), AbcClef.parse("C clef=bass"));
        assertEquals(Optional.of(Clef.bass()), AbcClef.parse("V2 bass name=\"Left\""));
        assertEquals(Optional.of(new Clef(ClefSign.C, 3)), AbcClef.parse("Dmix clef=alto"));
        assertEquals(Optional.empty(), AbcClef.parse("Bb major"));
    }
}
