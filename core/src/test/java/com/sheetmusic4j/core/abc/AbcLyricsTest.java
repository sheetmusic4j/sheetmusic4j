package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The alignment rules of {@code w:} lines. */
class AbcLyricsTest {

    /** Each note's syllables as verse:text/position, notes separated by spaces and "." for none. */
    private static String sung(String body) {
        Score score = new AbcReader().read(new ByteArrayInputStream(
                ("X:1\nL:1/4\nK:C\n" + body).getBytes(StandardCharsets.UTF_8)));
        List<String> notes = score.parts().get(0).measures().stream()
                .flatMap(m -> m.elements().stream())
                .filter(Note.class::isInstance)
                .map(e -> ((Note) e).lyrics().stream()
                        .map(l -> l.verse() + ":" + l.text() + "/" + l.syllabic().name().charAt(0))
                        .collect(Collectors.joining("+")))
                .map(text -> text.isEmpty() ? "." : text)
                .toList();
        return String.join(" ", notes);
    }

    @Test
    void hyphensSpreadAWordOverNotes() {
        assertEquals("1:syl/B 1:la/M 1:ble/E 1:a-b/S", sung("AAAA\nw:syl-la- ble a\\-b\n"));
    }

    @Test
    void marksSkipAndHoldNotesAndJumpToTheNextBar() {
        assertEquals("1:one/S . . . 1:two/S . 1:three/S .", sung("AAAA|AAAA|\nw:one | two _ three *\n"));
    }

    @Test
    void restsTakeNoSyllable() {
        assertEquals("1:one/S 1:two/S", sung("A z A\nw:one two\n"));
    }

    @Test
    void furtherLinesAreFurtherVerses() {
        assertEquals("1:one/S+2:uno/S 1:two/S+2:dos/S", sung("AA\nw:one two\nw:uno dos\n"));
    }

    @Test
    void aContinuedLineSharesItsWords() {
        assertEquals("1:one/S 1:two/S", sung("A\\\nA\nw:one two\n"));
    }
}
