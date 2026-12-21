package com.sheetmusic4j.core.lilypond;

import java.util.Set;

/** The command and keyword names of LilyPond the parser parts share. */
final class LyKeywords {

    static final String BENDAFTER = "bendAfter";

    static final String HEADER = "header";

    static final String LAYOUT = "layout";

    static final String LYRICMODE = "lyricmode";

    static final String LYRICS = "lyrics";

    static final String MARKUP = "markup";

    static final String MARKUPLIST = "markuplist";

    static final String OFFSET = "offset";

    static final String OVERRIDE = "override";

    static final String PAPER = "paper";

    static final String REMOVE = "remove";

    static final String REVERT = "revert";

    static final String SHARP = "sharp";

    static final String STEM_DIRECTION = "Stem.direction";

    static final String TWEAK = "tweak";

    static final String UNSET = "unset";

    static final Set<String> DYNAMICS = Set.of(
            "ppppp", "pppp", "ppp", "pp", "p", "mp", "mf", "f", "ff", "fff", "ffff", "fffff",
            "fp", "sf", "sff", "sfz", "sfp", "fz", "rfz", "rf", "sp", "spp", "n");

    static final Set<String> IGNORED_POST_EVENTS = Set.of(
            "portato", "shortfermata", "longfermata", "verylongfermata",
            "henzeshortfermata", "henzelongfermata", "veryshortfermata",
            "prall", "mordent", "turn", "reverseturn", "upprall", "downprall", "prallprall",
            "prallmordent", "upmordent", "downmordent", "lineprall", "pralldown", "prallup",
            "glissando", "laissezVibrer", "repeatTie", "startTrillSpan", "stopTrillSpan",
            "startTextSpan", "stopTextSpan", "sustainOn", "sustainOff", "sostenutoOn", "sostenutoOff",
            "unaCorda", "treCorde", "harmonic", "flageolet", "open", "stopped", "snappizzicato",
            "thumb", "espressivo", "coda", "segno", "varcoda", "signumcongruentiae", "lheel", "rheel",
            "ltoe", "rtoe", "halfopen", "startGroup", "stopGroup", BENDAFTER, "noBeam",
            "staccatissimo_", "ictus", "accentus", "circulus", "semicirculus", "augmentum");

    static final String DRUMSTAFF = "DrumStaff";
    static final String CHORDNAMES = "ChordNames";
    static final String OMIT = "omit";
    static final String HIDE = "hide";
    static final String FERMATA = "fermata";
    static final String FLAT = "flat";
    static final String COMPOSER = "composer";
    static final String PERCUSSION = "percussion";
    static final String ALTO = "alto";

    private LyKeywords() {
    }
}
