package com.sheetmusic4j.core.musescore;

import static com.sheetmusic4j.core.musescore.MuseXml.child;
import static com.sheetmusic4j.core.musescore.MuseXml.firstNonBlank;
import static com.sheetmusic4j.core.musescore.MuseXml.intOr;
import static com.sheetmusic4j.core.musescore.MuseXml.text;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Syllabic;
import com.sheetmusic4j.core.model.TimeSignature;

/** Translates what MuseScore calls things (chord names, accidentals, clefs, ...) to the model's terms. */
final class MuseValues {

    private static final String SUBTYPE = "subtype";

    private MuseValues() {
    }

    static String subtype(Element e) {
        return text(e, SUBTYPE);
    }

    /** The chord symbol of a {@code <Harmony>}, or null without a root. */
    static Harmony harmony(Element e) {
        Element info = child(e, "harmonyInfo");
        String rootText = info == null ? null : text(info, "root");
        if (rootText == null) {
            return null;
        }
        int rootTpc = intOr(rootText, 14);
        String name = firstNonBlank(text(info, "name"), "");
        String bassText = text(info, "bass");
        Harmony.Bass bass = null;
        if (bassText != null) {
            int tpc = intOr(bassText, 14);
            bass = new Harmony.Bass(TonalPitch.step(tpc), TonalPitch.alter(tpc));
        }
        return new Harmony(new Harmony.Root(TonalPitch.step(rootTpc), TonalPitch.alter(rootTpc)), kindOf(name),
                Optional.ofNullable(bass), Optional.of(name));
    }

    static HarmonyKind kindOf(String name) {
        return switch (name) {
            case "" -> HarmonyKind.MAJOR;
            case "m", "-" -> HarmonyKind.MINOR;
            case "7" -> HarmonyKind.DOMINANT_SEVENTH;
            case "m7", "-7" -> HarmonyKind.MINOR_SEVENTH;
            case "maj7", "ma7", "M7" -> HarmonyKind.MAJOR_SEVENTH;
            case "dim" -> HarmonyKind.DIMINISHED;
            case "dim7" -> HarmonyKind.DIMINISHED_SEVENTH;
            case "m7b5" -> HarmonyKind.HALF_DIMINISHED;
            case "aug", "+" -> HarmonyKind.AUGMENTED;
            case "6" -> HarmonyKind.MAJOR_SIXTH;
            case "m6" -> HarmonyKind.MINOR_SIXTH;
            case "9" -> HarmonyKind.DOMINANT_NINTH;
            case "sus4", "sus" -> HarmonyKind.SUSPENDED_FOURTH;
            case "sus2" -> HarmonyKind.SUSPENDED_SECOND;
            case "5" -> HarmonyKind.POWER;
            default -> HarmonyKind.OTHER;
        };
    }

    /** The metronome mark of a {@code <Tempo>} (stored in quarters per second), or null without a usable tempo. */
    static Direction tempo(Element e) {
        String perSecond = text(e, "tempo");
        if (perSecond == null) {
            return null;
        }
        double quartersPerMinute;
        try {
            quartersPerMinute = Double.parseDouble(perSecond) * 60.0;
        } catch (NumberFormatException ex) {
            return null;
        }
        NodeList symbols = e.getElementsByTagName("sym");
        String unitSymbol = symbols.getLength() > 0 ? symbols.item(0).getTextContent() : "";
        boolean dotted = symbols.getLength() > 1 && symbols.item(1).getTextContent().contains("AugmentationDot");
        NoteType unit = tempoUnit(unitSymbol);
        int bpm = (int) Math.round(quartersPerMinute / (unit.quarterValue() * (dotted ? 1.5 : 1.0)));
        return new Direction(new DirectionType.Metronome(unit, dotted, bpm), Placement.ABOVE);
    }

    private static NoteType tempoUnit(String symbol) {
        if (symbol.contains("Half")) {
            return NoteType.HALF;
        }
        return symbol.contains("8th") ? NoteType.EIGHTH : NoteType.QUARTER;
    }

    static DynamicMark dynamic(String subtype) {
        if (subtype == null) {
            return null;
        }
        for (DynamicMark mark : DynamicMark.values()) {
            if (mark.xmlValue().equals(subtype.trim())) {
                return mark;
            }
        }
        return null;
    }

    static Accidental accidentalOf(String subtype) {
        if (subtype == null) {
            return null;
        }
        String s = subtype.toLowerCase(Locale.ROOT);
        if (s.contains("flat2") || s.contains("flatflat") || s.contains("doubleflat")) {
            return Accidental.DOUBLE_FLAT;
        }
        if (s.contains("sharp2") || s.contains("sharpsharp") || s.contains("doublesharp")) {
            return Accidental.DOUBLE_SHARP;
        }
        return switch (s) {
            case "accidentalflat" -> Accidental.FLAT;
            case "accidentalsharp" -> Accidental.SHARP;
            case "accidentalnatural" -> Accidental.NATURAL;
            default -> null;
        };
    }

    /** Longer names come first: {@code articStaccatissimo} also starts with {@code articStaccato}. */
    private static final List<Map.Entry<String, Articulation>> ARTICULATION_PREFIXES = List.of(
            Map.entry("articAccent", Articulation.ACCENT),
            Map.entry("articStaccatissimo", Articulation.STACCATISSIMO),
            Map.entry("articStaccato", Articulation.STACCATO),
            Map.entry("articTenuto", Articulation.TENUTO),
            Map.entry("articMarcato", Articulation.MARCATO),
            Map.entry("articUpBow", Articulation.UP_BOW),
            Map.entry("stringsUpBow", Articulation.UP_BOW),
            Map.entry("articDownBow", Articulation.DOWN_BOW),
            Map.entry("stringsDownBow", Articulation.DOWN_BOW));

    static Articulation articulationOf(String subtype) {
        if (subtype == null) {
            return null;
        }
        for (Map.Entry<String, Articulation> prefix : ARTICULATION_PREFIXES) {
            if (subtype.startsWith(prefix.getKey())) {
                return prefix.getValue();
            }
        }
        return null;
    }

    static Syllabic syllabicOf(String value) {
        return switch (value) {
            case "begin" -> Syllabic.BEGIN;
            case "middle" -> Syllabic.MIDDLE;
            case "end" -> Syllabic.END;
            default -> Syllabic.SINGLE;
        };
    }

    static TimeSignature.Symbol timeSymbolOf(String subtype) {
        if (subtype == null) {
            return TimeSignature.Symbol.NUMBERS;
        }
        return switch (subtype.toLowerCase(Locale.ROOT)) {
            case "fourfour", "common" -> TimeSignature.Symbol.COMMON;
            case "allabreve", "cut" -> TimeSignature.Symbol.CUT;
            default -> TimeSignature.Symbol.NUMBERS;
        };
    }

    /** A MuseScore clef type name ({@code G}, {@code F8vb}, {@code C3} ...), or null when unknown. */
    static Clef clefOf(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        return switch (type.trim()) {
            case "G", "G1" -> new Clef(ClefSign.G, 2);
            case "G8vb" -> new Clef(ClefSign.G, 2, -1);
            case "G8va" -> new Clef(ClefSign.G, 2, 1);
            case "G15mb" -> new Clef(ClefSign.G, 2, -2);
            case "G15ma" -> new Clef(ClefSign.G, 2, 2);
            case "F", "F_B" -> new Clef(ClefSign.F, 4);
            case "F8vb" -> new Clef(ClefSign.F, 4, -1);
            case "F8va" -> new Clef(ClefSign.F, 4, 1);
            case "F15mb" -> new Clef(ClefSign.F, 4, -2);
            case "F_C" -> new Clef(ClefSign.F, 3);
            case "C1" -> new Clef(ClefSign.C, 1);
            case "C2" -> new Clef(ClefSign.C, 2);
            case "C3" -> new Clef(ClefSign.C, 3);
            case "C4" -> new Clef(ClefSign.C, 4);
            case "C5" -> new Clef(ClefSign.C, 5);
            case "PERC", "PERC2" -> new Clef(ClefSign.PERCUSSION, 2);
            case "TAB", "TAB2" -> new Clef(ClefSign.TAB, 5);
            default -> null;
        };
    }
}
