package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;

import java.util.Locale;
import java.util.Optional;

/** The clef named in a {@code K:} or {@code V:} field, such as {@code K:C clef=bass} or {@code V:2 bass}. */
final class AbcClef {

    private static final String TREBLE = "treble";
    private static final String BASS = "bass";
    private static final String ALTO = "alto";
    private static final String TENOR = "tenor";

    private AbcClef() {
    }

    /** The name ABC knows the clef by; the clefs it has no name for are written as treble. */
    static String name(Clef clef) {
        return switch (clef.sign()) {
            case F -> BASS;
            case C -> clef.line() == 4 ? TENOR : ALTO;
            default -> TREBLE;
        };
    }

    static Optional<Clef> parse(String field) {
        for (String token : field.trim().split("\\s+")) {
            String name = token.toLowerCase(Locale.ROOT);
            if (name.startsWith("clef=")) {
                name = name.substring("clef=".length());
            }
            Clef clef = switch (name) {
                case TREBLE -> Clef.treble();
                case BASS -> Clef.bass();
                case ALTO -> new Clef(ClefSign.C, 3);
                case TENOR -> new Clef(ClefSign.C, 4);
                default -> null;
            };
            if (clef != null) {
                return Optional.of(clef);
            }
        }
        return Optional.empty();
    }
}
