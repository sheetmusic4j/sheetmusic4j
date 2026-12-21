package com.sheetmusic4j.core.lilypond;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class LyScannerTest {

    @Test
    void blockItemsAreReadUpToTheClosingBrace() {
        LyScanner s = new LyScanner("{ a b c } rest");
        assertTrue(s.enterBlock());
        List<String> items = new ArrayList<>();
        s.eachInBlock(() -> items.add(s.readIdentifier()));
        assertEquals(List.of("a", "b", "c"), items);
        s.skipWhitespace();
        assertEquals("rest", s.readIdentifier());
    }

    @Test
    void anItemThatReadsNothingStillMakesProgress() {
        LyScanner s = new LyScanner("{ ?? }");
        s.enterBlock();
        int[] calls = {0};
        s.eachInBlock(() -> calls[0]++);
        assertEquals(2, calls[0]);
        assertTrue(s.atEnd());
    }

    @Test
    void anUnclosedBlockEndsAtTheEndOfTheSource() {
        LyScanner s = new LyScanner("{ a b");
        s.enterBlock();
        List<String> items = new ArrayList<>();
        s.eachInBlock(() -> items.add(s.readIdentifier()));
        assertEquals(List.of("a", "b"), items);
    }

    @Test
    void noBlockMeansNothingIsEntered() {
        LyScanner s = new LyScanner("  c4");
        assertFalse(s.enterBlock());
        assertEquals('c', s.peek());
    }
}
