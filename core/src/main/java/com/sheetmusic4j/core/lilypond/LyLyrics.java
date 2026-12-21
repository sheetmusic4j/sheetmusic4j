package com.sheetmusic4j.core.lilypond;

import java.util.ArrayList;
import java.util.List;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Markup;
import com.sheetmusic4j.core.lilypond.LyEvents.Duration;
import static com.sheetmusic4j.core.lilypond.LyKeywords.LYRICMODE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.LYRICS;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUP;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OFFSET;
import static com.sheetmusic4j.core.lilypond.LyKeywords.OVERRIDE;
import static com.sheetmusic4j.core.lilypond.LyKeywords.REVERT;
import static com.sheetmusic4j.core.lilypond.LyKeywords.TWEAK;
import static com.sheetmusic4j.core.lilypond.LyKeywords.UNSET;

/** Reads lyrics: {@code \\addlyrics}, {@code \\lyricsto} and {@code \\lyricmode} blocks. Part of {@link LilyPondParser}, which it calls back into for nested music. */
final class LyLyrics {

    private final LilyPondParser p;
    private final LyScanner s;

    LyLyrics(LilyPondParser p) {
        this.p = p;
        this.s = p.s;
    }

    /** The argument of {@code \addlyrics}/{@code \lyricsto}/{@code \lyricmode}. */
    LyMusic.Lyrics parseLyricsArgument() {
        s.skipWhitespace();
        if (s.peek() == '{') {
            return parseLyricsBlock();
        }
        if (s.peek() == '\\') {
            String command = s.readCommandName();
            if (command.equals(LYRICMODE) || command.equals(LYRICS)) {
                return parseLyricsArgument();
            }
            Object value = p.variables.get(command);
            if (value instanceof LyMusic.Lyrics lyrics) {
                return lyrics;
            }
            if (value instanceof LyMusic music) {
                return lyricsOf(music);
            }
        }
        return new LyMusic.Lyrics(List.of());
    }

    private static LyMusic.Lyrics lyricsOf(LyMusic music) {
        if (music instanceof LyMusic.Lyrics lyrics) {
            return lyrics;
        }
        List<LyMusic.Syllable> out = new ArrayList<>();
        if (music instanceof LyMusic.Seq seq) {
            for (LyMusic item : seq.items()) {
                out.addAll(lyricsOf(item).syllables());
            }
        }
        return new LyMusic.Lyrics(out);
    }

    LyMusic.Lyrics parseLyricsBlock() {
        List<LyMusic.Syllable> out = new ArrayList<>();
        parseLyricsInto(out);
        return new LyMusic.Lyrics(out);
    }

    private void parseLyricsInto(List<LyMusic.Syllable> out) {
        s.pos++; // '{'
        while (true) {
            s.skipWhitespace();
            if (s.atEnd()) {
                return;
            }
            char c = s.peek();
            if (c == '}') {
                s.pos++;
                return;
            }
            if (c == '{') {
                parseLyricsInto(out);
                continue;
            }
            if (c == '<' && s.peek(1) == '<') {
                s.pos += 2;
                continue;
            }
            if (c == '>' && s.peek(1) == '>') {
                s.pos += 2;
                continue;
            }
            if (c == '"') {
                out.add(LyMusic.Syllable.of(s.readString()));
                skipLyricDuration();
                continue;
            }
            if (c == '#' || c == '$') {
                s.skipScheme();
                continue;
            }
            if (c == '\\') {
                String command = s.readCommandName();
                switch (command) {
                    case MARKUP -> out.add(LyMusic.Syllable.of(p.markupReader.parseMarkupArgument().text()));
                    case "skip" -> {
                        s.skipWhitespace();
                        Duration d = p.eventReader.parseDuration();
                        out.add(LyMusic.Syllable.skipped());
                        if (d == null) {
                            s.readWordToken();
                        }
                    }
                    case "set", OVERRIDE, UNSET, REVERT -> p.commandReader.skipPropertySetting(command);
                    case "repeat" -> {
                        s.skipWhitespace();
                        String type = s.readIdentifier();
                        s.skipWhitespace();
                        int count = (int) Math.max(1, s.readInt(2));
                        s.skipWhitespace();
                        if (s.peek() == '{') {
                            List<LyMusic.Syllable> body = new ArrayList<>();
                            parseLyricsInto(body);
                            int times = type.equals("unfold") ? count : 1;
                            for (int i = 0; i < times; i++) {
                                out.addAll(body);
                            }
                        }
                    }
                    case LYRICMODE, LYRICS -> {
                        s.skipWhitespace();
                        if (s.peek() == '{') {
                            parseLyricsInto(out);
                        }
                    }
                    case TWEAK, OFFSET, "once" -> p.commandReader.skipCommandArguments(command);
                    default -> {
                        Object value = p.variables.get(command);
                        if (value instanceof LyMusic.Lyrics lyrics) {
                            out.addAll(lyrics.syllables());
                        } else if (value instanceof Markup m) {
                            out.add(LyMusic.Syllable.of(m.text()));
                        }
                    }
                }
                continue;
            }
            int start = s.pos;
            while (!s.atEnd() && !Character.isWhitespace(s.peek()) && s.peek() != '{' && s.peek() != '}'
                    && !(s.peek() == '"' && s.pos > start)) {
                s.pos++;
            }
            String word = s.src.substring(start, s.pos);
            switch (word) {
                case "--" -> {
                    if (!out.isEmpty()) {
                        out.set(out.size() - 1, out.get(out.size() - 1).withHyphen());
                    }
                }
                case "__" -> {
                    // Extender: the previous syllable lasts over a melisma.
                }
                case "_" -> out.add(LyMusic.Syllable.skipped());
                case "|" -> {
                }
                default -> {
                    String text = word.replaceAll("(?<=\\D)\\d+\\.*(\\*\\d+(/\\d+)?)?$", "");
                    if (text.isEmpty() || text.matches("\\d+\\.*")) {
                        continue;
                    }
                    text = text.replace('_', ' ');
                    if (text.contains("~")) {
                        text = text.replace("~", "‿");
                    }
                    out.add(LyMusic.Syllable.of(text));
                }
            }
        }
    }

    private void skipLyricDuration() {
        while (!s.atEnd() && (Character.isDigit(s.peek()) || s.peek() == '.')) {
            s.pos++;
        }
    }
}
