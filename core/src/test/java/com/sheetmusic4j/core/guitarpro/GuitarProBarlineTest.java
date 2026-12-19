package com.sheetmusic4j.core.guitarpro;

import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Measure;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuitarProBarlineTest {

    private static List<Measure> read(String... masterBarContent) throws Exception {
        StringBuilder gpif = new StringBuilder("<GPIF><Tracks><Track id=\"0\"><Name>T</Name></Track></Tracks>"
                + "<MasterBars>");
        for (String content : masterBarContent) {
            gpif.append("<MasterBar><Bars>-1</Bars>").append(content).append("</MasterBar>");
        }
        gpif.append("</MasterBars></GPIF>");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Content/score.gpif"));
            zip.write(gpif.toString().getBytes(StandardCharsets.UTF_8));
        }
        return new GuitarProImporter().fromGuitarPro(new ByteArrayInputStream(bytes.toByteArray()))
                .parts().get(0).measures();
    }

    @Test
    void importsRepeatsEndingsAndBarStyles() throws Exception {
        List<Measure> measures = read(
                "<Repeat start=\"true\" end=\"false\" count=\"0\"/>",
                "<Repeat start=\"false\" end=\"true\" count=\"2\"/><AlternateEndings>1 2</AlternateEndings>",
                "<DoubleBar/><AlternateEndings>3</AlternateEndings>",
                "");

        assertTrue(measures.get(0).leadingRepeatStart());
        assertEquals(Barline.Repeat.BACKWARD, measures.get(1).barline().orElseThrow().repeat());
        assertEquals("1, 2", measures.get(1).ending().orElseThrow());
        assertEquals(Barline.Style.DOUBLE, measures.get(2).barline().orElseThrow().style());
        assertEquals("3", measures.get(2).ending().orElseThrow());
        assertEquals(Barline.Style.FINAL, measures.get(3).barline().orElseThrow().style());
    }
}
