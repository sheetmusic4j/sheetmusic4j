package com.sheetmusic4j.core.guitarpro;

import com.sheetmusic4j.core.model.Note;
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
}
