package com.sheetmusic4j.core.musescore;

import com.sheetmusic4j.core.io.ScoreFormatException;

/**
 * Thrown when a MuseScore file cannot be read.
 */
public class MuseScoreException extends ScoreFormatException {

    public MuseScoreException(String message) {
        super(message);
    }

    public MuseScoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
