package com.sheetmusic4j.core.lilypond;

import static com.sheetmusic4j.core.lilypond.LyKeywords.FLAT;
import static com.sheetmusic4j.core.lilypond.LyKeywords.SHARP;

/** The character-level reading of LilyPond source: position, words, strings, and skipping blocks and Scheme. */
final class LyScanner {

    final String src;
    int pos;

    LyScanner(String src) {
        this.src = src;
    }

    /**
     * Runs {@code item} for each element of a block body, whose opening brace is already read, up to and
     * including the closing brace. The scan always advances, so an item that reads nothing cannot loop forever.
     */
    void eachInBlock(Runnable item) {
        while (true) {
            skipWhitespace();
            if (atEnd()) {
                return;
            }
            if (peek() == '}') {
                pos++;
                return;
            }
            int before = pos;
            item.run();
            if (pos == before) {
                pos++;
            }
        }
    }

    /** Reads the opening brace of a block; false (nothing consumed but whitespace) when none follows. */
    boolean enterBlock() {
        skipWhitespace();
        if (peek() != '{') {
            return false;
        }
        pos++;
        return true;
    }

    boolean atEnd() {
        return pos >= src.length();
    }

    char peek() {
        return pos < src.length() ? src.charAt(pos) : '\0';
    }

    char peek(int offset) {
        int i = pos + offset;
        return i < src.length() ? src.charAt(i) : '\0';
    }

    void skipWhitespace() {
        while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
            pos++;
        }
    }

    void skipToLineEnd() {
        while (!atEnd() && peek() != '\n') {
            pos++;
        }
    }

    /** Read {@code "..."} (at the opening quote), unescaping. */
    String readString() {
        pos++;
        StringBuilder sb = new StringBuilder();
        while (!atEnd()) {
            char c = peek();
            if (c == '\\' && pos + 1 < src.length()) {
                char next = src.charAt(pos + 1);
                sb.append(next == 'n' ? '\n' : next);
                pos += 2;
            } else {
                pos++;
                if (c == '"') {
                    break;
                }
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** The name of the command at {@code \}, without consuming it. */
    String peekCommandName() {
        int save = pos;
        String name = readCommandName();
        pos = save;
        return name;
    }

    /**
     * Read {@code \name} and return {@code name}. Names are letters, with
     * {@code -} and {@code _} allowed between letters.
     */
    String readCommandName() {
        pos++; // '\'
        int start = pos;
        while (!atEnd()) {
            char c = peek();
            if (Character.isLetter(c)) {
                pos++;
            } else if ((c == '-' || c == '_') && pos > start && Character.isLetter(peek(1))) {
                pos++;
            } else {
                break;
            }
        }
        return src.substring(start, pos);
    }

    /** An identifier: letters, with {@code -}/{@code _} between letters, and digits after the first letter. */
    String readIdentifier() {
        int start = pos;
        while (!atEnd()) {
            char c = peek();
            if (Character.isLetter(c) || (Character.isDigit(c) && pos > start)) {
                pos++;
            } else if ((c == '-' || c == '_') && pos > start && Character.isLetter(peek(1))) {
                pos++;
            } else {
                break;
            }
        }
        return src.substring(start, pos);
    }

    /** A note-name word: letters only, plus English {@code -sharp}/{@code -flat} spellings. */
    String readNoteWord() {
        int start = pos;
        while (!atEnd() && Character.isLetter(peek())) {
            pos++;
        }
        while (peek() == '-' && (src.startsWith(SHARP, pos + 1) || src.startsWith(FLAT, pos + 1))) {
            pos++;
            while (!atEnd() && Character.isLetter(peek())) {
                pos++;
            }
        }
        return src.substring(start, pos);
    }

    /** A dotted property path such as {@code Staff.TimeSignature.color}. */
    String readPropertyPath() {
        int start = pos;
        while (!atEnd()) {
            char c = peek();
            if (Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_') {
                pos++;
            } else {
                break;
            }
        }
        return src.substring(start, pos);
    }

    /** A whitespace-delimited word (clef names like {@code treble_8}). */
    String readWordToken() {
        int start = pos;
        while (!atEnd() && !Character.isWhitespace(peek()) && "{}\\\"<>|".indexOf(peek()) < 0) {
            pos++;
        }
        return src.substring(start, pos);
    }

    void readNumberToken() {
        while (!atEnd() && (Character.isDigit(peek()) || peek() == '.' || peek() == '-' || peek() == '\\'
                || Character.isLetter(peek()))) {
            if (peek() == '\\') {
                readCommandName();
            } else {
                pos++;
            }
        }
    }

    long readInt(long fallback) {
        int start = pos;
        while (!atEnd() && Character.isDigit(peek()) && pos - start < 9) {
            pos++;
        }
        return pos == start ? fallback : Long.parseLong(src.substring(start, pos));
    }

    /** Skip one token of a block we only scan: a string, Scheme value, command, word or character. */
    void skipToken() {
        char c = peek();
        if (c == '"') {
            readString();
        } else if (c == '#' || c == '$') {
            skipScheme();
        } else if (c == '\\') {
            readCommandName();
            if (pos < src.length() && peek() == '\\') {
                return;
            }
        } else if (c == '{') {
            skipBalancedBlock();
        } else {
            pos++;
        }
    }

    /** Skip a {@code { ... }} block, honouring strings and Scheme. */
    void skipBalancedBlock() {
        skipWhitespace();
        if (peek() != '{') {
            return;
        }
        int depth = 0;
        while (!atEnd()) {
            char c = peek();
            if (c == '"') {
                readString();
            } else if (c == '#' || c == '$') {
                skipScheme();
            } else {
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                }
                pos++;
                if (depth == 0) {
                    return;
                }
            }
        }
    }

    String skipSchemeAndReturn() {
        int start = pos;
        skipScheme();
        return src.substring(start, pos);
    }

    /** Skip a Scheme expression introduced by {@code #} or {@code $}. */
    void skipScheme() {
        pos++; // '#' or '$'
        if (peek() == '{') {
            // #{ lilypond #}
            int end = src.indexOf("#}", pos);
            pos = end < 0 ? src.length() : end + 2;
            return;
        }
        skipSchemeDatum();
    }

    void skipSchemeDatum() {
        while (!atEnd() && (peek() == '\'' || peek() == '`' || peek() == ',' || peek() == '@')) {
            pos++;
        }
        if (atEnd()) {
            return;
        }
        char c = peek();
        if (c == '(') {
            skipSchemeList();
        } else if (c == '"') {
            readString();
        } else if (c == '#') {
            skipSchemeHash();
        } else {
            while (!atEnd() && !Character.isWhitespace(peek()) && "{}()\"\\".indexOf(peek()) < 0) {
                pos++;
            }
        }
    }

    /** A parenthesised list, up to its closing parenthesis; strings, comments and characters are stepped over. */
    private void skipSchemeList() {
        int depth = 0;
        while (!atEnd()) {
            char d = peek();
            if (d == '"') {
                readString();
            } else if (d == ';') {
                skipToLineEnd();
            } else if (d == '#' && peek(1) == '\\') {
                pos += 3;
            } else {
                pos++;
                if (d == '(') {
                    depth++;
                } else if (d == ')' && --depth == 0) {
                    return;
                }
            }
        }
    }

    /** {@code ##t}, {@code ##f} or {@code #\a}. */
    private void skipSchemeHash() {
        pos++;
        if (peek() == '\\') {
            pos += 2;
            return;
        }
        while (!atEnd() && Character.isLetterOrDigit(peek())) {
            pos++;
        }
    }
}
