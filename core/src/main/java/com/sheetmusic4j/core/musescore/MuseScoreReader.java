package com.sheetmusic4j.core.musescore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.w3c.dom.Element;

import com.sheetmusic4j.core.internal.BoundedRead;
import com.sheetmusic4j.core.io.ScoreReader;
import com.sheetmusic4j.core.model.Score;

/**
 * Reads MuseScore 3/4 scores: an {@code .mscz} archive or a bare {@code .mscx} file.
 *
 * <p>Pitches are spelled from MuseScore's MIDI number and tonal pitch class, accidentals are shown where
 * MuseScore wrote one, and beams are grouped as MuseScore does by default. Each (staff, voice) of a measure is
 * its own timeline, its gaps filled with invisible rests.
 */
public final class MuseScoreReader implements ScoreReader {

    @Override
    public Score read(InputStream in) {
        byte[] bytes;
        try {
            bytes = BoundedRead.readAtMost(in, BoundedRead.MAX_ENTRY_BYTES, "MuseScore file");
        } catch (IOException e) {
            throw new MuseScoreException("Could not read MuseScore data", e);
        }
        Element score = MuseXml.child(MuseXml.parseRoot(MuseArchive.scoreXml(bytes)), "Score");
        if (score == null) {
            throw new MuseScoreException("Not a MuseScore document: no <Score> element");
        }
        return new ScoreAssembler(score).build();
    }

    /** Reads a score from the text of an {@code .mscx} document. */
    static Score readXml(String xml) {
        return new MuseScoreReader().read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }
}
