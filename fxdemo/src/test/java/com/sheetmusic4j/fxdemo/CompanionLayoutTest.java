package com.sheetmusic4j.fxdemo;

import com.sheetmusic4j.core.io.ScoreFile;
import com.sheetmusic4j.engraving.Engraver;
import com.sheetmusic4j.render.awt.HeadlessScoreImage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks the systems against the pictures shipped next to the ABC, LilyPond and Guitar Pro samples.
 *
 * <p>Those come from other engravers, so pixels cannot be compared, but the number of bars on each system can.
 * {@code companion-layout.csv} holds what each picture shows and, only where Sheetmusic4J still differs, what it
 * currently does. When a change makes a sample match, remove its last column.
 */
class CompanionLayoutTest {

    private static final Path RESOURCES = Path.of("src", "test", "resources");

    static Stream<String> rows() throws IOException {
        return Files.readAllLines(RESOURCES.resolve("companion-layout.csv")).stream()
                .filter(line -> !line.startsWith("#") && !line.isBlank());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void systemsMatchTheCompanionPicture(String row) {
        String[] fields = row.split(",");
        String printed = fields[1];
        String expected = fields.length > 2 ? fields[2] : printed;
        var layout = new Engraver().layout(ScoreFile.load(RESOURCES.resolve(fields[0])),
                HeadlessScoreImage.layoutOptions(1000));

        String bars = layout.systems().stream()
                .limit(printed.split(" ").length)
                .map(system -> Integer.toString(system.staves().get(0).measures().size()))
                .collect(Collectors.joining(" "));

        assertEquals(expected, bars, fields[0] + ": the picture shows " + printed);
    }
}
