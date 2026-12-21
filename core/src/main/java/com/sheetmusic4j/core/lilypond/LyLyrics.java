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
        if (music instanceof LyMusic.Seq(List<LyMusic> items)) {
            for (LyMusic item : items) {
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
        s.eachInBlock(() -> parseLyricsItem(out));
    }

    private void parseLyricsItem(List<LyMusic.Syllable> out) {
        char c = s.peek();
        if (c == '{') {
            parseLyricsInto(out);
        } else if ((c == '<' || c == '>') && s.peek(1) == c) {
            s.pos += 2;
        } else if (c == '"') {
            out.add(LyMusic.Syllable.of(s.readString()));
            skipLyricDuration();
        } else if (c == '#' || c == '$') {
            s.skipScheme();
        } else if (c == '\\') {
            parseLyricsCommand(s.readCommandName(), out);
        } else {
            parseLyricsWord(out);
        }
    }

    private void parseLyricsCommand(String command, List<LyMusic.Syllable> out) {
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
            case "repeat" -> parseLyricsRepeat(out);
            case LYRICMODE, LYRICS -> {
                s.skipWhitespace();
                if (s.peek() == '{') {
                    parseLyricsInto(out);
                }
            }
            case TWEAK, OFFSET, "once" -> p.commandReader.skipCommandArguments(command);
            default -> {
                Object value = p.variables.get(command);
                if (value instanceof LyMusic.Lyrics(List<LyMusic.Syllable> syllables)) {
                    out.addAll(syllables);
                } else if (value instanceof Markup(String text, boolean bold, boolean italic)) {
                    out.add(LyMusic.Syllable.of(text));
                }
            }
        }
    }

    /** {@code \repeat unfold n { ... }} repeats its syllables; any other repeat type plays them once. */
    private void parseLyricsRepeat(List<LyMusic.Syllable> out) {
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

    /** A plain word: a syllable, or {@code --} (hyphen), {@code __} (extender), {@code _} (skip), {@code |}. */
    private void parseLyricsWord(List<LyMusic.Syllable> out) {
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
            case "_" -> out.add(LyMusic.Syllable.skipped());
            case "__", "|" -> {
                // An extender (the previous syllable lasts over a melisma) or a bar check: no syllable.
            }
            default -> {
                String text = word.replaceAll("(?<=\\D)\\d++\\.*+(?:\\*\\d++(?:/\\d++)?+)?+$", "");
                if (!text.isEmpty() && !text.matches("\\d+\\.*")) {
                    out.add(LyMusic.Syllable.of(text.replace('_', ' ').replace("~", "\u203f")));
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
