package com.sheetmusic4j.core.guitarpro;

import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.Note;
import java.util.List;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Direction;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuitarProTieTest {

    private static String note(int id, boolean origin, boolean destination) {
        return "<Note id=\"" + id + "\"><Tie origin=\"" + origin + "\" destination=\"" + destination + "\"/>"
                + "<Properties><Property name=\"Midi\"><Number>60</Number></Property></Properties></Note>";
    }

    @Test
    void importsTies() throws Exception {
        String gpif = "<GPIF><Tracks><Track id=\"0\"/></Tracks>"
                + "<MasterBars><MasterBar><Bars>0</Bars></MasterBar></MasterBars>"
                + "<Bars><Bar id=\"0\"><Voices>0 -1 -1 -1</Voices></Bar></Bars>"
                + "<Voices><Voice id=\"0\"><Beats>0 1</Beats></Voice></Voices>"
                + "<Beats><Beat id=\"0\"><Notes>0</Notes></Beat><Beat id=\"1\"><Notes>1</Notes></Beat></Beats>"
                + "<Notes>" + note(0, true, false) + note(1, false, true) + "</Notes></GPIF>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Content/score.gpif"));
            zip.write(gpif.getBytes(StandardCharsets.UTF_8));
        }

        var elements = new GuitarProImporter().fromGuitarPro(new ByteArrayInputStream(bytes.toByteArray()))
                .parts().get(0).measures().get(0).elements();

        Note first = (Note) elements.get(0);
        Note second = (Note) elements.get(1);
        assertTrue(first.tieStart());
        assertFalse(first.tieStop());
        assertTrue(second.tieStop());
    }

    @Test
    void aTransposingTrackKeepsSoundingPitchesAndSaysSoInItsClef() throws Exception {
        String gpif = "<GPIF><Tracks><Track id=\"0\"><Transpose><Chromatic>0</Chromatic><Octave>-1</Octave></Transpose>"
                + "</Track></Tracks><MasterBars><MasterBar><Bars>0</Bars></MasterBar></MasterBars>"
                + "<Bars><Bar id=\"0\"><Clef>G2</Clef><Voices>0 -1 -1 -1</Voices></Bar></Bars>"
                + "<Voices><Voice id=\"0\"><Beats>0</Beats></Voice></Voices>"
                + "<Beats><Beat id=\"0\"><Notes>0</Notes></Beat></Beats>"
                + "<Notes>" + note(0, false, false) + "</Notes></GPIF>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Content/score.gpif"));
            zip.write(gpif.getBytes(StandardCharsets.UTF_8));
        }

        var measure = new GuitarProImporter().fromGuitarPro(new ByteArrayInputStream(bytes.toByteArray()))
                .parts().get(0).measures().get(0);

        assertEquals(-1, measure.attributes().orElseThrow().clefs().get(0).octaveChange());
        assertEquals(4, ((Note) measure.elements().get(0)).pitch().octave());
    }

    @Test
    void importsTempoAndSectionNames() throws Exception {
        String gpif = "<GPIF><MasterTrack><Automations><Automation><Type>Tempo</Type><Bar>0</Bar>"
                + "<Value>76 2</Value></Automation></Automations></MasterTrack><Tracks><Track id=\"0\"/></Tracks>"
                + "<MasterBars><MasterBar><Section><Text>Intro</Text></Section><Bars>0</Bars></MasterBar></MasterBars>"
                + "<Bars><Bar id=\"0\"><Voices>-1 -1 -1 -1</Voices></Bar></Bars></GPIF>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Content/score.gpif"));
            zip.write(gpif.getBytes(StandardCharsets.UTF_8));
        }

        var marks = new GuitarProImporter().fromGuitarPro(new ByteArrayInputStream(bytes.toByteArray()))
                .parts().get(0).measures().get(0).elements().stream()
                .map(element -> ((Direction) element).type())
                .toList();

        assertEquals(List.of(new DirectionType.Words("Intro", false, true),
                new DirectionType.Metronome(NoteType.QUARTER, false, 76)), marks);
    }

    @Test
    void namesTheChordsOfItsDiagrams() throws Exception {
        String gpif = "<GPIF><Tracks><Track id=\"0\"><Properties><Property name=\"DiagramCollection\"><Items>"
                + "<Item id=\"0\" name=\"Amadd9/G#\"/></Items></Property></Properties></Track></Tracks>"
                + "<MasterBars><MasterBar><Bars>0</Bars></MasterBar></MasterBars>"
                + "<Bars><Bar id=\"0\"><Voices>0 -1 -1 -1</Voices></Bar></Bars>"
                + "<Voices><Voice id=\"0\"><Beats>0</Beats></Voice></Voices>"
                + "<Beats><Beat id=\"0\"><Chord>0</Chord><Notes>0</Notes></Beat></Beats>"
                + "<Notes>" + note(0, false, false) + "</Notes></GPIF>";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Content/score.gpif"));
            zip.write(gpif.getBytes(StandardCharsets.UTF_8));
        }

        var elements = new GuitarProImporter().fromGuitarPro(new ByteArrayInputStream(bytes.toByteArray()))
                .parts().get(0).measures().get(0).elements();

        assertEquals("Amadd9/G\u266f", ((Harmony) elements.get(0)).displayLabel());
    }
}
