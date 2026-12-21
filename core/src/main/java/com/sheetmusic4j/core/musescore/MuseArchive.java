package com.sheetmusic4j.core.musescore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.w3c.dom.Element;

import com.sheetmusic4j.core.internal.BoundedRead;

/** Finds the {@code .mscx} score in the bytes of a MuseScore file: an {@code .mscz} archive or the XML itself. */
final class MuseArchive {

    private static final String CONTAINER = "META-INF/container.xml";

    private MuseArchive() {
    }

    static byte[] scoreXml(byte[] bytes) {
        boolean zip = bytes.length > 4 && bytes[0] == 'P' && bytes[1] == 'K';
        return zip ? unzip(bytes) : bytes;
    }

    private static byte[] unzip(byte[] bytes) {
        Map<String, byte[]> entries = readEntries(bytes);
        byte[] container = entries.get(CONTAINER);
        if (container != null) {
            Element rootFile = MuseXml.firstDescendant(MuseXml.parseRoot(container), "rootfile");
            if (rootFile != null && entries.containsKey(rootFile.getAttribute("full-path"))) {
                return entries.get(rootFile.getAttribute("full-path"));
            }
        }
        return entries.entrySet().stream()
                .filter(e -> e.getKey().endsWith(".mscx"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow(() -> new MuseScoreException("MuseScore archive contains no .mscx score"));
    }

    /** The score documents and the container description, within the size limits. */
    private static Map<String, byte[]> readEntries(byte[] bytes) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || !(name.endsWith(".mscx") || name.equals(CONTAINER))) {
                    continue;
                }
                byte[] data = BoundedRead.readAtMost(zip, BoundedRead.MAX_ENTRY_BYTES, name);
                total += data.length;
                if (total > BoundedRead.MAX_TOTAL_BYTES) {
                    throw new MuseScoreException("MuseScore archive is larger than the allowed "
                            + BoundedRead.MAX_TOTAL_BYTES + " bytes");
                }
                entries.put(name, data);
            }
        } catch (IOException e) {
            throw new MuseScoreException("Could not unzip MuseScore archive", e);
        }
        return entries;
    }
}
