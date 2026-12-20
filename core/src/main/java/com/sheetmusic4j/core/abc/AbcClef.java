package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;

import java.util.Locale;
import java.util.Optional;

/** The clef named in a {@code K:} or {@code V:} field, such as {@code K:C clef=bass} or {@code V:2 bass}. */
final class AbcClef {

    private AbcClef() {
    }

    static Optional<Clef> parse(String field) {
        for (String token : field.trim().split("\\s+")) {
            String name = token.toLowerCase(Locale.ROOT);
            if (name.startsWith("clef=")) {
                name = name.substring("clef=".length());
            }
            Clef clef = switch (name) {
                case "treble" -> Clef.treble();
                case "bass" -> Clef.bass();
                case "alto" -> new Clef(ClefSign.C, 3);
                case "tenor" -> new Clef(ClefSign.C, 4);
                default -> null;
            };
            if (clef != null) {
                return Optional.of(clef);
            }
        }
        return Optional.empty();
    }
}
