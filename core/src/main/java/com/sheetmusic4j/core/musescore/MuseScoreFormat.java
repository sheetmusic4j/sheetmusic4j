package com.sheetmusic4j.core.musescore;

import java.util.Optional;
import java.util.Set;

import com.sheetmusic4j.core.io.ScoreFormat;
import com.sheetmusic4j.core.io.ScoreReader;
import com.sheetmusic4j.core.io.ScoreWriter;

/**
 * MuseScore ({@code .mscz} archives and bare {@code .mscx} XML) as a read-only {@link ScoreFormat}.
 */
public final class MuseScoreFormat implements ScoreFormat {

    @Override
    public String name() {
        return "MuseScore";
    }

    @Override
    public Set<String> extensions() {
        return Set.of("mscz", "mscx");
    }

    @Override
    public ScoreReader reader() {
        return new MuseScoreReader();
    }

    @Override
    public Optional<ScoreWriter> writer() {
        return Optional.empty();
    }
}
