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

    static final Set<String> NO_ARGUMENT_COMMANDS = Set.of(
            "numericTimeSignature", "defaultTimeSignature", "slurUp", "slurDown", "slurNeutral",
            "slurDashed", "slurDotted", "slurSolid", "slurHalfDashed", "slurHalfSolid",
            "tieUp", "tieDown", "tieNeutral", "tieDashed", "tieDotted", "tieSolid",
            "phrasingSlurUp", "phrasingSlurDown", "phrasingSlurNeutral", "phrasingSlurDashed",
            "phrasingSlurDotted", "phrasingSlurSolid", "dynamicUp", "dynamicDown", "dynamicNeutral",
            "textLengthOn", "textLengthOff", "tupletUp", "tupletDown", "tupletNeutral",
            "mergeDifferentlyHeadedOn", "mergeDifferentlyHeadedOff", "mergeDifferentlyDottedOn",
            "mergeDifferentlyDottedOff", "shiftOn", "shiftOnn", "shiftOnnn", "shiftOff",
            "showStaffSwitch", "hideStaffSwitch", "noBreak", "noPageBreak", "pageTurn", "noPageTurn",
            "allowPageTurn", "breathe", "improvisationOn", "improvisationOff", "xNotesOn", "xNotesOff",
            "harmonicsOn", "harmonicsOff", "easyHeadsOn", "easyHeadsOff", "aikenHeads", "aikenHeadsMinor",
            "sacredHarpHeads", "sacredHarpHeadsMinor", "southernHarmonyHeads", "funkHeads", "walkerHeads",
            "arpeggioArrowUp", "arpeggioArrowDown", "arpeggioNormal", "arpeggioBracket",
            "arpeggioParenthesis", "arpeggioParenthesisDashed", "predefinedFretboardsOff",
            "predefinedFretboardsOn", "deadNotesOn", "deadNotesOff", "germanChords", "semiGermanChords",
            "italianChords", "frenchChords", "powerChords", "bassFigureExtendersOn",
            "bassFigureExtendersOff", "bassFigureStaffAlignmentDown", "bassFigureStaffAlignmentUp",
            "bassFigureStaffAlignmentNeutral", "pointAndClickOff", "pointAndClickOn", "markLengthOn",
            "markLengthOff", "hideSplitTiedTabNotes", "showSplitTiedTabNotes", "tabFullNotation",
            "voiceNeutralStyle", "voiceOneStyle", "voiceTwoStyle", "voiceThreeStyle", "voiceFourStyle",
            "startStaff", "stopStaff", "teeny", "tiny", "small", "normalsize", "large", "huge",
            "balloonLengthOn", "balloonLengthOff", "sostenutoOn", "sostenutoOff", "ligature",
            "expandEmptyMeasures", "compressFullBarRests", "expandFullBarRests", "major", "minor",
            "ionian", "dorian", "phrygian", "lydian", "mixolydian", "aeolian", "locrian", "default",
            "rightHandFinger", "fine", "dalSegno", "caesura", "section", "codaMark", "segnoMark",
            "inStaffSegno", "virgula", "breakDynamicSpan", "autoLineBreaksOff", "autoLineBreaksOn",
            "autoPageBreaksOff", "autoPageBreaksOn", "unHideNotes_", "[", "]",
            "pes", "flexa", "virga", "inclinatum", "deminutum", "quilisma", "oriscus", "stropha",
            "auctum", "descendens", "ascendens", "cavum", "linea", "episemInitium", "episemFinis");

    private LyKeywords() {
    }
}
