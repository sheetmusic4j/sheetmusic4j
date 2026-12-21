package com.sheetmusic4j.core.abc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class AbcKeyTest {

    private static int fifths(String key) {
        return AbcKey.parse(key).fifths();
    }

    @Test
    void majorKeysFollowTheCircleOfFifths() {
        assertEquals(0, fifths("C"));
        assertEquals(2, fifths("D"));
        assertEquals(6, fifths("F#"));
        assertEquals(7, fifths("C#"));
    }

    @Test
    void modesShiftTheKeyFromItsMajorRoot() {
        assertEquals(0, fifths("Am"));
        assertEquals(3, fifths("F#m"));
        assertEquals(-1, fifths("Gdor"));
        assertEquals(1, fifths("Dmix"));
        assertEquals(1, fifths("C Lydian"));
    }

    @Test
    void aModeThatWouldNeedMoreThanSevenAccidentalsIsWrappedToItsEnharmonicKey() {
        // C# locrian would be 7 - 5 = 2; F# lydian would be 7 and C# lydian 8, which is -4 in the other direction.
        assertEquals(-4, fifths("C#lyd"));
    }

    @Test
    void unknownOrMissingKeysFallBack() {
        assertNull(AbcKey.parse("none"));
        assertEquals(0, fifths("HP"));
        assertEquals(0, AbcKey.parse(null).fifths());
    }
}
