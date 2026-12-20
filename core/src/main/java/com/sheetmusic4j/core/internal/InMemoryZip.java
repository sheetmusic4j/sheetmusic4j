package com.sheetmusic4j.core.internal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads entries of a ZIP archive held in memory, through its central directory, so no temporary file is needed.
 * (A {@code ZipInputStream} cannot be used for archives whose entries carry their sizes in a data descriptor.)
 * Zip64 archives are not supported.
 */
public final class InMemoryZip {

    private static final int END_OF_CENTRAL_DIRECTORY = 0x06054b50;
    private static final int CENTRAL_DIRECTORY_ENTRY = 0x02014b50;
    private static final int LOCAL_HEADER = 0x04034b50;
    private static final int STORED = 0;
    private static final int DEFLATED = 8;

    /** An entry of the central directory. */
    public record Entry(String name, int method, long compressedSize, long localHeaderOffset) {
        public boolean isDirectory() {
            return name.endsWith("/");
        }
    }

    private final ByteBuffer data;

    public InMemoryZip(byte[] zip) {
        this.data = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN);
    }

    /** All entries of the archive, in central-directory order. */
    public List<Entry> entries() throws IOException {
        int end = findEndOfCentralDirectory();
        int count = data.getShort(end + 10) & 0xFFFF;
        long offset = data.getInt(end + 16) & 0xFFFFFFFFL;
        List<Entry> result = new ArrayList<>(count);
        long at = offset;
        for (int i = 0; i < count; i++) {
            require(at, 46);
            int position = (int) at;
            if (data.getInt(position) != CENTRAL_DIRECTORY_ENTRY) {
                throw new IOException("Corrupt ZIP central directory");
            }
            int method = data.getShort(position + 10) & 0xFFFF;
            long compressed = data.getInt(position + 20) & 0xFFFFFFFFL;
            int nameLength = data.getShort(position + 28) & 0xFFFF;
            int extraLength = data.getShort(position + 30) & 0xFFFF;
            int commentLength = data.getShort(position + 32) & 0xFFFF;
            long local = data.getInt(position + 42) & 0xFFFFFFFFL;
            require(at, 46L + nameLength);
            byte[] name = new byte[nameLength];
            data.get(position + 46, name);
            result.add(new Entry(new String(name, StandardCharsets.UTF_8), method, compressed, local));
            at += 46L + nameLength + extraLength + commentLength;
        }
        return result;
    }

    /** The uncompressed content of an entry, failing when it is larger than {@code maxBytes}. */
    public byte[] read(Entry entry, long maxBytes) throws IOException {
        require(entry.localHeaderOffset(), 30);
        int position = (int) entry.localHeaderOffset();
        if (data.getInt(position) != LOCAL_HEADER) {
            throw new IOException("Corrupt ZIP local header for " + entry.name());
        }
        long start = entry.localHeaderOffset() + 30L + (data.getShort(position + 26) & 0xFFFF)
                + (data.getShort(position + 28) & 0xFFFF);
        require(start, entry.compressedSize());
        byte[] compressed = new byte[(int) entry.compressedSize()];
        data.get((int) start, compressed);
        if (entry.method() == STORED) {
            if (compressed.length > maxBytes) {
                throw new IOException(entry.name() + " exceeds the maximum size of " + maxBytes + " bytes");
            }
            return compressed;
        }
        if (entry.method() != DEFLATED) {
            throw new IOException("Unsupported ZIP compression method " + entry.method() + " for " + entry.name());
        }
        return inflate(entry.name(), compressed, maxBytes);
    }

    private static byte[] inflate(String name, byte[] compressed, long maxBytes) throws IOException {
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(compressed);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(buffer);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break;
                }
                if (out.size() + n > maxBytes) {
                    throw new IOException(name + " exceeds the maximum size of " + maxBytes + " bytes");
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IOException("Corrupt compressed data in " + name, e);
        } finally {
            inflater.end();
        }
    }

    private int findEndOfCentralDirectory() throws IOException {
        int limit = Math.max(0, data.limit() - 22 - 0xFFFF);
        for (int i = data.limit() - 22; i >= limit; i--) {
            if (data.getInt(i) == END_OF_CENTRAL_DIRECTORY) {
                return i;
            }
        }
        throw new IOException("Not a ZIP archive");
    }

    private void require(long offset, long length) throws IOException {
        if (offset < 0 || length < 0 || offset + length > data.limit()) {
            throw new IOException("Truncated ZIP archive");
        }
    }
}
