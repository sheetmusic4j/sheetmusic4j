package com.sheetmusic4j.core.lilypond;

import java.util.Set;
import com.sheetmusic4j.core.lilypond.LilyPondParser.Markup;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUP;
import static com.sheetmusic4j.core.lilypond.LyKeywords.MARKUPLIST;
import static com.sheetmusic4j.core.lilypond.LyKeywords.SHARP;

/** Reads {@code \\markup} and reduces it to text with the font flags the model can show. Part of {@link LilyPondParser}, which it calls back into for nested music. */
final class LyMarkupReader {

    private final LilyPondParser p;
    private final LyScanner s;

    LyMarkupReader(LilyPondParser p) {
        this.p = p;
        this.s = p.s;
    }

    /** Markup commands that take no markup argument (only Scheme values, if anything). */
    private static final Set<String> MARKUP_TERMINALS = Set.of(
            "hspace", "vspace", "fromproperty", "filled-box", "null", "draw-line", "draw-hline",
            "draw-circle", "draw-dashed-line", "draw-dotted-line", "epsfile", "musicglyph", "note",
            "note-by-number", "rest", "rest-by-number", "char", "page-ref", "page-link", "strut",
            "fret-diagram", "fret-diagram-terse", "fret-diagram-verbose", "harp-pedal", "woodwind-diagram",
            "doubleflat", "flat", "natural", SHARP, "doublesharp", "semiflat", "semisharp", "sesquiflat",
            "sesquisharp", "triangle", "arrow-head", "beam", "path", "postscript", "stencil", "verbatim-file",
            "eyeglasses", "left-brace", "right-brace", "segno", "coda", "varcoda", "fermata", "tie", "undertie",
            "overtie", "parenthesize_", "tied-lyric", "first-visible", "wordwrap-field", "justify-field",
            "auto-footnote", "with-link", "lookup", "fraction_", "polygon", "ellipse", "oval_", "general-align_");

    /** Read the markup argument after {@code \markup} and reduce it to text. */
    Markup parseMarkupArgument() {
        MarkupBuilder b = new MarkupBuilder();
        parseMarkup(b, 0);
        return new Markup(b.text.toString().replaceAll("\\s+", " ").strip(), b.bold, b.italic);
    }

    private static final class MarkupBuilder {
        final StringBuilder text = new StringBuilder();
        boolean bold;
        boolean italic;

        void add(String s) {
            if (s == null || s.isEmpty()) {
                return;
            }
            if (!text.isEmpty() && text.charAt(text.length() - 1) != ' ') {
                text.append(' ');
            }
            text.append(s);
        }
    }

    private void parseMarkup(MarkupBuilder b, int depth) {
        s.skipWhitespace();
        if (s.atEnd() || depth > 64) {
            return;
        }
        char c = s.peek();
        if (c == '{') {
            s.pos++;
            while (true) {
                s.skipWhitespace();
                if (s.atEnd()) {
                    return;
                }
                if (s.peek() == '}') {
                    s.pos++;
                    return;
                }
                int before = s.pos;
                parseMarkup(b, depth + 1);
                if (s.pos == before) {
                    s.pos++;
                }
            }
        }
        if (c == '"') {
            b.add(s.readString());
            return;
        }
        if (c == '#' || c == '$') {
            String scheme = s.skipSchemeAndReturn().trim();
            if (scheme.startsWith("#\"") && scheme.endsWith("\"")) {
                b.add(scheme.substring(2, scheme.length() - 1));
            }
            return;
        }
        if (c == '\\') {
            String command = s.readCommandName();
            Object value = p.variables.get(command);
            if (value instanceof Markup m) {
                b.add(m.text());
                b.bold |= m.bold();
                b.italic |= m.italic();
                return;
            }
            switch (command) {
                case "bold" -> b.bold = true;
                case "italic" -> b.italic = true;
                case "flat" -> {
                    b.text.append('♭');
                    return;
                }
                case SHARP -> {
                    b.text.append('♯');
                    return;
                }
                case "natural" -> {
                    b.text.append('♮');
                    return;
                }
                case "score", "score-lines" -> {
                    s.skipWhitespace();
                    if (s.peek() == '{') {
                        s.skipBalancedBlock();
                    }
                    return;
                }
                case MARKUP, MARKUPLIST -> {
                    parseMarkup(b, depth + 1);
                    return;
                }
                default -> {
                    // Other values need no handling.
                }
            }
            // Scheme / string arguments first.
            s.skipWhitespace();
            while (s.peek() == '#' || s.peek() == '$') {
                s.skipScheme();
                s.skipWhitespace();
            }
            if (command.equals("with-url") || command.equals("harp-pedal") || command.equals("with-link")
                    || command.equals("fromproperty")) {
                if (s.peek() == '"') {
                    s.readString();
                }
                if (!command.equals("with-url")) {
                    return;
                }
                s.skipWhitespace();
            }
            if (MARKUP_TERMINALS.contains(command)) {
                return;
            }
            parseMarkup(b, depth + 1);
            if (command.equals("combine") || command.equals("overlay_") || command.equals("fraction")) {
                parseMarkup(b, depth + 1);
            }
            return;
        }
        if (c == '}') {
            return;
        }
        int start = s.pos;
        while (!s.atEnd() && !Character.isWhitespace(s.peek()) && "{}\\\"#".indexOf(s.peek()) < 0) {
            s.pos++;
        }
        b.add(s.src.substring(start, s.pos));
    }
}
