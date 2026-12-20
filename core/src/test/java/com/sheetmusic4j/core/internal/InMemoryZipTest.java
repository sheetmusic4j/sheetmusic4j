package com.sheetmusic4j.core.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

import com.sheetmusic4j.core.guitarpro.GuitarProImporter;

class InMemoryZipTest {

    private static byte[] zip() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            // Streamed, deflated entries carry their sizes in a data descriptor.
            zip.putNextEntry(new ZipEntry("Content/score.gpif"));
            zip.write("<GPIF>".repeat(1000).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            byte[] raw = "stored".getBytes(StandardCharsets.UTF_8);
            ZipEntry stored = new ZipEntry("plain.txt");
            stored.setMethod(ZipEntry.STORED);
            stored.setSize(raw.length);
            stored.setCompressedSize(raw.length);
            CRC32 crc = new CRC32();
            crc.update(raw);
            stored.setCrc(crc.getValue());
            zip.putNextEntry(stored);
            zip.write(raw);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test
    void readsDeflatedAndStoredEntries() throws IOException {
        InMemoryZip zip = new InMemoryZip(zip());
        List<InMemoryZip.Entry> entries = zip.entries();
        assertEquals(List.of("Content/score.gpif", "plain.txt"), entries.stream().map(InMemoryZip.Entry::name).toList());
        assertArrayEquals("<GPIF>".repeat(1000).getBytes(StandardCharsets.UTF_8), zip.read(entries.get(0), 1 << 20));
        assertEquals("stored", new String(zip.read(entries.get(1), 1 << 20), StandardCharsets.UTF_8));
    }

    @Test
    void refusesAnEntryLargerThanTheLimit() throws IOException {
        InMemoryZip zip = new InMemoryZip(zip());
        InMemoryZip.Entry big = zip.entries().get(0);
        assertThrows(IOException.class, () -> zip.read(big, 100));
    }

    @Test
    void rejectsDataThatIsNotAZip() {
        assertThrows(IOException.class, () -> new InMemoryZip(new byte[100]).entries());
    }

    @Test
    void aRealGuitarProFileReadsTheSameFromAStreamAsFromAPath() throws IOException {
        Path file = Path.of("..", "fxdemo", "src", "test", "resources", "formats", "guitarpro",
                "rendertest-103-half-notes.gp");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(file));
        var importer = new GuitarProImporter();
        var fromPath = importer.fromGuitarPro(file);
        try (var in = Files.newInputStream(file)) {
            var fromStream = importer.fromGuitarPro(in);
            assertEquals(fromPath.parts().get(0).measures().size(), fromStream.parts().get(0).measures().size());
            assertEquals(fromPath.parts().get(0).measures().get(0).elements().size(),
                    fromStream.parts().get(0).measures().get(0).elements().size());
        }
    }
}
