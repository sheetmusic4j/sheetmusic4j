package com.sheetmusic4j.core.musescore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sheetmusic4j.core.io.ScoreFile;
import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.model.Tuplet;

class MuseScoreReaderTest {

    private static String score(String measures) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <museScore version="4.60"><Score><Division>480</Division>
                <metaTag name="workTitle">Untitled score</metaTag>
                <Part id="1"><Staff><StaffType group="pitched"/></Staff>
                  <Instrument><longName>Piano</longName></Instrument></Part>
                <Staff id="1">
                  <VBox><Text><style>title</style><text>My Tune</text></Text>
                        <Text><style>composer</style><text>Someone</text></Text></VBox>
                """ + measures + "</Staff></Score></museScore>";
    }

    private static String chord(String type, int pitch, int tpc) {
        return "<Chord><durationType>" + type + "</durationType><Note><pitch>" + pitch + "</pitch><tpc>" + tpc
                + "</tpc></Note></Chord>";
    }

    private static List<Note> notes(Measure m) {
        return m.elements().stream().filter(Note.class::isInstance).map(Note.class::cast).toList();
    }

    @Test
    void spellsPitchesFromTonalPitchClass() {
        assertEquals(new Pitch(Step.F, 4, 0), MuseScoreReader.pitch(65, 13));
        assertEquals(new Pitch(Step.G, 4, 1), MuseScoreReader.pitch(68, 22));
        assertEquals(new Pitch(Step.A, 4, -1), MuseScoreReader.pitch(68, 10));
        assertEquals(new Pitch(Step.B, 4, -1), MuseScoreReader.pitch(70, 12));
        assertEquals(new Pitch(Step.C, 4, 0), MuseScoreReader.pitch(60, 14));
        assertEquals(new Pitch(Step.B, 3, 1), MuseScoreReader.pitch(60, 26));
        assertEquals(new Pitch(Step.C, 4, -1), MuseScoreReader.pitch(59, 7));
    }

    @Test
    void readsTitleAttributesRepeatsAndFinalBarline() {
        Score s = MuseScoreReader.readXml(score("""
                <Measure><startRepeat/><voice>
                  <KeySig><concertKey>-4</concertKey></KeySig>
                  <TimeSig><sigN>3</sigN><sigD>4</sigD></TimeSig>
                  <Rest><durationType>measure</durationType><duration>3/4</duration></Rest>
                </voice></Measure>
                <Measure><endRepeat>2</endRepeat><voice>
                  <Rest><durationType>measure</durationType><duration>3/4</duration></Rest>
                </voice></Measure>
                <Measure><voice>
                  <Rest><durationType>measure</durationType><duration>3/4</duration></Rest>
                </voice></Measure>"""));
        assertEquals("My Tune", s.workTitle().orElseThrow());
        assertEquals("Someone", s.creators().get(0).name());
        List<Measure> measures = s.parts().get(0).measures();
        assertEquals(3, measures.size());
        var attributes = measures.get(0).attributes().orElseThrow();
        assertEquals(-4, attributes.keySignature().orElseThrow().fifths());
        assertEquals(3, attributes.timeSignature().orElseThrow().beats());
        assertTrue(measures.get(0).leadingRepeatStart());
        assertEquals(Barline.Repeat.BACKWARD, measures.get(1).barline().orElseThrow().repeat());
        assertEquals(Barline.Style.FINAL, measures.get(2).barline().orElseThrow().style());
        Rest rest = assertInstanceOf(Rest.class, measures.get(0).elements().get(0));
        assertEquals(3, rest.duration().quarters().numerator());
    }

    @Test
    void readsTripletsBeamsAndDisplayedAccidentals() {
        Score s = MuseScoreReader.readXml(score("""
                <Measure><voice>
                  <TimeSig><sigN>4</sigN><sigD>4</sigD></TimeSig>
                  <Tuplet><normalNotes>2</normalNotes><actualNotes>3</actualNotes><baseNote>eighth</baseNote></Tuplet>
                  """ + chord("eighth", 65, 13) + """
                  <Chord><durationType>eighth</durationType><Note>
                    <Accidental><subtype>accidentalSharp</subtype></Accidental><pitch>66</pitch><tpc>20</tpc></Note></Chord>
                  """ + chord("eighth", 67, 15) + """
                  <endTuplet/>
                  """ + chord("quarter", 60, 14) + """
                  """ + chord("half", 62, 16) + "</voice></Measure>"));
        Measure m = s.parts().get(0).measures().get(0);
        List<Note> notes = notes(m);
        assertEquals(5, notes.size());
        assertEquals(Tuplet.Type.START, notes.get(0).tuplets().get(0).type());
        assertEquals(Tuplet.Type.STOP, notes.get(2).tuplets().get(0).type());
        assertEquals(3, notes.get(1).timeModification().orElseThrow().actualNotes());
        assertEquals(Accidental.SHARP, notes.get(1).displayedAccidental().orElseThrow());
        assertEquals(Beam.State.BEGIN, notes.get(0).beams().get(0).state());
        assertEquals(Beam.State.END, notes.get(2).beams().get(0).state());
        assertTrue(notes.get(3).beams().isEmpty());
        assertEquals(4, MeasureTiming.of(m).duration().round());
    }

    @Test
    void beamsATripletOnItsOwnNotWithTheNotesAfterIt() {
        Score s = MuseScoreReader.readXml(score("""
                <Measure><voice>
                  <TimeSig><sigN>4</sigN><sigD>4</sigD></TimeSig>
                  <Tuplet><normalNotes>2</normalNotes><actualNotes>3</actualNotes><baseNote>eighth</baseNote></Tuplet>
                  """ + chord("eighth", 65, 13) + chord("eighth", 67, 15) + chord("eighth", 69, 17) + """
                  <endTuplet/>
                  """ + chord("eighth", 70, 12) + chord("eighth", 72, 14) + """
                  """ + chord("half", 60, 14) + "</voice></Measure>"));
        List<Note> notes = notes(s.parts().get(0).measures().get(0));
        assertEquals(Beam.State.END, notes.get(2).beams().get(0).state());
        assertEquals(Beam.State.BEGIN, notes.get(3).beams().get(0).state());
        assertEquals(Beam.State.END, notes.get(4).beams().get(0).state());
    }

    @Test
    void placesChordSymbolsMidRestAndFillsVoiceGaps() {
        Score s = MuseScoreReader.readXml(score("""
                <Measure><voice>
                  <Harmony><harmonyInfo><name>m7</name><root>15</root></harmonyInfo></Harmony>
                  <Rest><durationType>whole</durationType></Rest>
                  <location><fractions>-1/2</fractions></location>
                  <Harmony><harmonyInfo><name>7</name><root>14</root><bass>16</bass></harmonyInfo></Harmony>
                </voice><voice>
                  <location><fractions>1/2</fractions></location>
                """ + chord("half", 60, 14) + "</voice></Measure>"));
        List<MusicElement> elements = s.parts().get(0).measures().get(0).elements();
        long harmonies = elements.stream().filter(Harmony.class::isInstance).count();
        assertEquals(2, harmonies);
        MeasureTiming timing = MeasureTiming.of(s.parts().get(0).measures().get(0));
        for (MeasureTiming.Timed t : timing.elements()) {
            if (t.element() instanceof Harmony h && h.root().step() == Step.C) {
                assertEquals(2, t.onset().round());
                assertEquals(Step.D, h.bass().orElseThrow().step());
            }
        }
        long invisible = elements.stream().filter(e -> e instanceof Rest r && !r.visible()).count();
        assertEquals(1, invisible);
        assertEquals(4, timing.duration().round());
    }

    @Test
    void loadsMsczArchivesThroughScoreFile(@TempDir Path dir) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("META-INF/container.xml"));
            zip.write("<container><rootfiles><rootfile full-path=\"tune.mscx\"/></rootfiles></container>"
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("tune.mscx"));
            zip.write(score("<Measure><voice>" + chord("whole", 60, 14) + "</voice></Measure>")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        Path file = dir.resolve("tune.mscz");
        Files.write(file, bytes.toByteArray());
        Score s = ScoreFile.load(file);
        assertEquals("My Tune", s.workTitle().orElseThrow());
        assertEquals(1, notes(s.parts().get(0).measures().get(0)).size());
        assertFalse(ScoreFile.formatFor(file).writer().isPresent());
    }
}
