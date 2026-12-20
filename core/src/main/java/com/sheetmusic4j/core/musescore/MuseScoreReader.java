package com.sheetmusic4j.core.musescore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import com.sheetmusic4j.core.internal.BoundedRead;
import com.sheetmusic4j.core.io.ScoreReader;
import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Articulation;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;
import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.Slur;
import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.model.Syllabic;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Reads MuseScore 3/4 scores: the {@code .mscz} archive (a ZIP holding an {@code .mscx} XML document) or a bare
 * {@code .mscx} file.
 *
 * <p>Pitches come from MuseScore's MIDI number plus its tonal pitch class ({@code tpc}), so enharmonic spelling is
 * exact. Accidentals are shown exactly where MuseScore wrote an {@code Accidental} element. Beams are derived the
 * way MuseScore groups them by default; every (staff, voice) of a measure is its own timeline and gaps are filled
 * with invisible rests.
 */
public final class MuseScoreReader implements ScoreReader {

    private static final int DIVISIONS = 480;

    @Override
    public Score read(InputStream in) {
        byte[] bytes;
        try {
            bytes = BoundedRead.readAtMost(in, BoundedRead.MAX_ENTRY_BYTES, "MuseScore file");
        } catch (IOException e) {
            throw new MuseScoreException("Could not read MuseScore data", e);
        }
        byte[] xml = isZip(bytes) ? unzip(bytes) : bytes;
        Document document = parse(xml);
        Element root = document.getDocumentElement();
        Element score = child(root, "Score");
        if (score == null) {
            throw new MuseScoreException("Not a MuseScore document: no <Score> element");
        }
        return new Builder(score).build();
    }

    // ---------------------------------------------------------------- container

    private static boolean isZip(byte[] bytes) {
        return bytes.length > 4 && bytes[0] == 'P' && bytes[1] == 'K';
    }

    private static byte[] unzip(byte[] bytes) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || !(name.endsWith(".mscx") || name.equals("META-INF/container.xml"))) {
                    continue;
                }
                byte[] data = BoundedRead.readAtMost(zip, BoundedRead.MAX_ENTRY_BYTES, name);
                total += data.length;
                if (total > BoundedRead.MAX_TOTAL_BYTES) {
                    throw new MuseScoreException("MuseScore archive is larger than the allowed "
                            + BoundedRead.MAX_TOTAL_BYTES + " bytes");
                }
                entries.put(name, data);
            }
        } catch (IOException e) {
            throw new MuseScoreException("Could not unzip MuseScore archive", e);
        }
        byte[] container = entries.get("META-INF/container.xml");
        if (container != null) {
            Element rootFile = firstDescendant(parse(container).getDocumentElement(), "rootfile");
            if (rootFile != null && entries.containsKey(rootFile.getAttribute("full-path"))) {
                return entries.get(rootFile.getAttribute("full-path"));
            }
        }
        return entries.entrySet().stream()
                .filter(e -> e.getKey().endsWith(".mscx"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow(() -> new MuseScoreException("MuseScore archive contains no .mscx score"));
    }

    private static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new InputSource(new ByteArrayInputStream(xml)));
        } catch (Exception e) {
            throw new MuseScoreException("Invalid MuseScore XML: " + e.getMessage(), e);
        }
    }

    // ---------------------------------------------------------------- DOM helpers

    private static Element child(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(name)) {
                return e;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && (name == null || e.getTagName().equals(name))) {
                result.add(e);
            }
        }
        return result;
    }

    private static Element firstDescendant(Element parent, String name) {
        var list = parent.getElementsByTagName(name);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }

    private static String text(Element parent, String name) {
        Element e = child(parent, name);
        return e == null ? null : e.getTextContent().trim();
    }

    private static int intOr(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Parses {@code "3/8"} or {@code "-1/2"} (whole notes). */
    private static Fraction fraction(String value) {
        if (value == null || value.isBlank()) {
            return Fraction.ZERO;
        }
        String[] parts = value.trim().split("/");
        try {
            long n = Long.parseLong(parts[0].trim());
            long d = parts.length > 1 ? Long.parseLong(parts[1].trim()) : 1;
            return d == 0 ? Fraction.ZERO : Fraction.of(n, d);
        } catch (NumberFormatException e) {
            return Fraction.ZERO;
        }
    }

    // ---------------------------------------------------------------- pitch spelling

    /** Step of a MuseScore tonal pitch class (14 = C, 15 = G, 13 = F ...). */
    static Step stepOfTpc(int tpc) {
        return switch (Math.floorMod(tpc + 1, 7)) {
            case 0 -> Step.F;
            case 1 -> Step.C;
            case 2 -> Step.G;
            case 3 -> Step.D;
            case 4 -> Step.A;
            case 5 -> Step.E;
            default -> Step.B;
        };
    }

    static int alterOfTpc(int tpc) {
        return Math.floorDiv(tpc + 1, 7) - 2;
    }

    static Pitch pitch(int midi, int tpc) {
        Step step = stepOfTpc(tpc);
        int alter = alterOfTpc(tpc);
        int octave = Math.floorDiv(midi - alter - step.semitonesFromC(), 12) - 1;
        return new Pitch(step, octave, alter);
    }

    // ---------------------------------------------------------------- intermediate event

    private record NoteData(Pitch pitch, Accidental shown, boolean tieStart, boolean tieStop) {
    }

    private static final class Ev {
        boolean rest;
        boolean visible = true;
        boolean grace;
        NoteType type = NoteType.QUARTER;
        int dots;
        Fraction onset = Fraction.ZERO;
        Fraction dur = Fraction.ZERO;
        List<NoteData> notes = new ArrayList<>();
        List<Tuplet> tuplets = new ArrayList<>();
        TimeModification timeModification;
        List<Beam> beams = new ArrayList<>();
        List<Articulation> articulations = new ArrayList<>();
        List<Lyric> lyrics = new ArrayList<>();
        List<Slur> slurs = new ArrayList<>();
        List<Pitch> graces = new ArrayList<>();
        Boolean stemUp;
        /** The innermost tuplet this event belongs to (compared by identity), or {@code null}. */
        OpenTuplet group;
    }

    private record Untimed(Fraction onset, MusicElement element) {
    }

    private record Stream(int staff, int voice, List<Ev> events) {
    }

    private record OpenTuplet(int actual, int normal, List<Ev> members) {
    }

    /** What one staff's measure contributes. */
    private static final class StaffMeasure {
        final List<Stream> streams = new ArrayList<>();
        final List<Untimed> untimed = new ArrayList<>();
        KeySignature key;
        TimeSignature time;
        Clef clef;
        boolean startRepeat;
        boolean endRepeat;
        Barline.Style endStyle;
    }

    // ---------------------------------------------------------------- score assembly

    private static final class Builder {
        private final Element score;
        private final int division;
        private int openSlurs;

        Builder(Element score) {
            this.score = score;
            this.division = Math.max(1, intOr(text(score, "Division"), DIVISIONS));
        }

        Score build() {
            Score.Builder result = Score.builder();
            applyMetadata(result);

            List<List<Element>> staffMeasures = new ArrayList<>();
            for (Element staff : children(score, "Staff")) {
                staffMeasures.add(children(staff, "Measure"));
            }
            List<Element> parts = children(score, "Part");
            int firstStaff = 0;
            for (int p = 0; p < parts.size(); p++) {
                Element part = parts.get(p);
                int staves = Math.max(1, children(part, "Staff").size());
                List<List<Element>> own = new ArrayList<>();
                for (int s = 0; s < staves; s++) {
                    own.add(firstStaff + s < staffMeasures.size() ? staffMeasures.get(firstStaff + s) : List.of());
                }
                firstStaff += staves;
                result.addPart(buildPart(part, p + 1, own, parts.size() > 1));
            }
            if (parts.isEmpty()) {
                throw new MuseScoreException("MuseScore score has no parts");
            }
            return result.build();
        }

        private void applyMetadata(Score.Builder result) {
            String title = null;
            String subtitle = null;
            String composer = null;
            String lyricist = null;
            boolean frame = false;
            for (Element staff : children(score, "Staff")) {
                for (Element box : children(staff, null)) {
                    if (!box.getTagName().endsWith("Box")) {
                        continue;
                    }
                    frame = true;
                    for (Element t : children(box, "Text")) {
                        String style = text(t, "style");
                        String value = plain(child(t, "text"));
                        if (style == null || value.isBlank()) {
                            continue;
                        }
                        switch (style.toLowerCase(Locale.ROOT)) {
                            case "title" -> title = title == null ? value : title;
                            case "subtitle" -> subtitle = subtitle == null ? value : subtitle;
                            case "composer" -> composer = composer == null ? value : composer;
                            case "lyricist" -> lyricist = lyricist == null ? value : lyricist;
                            default -> {
                            }
                        }
                    }
                }
            }
            Map<String, String> meta = new HashMap<>();
            for (Element tag : children(score, "metaTag")) {
                meta.put(tag.getAttribute("name"), tag.getTextContent().trim());
            }
            // The metaTags carry MuseScore's placeholders ("Untitled score", "Composer / arranger") whenever the
            // frame text was edited, so they are only a fallback for scores that have no title frame at all.
            if (!frame) {
                title = blankToNull(meta.get("workTitle"));
                composer = blankToNull(meta.get("composer"));
                lyricist = blankToNull(meta.get("lyricist"));
                subtitle = blankToNull(meta.get("subtitle"));
            }
            result.workTitle(title);
            if (subtitle != null && !subtitle.equals(composer)) {
                result.movementTitle(subtitle);
            }
            add(result, "composer", composer);
            add(result, "lyricist", lyricist);
            add(result, "arranger", blankToNull(meta.get("arranger")));
        }

        private static void add(Score.Builder result, String role, String name) {
            Creator creator = Creator.of(role, name);
            if (creator != null) {
                result.addCreator(creator);
            }
        }

        private static String blankToNull(String value) {
            return value == null || value.isBlank() ? null : value;
        }

        /** Visible text of a {@code <text>} element, markup removed. */
        private static String plain(Element text) {
            if (text == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (Node n = text.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                    sb.append(n.getNodeValue());
                } else if (n instanceof Element e && !e.getTagName().equals("sym") && !e.getTagName().equals("font")) {
                    sb.append(plain(e));
                }
            }
            return sb.toString().replace("&nbsp;", " ").trim();
        }

        // ---- part

        private Part buildPart(Element partElement, int number, List<List<Element>> staffMeasures,
                boolean multiPart) {
            Element instrument = child(partElement, "Instrument");
            String name = null;
            String abbreviation = null;
            Map<Integer, Clef> defaultClefs = new HashMap<>();
            if (instrument != null) {
                name = firstNonBlank(text(instrument, "longName"), text(instrument, "trackName"));
                abbreviation = text(instrument, "shortName");
                for (Element clef : children(instrument, "clef")) {
                    Clef parsed = clefOf(clef.getTextContent().trim());
                    if (parsed != null) {
                        defaultClefs.put(intOr(clef.getAttribute("staff"), 1), parsed);
                    }
                }
            }
            if (name == null) {
                name = firstNonBlank(text(partElement, "trackName"), "Part " + number);
            }
            int staves = staffMeasures.size();
            int measureCount = staffMeasures.stream().mapToInt(List::size).max().orElse(0);

            Clef[] clefs = new Clef[staves];
            for (int s = 0; s < staves; s++) {
                clefs[s] = defaultClefs.getOrDefault(s + 1, Clef.treble());
            }
            KeySignature key = KeySignature.cMajor();
            TimeSignature time = TimeSignature.fourFour();

            Part.Builder part = Part.builder("P" + number)
                    .name(name)
                    .abbreviation(abbreviation == null ? "" : abbreviation)
                    .namePrinted(multiPart)
                    .abbreviationPrinted(multiPart);

            for (int m = 0; m < measureCount; m++) {
                List<StaffMeasure> parsed = new ArrayList<>();
                boolean clefChanged = false;
                boolean keyChanged = m == 0;
                boolean timeChanged = m == 0;
                for (int s = 0; s < staves; s++) {
                    List<Element> measures = staffMeasures.get(s);
                    StaffMeasure sm = m < measures.size()
                            ? parseMeasure(measures.get(m), s + 1, time, m == measureCount - 1)
                            : new StaffMeasure();
                    parsed.add(sm);
                    if (sm.clef != null) {
                        clefs[s] = sm.clef;
                        clefChanged = true;
                    }
                    if (s == 0 && sm.key != null) {
                        key = sm.key;
                        keyChanged = true;
                    }
                    if (s == 0 && sm.time != null) {
                        time = sm.time;
                        timeChanged = true;
                    }
                }
                part.addMeasure(buildMeasure(m + 1, parsed, staves, clefs, key, time,
                        keyChanged, timeChanged, clefChanged, m == measureCount - 1));
            }
            return part.build();
        }

        private static String firstNonBlank(String a, String b) {
            return a != null && !a.isBlank() ? a : b;
        }

        private Measure buildMeasure(int number, List<StaffMeasure> staffMeasures, int staves, Clef[] clefs,
                KeySignature key, TimeSignature time, boolean keyChanged, boolean timeChanged, boolean clefChanged,
                boolean last) {
            Measure.Builder measure = Measure.builder(number);

            Attributes.Builder attributes = Attributes.builder();
            boolean any = false;
            if (number == 1) {
                attributes.divisions(division);
                any = true;
            }
            if (keyChanged) {
                attributes.keySignature(key);
                any = true;
            }
            if (timeChanged) {
                attributes.timeSignature(time);
                any = true;
            }
            if (clefChanged || number == 1) {
                if (staves == 1) {
                    attributes.clef(clefs[0]);
                } else {
                    attributes.clefs(List.of(clefs));
                }
                any = true;
            }
            if (number == 1 && staves > 1) {
                attributes.staves(staves);
            }
            if (any) {
                measure.attributes(attributes.build());
            }

            boolean startRepeat = false;
            boolean endRepeat = false;
            Barline.Style style = null;
            for (StaffMeasure sm : staffMeasures) {
                startRepeat |= sm.startRepeat;
                endRepeat |= sm.endRepeat;
                if (sm.endStyle != null) {
                    style = sm.endStyle;
                }
            }
            if (startRepeat) {
                measure.leadingBarline(new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.FORWARD));
            }
            if (endRepeat) {
                measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.BACKWARD));
            } else if (style != null) {
                measure.barline(new Barline(style, Barline.Repeat.NONE));
            } else if (last) {
                measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.NONE));
            }

            boolean primary = true;
            for (int s = 0; s < staffMeasures.size(); s++) {
                StaffMeasure sm = staffMeasures.get(s);
                for (Stream stream : sm.streams) {
                    emit(measure, stream, primary ? sm.untimed : List.of());
                    primary = false;
                }
                if (primary && !sm.untimed.isEmpty()) {
                    sm.untimed.forEach(u -> measure.addElement(u.element()));
                    primary = false;
                }
            }
            return measure.build();
        }

        /** Adds one stream, the untimed marks (chord symbols, texts) placed before the event they belong to. */
        private void emit(Measure.Builder measure, Stream stream, List<Untimed> untimed) {
            List<Untimed> pending = new ArrayList<>(untimed);
            pending.sort((a, b) -> a.onset().compareTo(b.onset()));
            for (Ev ev : stream.events()) {
                Fraction end = ev.onset.plus(ev.dur);
                if (ev.rest && ev.tuplets.isEmpty() && ev.timeModification == null) {
                    List<Fraction> cuts = new ArrayList<>();
                    for (Untimed u : pending) {
                        if (u.onset().compareTo(ev.onset) > 0 && u.onset().compareTo(end) < 0) {
                            cuts.add(u.onset());
                        }
                    }
                    if (!cuts.isEmpty()) {
                        cuts.add(end);
                        Fraction from = ev.onset;
                        for (Fraction cut : cuts) {
                            flush(measure, pending, from);
                            for (Ev piece : restPieces(from, cut.minus(from), ev.visible)) {
                                measure.addElement(toElement(piece, stream));
                            }
                            from = cut;
                        }
                        continue;
                    }
                }
                flush(measure, pending, ev.onset);
                measure.addElement(toElement(ev, stream));
            }
            for (Untimed u : pending) {
                measure.addElement(u.element());
            }
        }

        private static void flush(Measure.Builder measure, List<Untimed> pending, Fraction upTo) {
            while (!pending.isEmpty() && pending.get(0).onset().compareTo(upTo) <= 0) {
                measure.addElement(pending.remove(0).element());
            }
        }

        // ---- measure parsing

        private StaffMeasure parseMeasure(Element measure, int staff, TimeSignature time, boolean last) {
            StaffMeasure result = new StaffMeasure();
            result.startRepeat = child(measure, "startRepeat") != null;
            result.endRepeat = child(measure, "endRepeat") != null;

            Fraction measureLength = Fraction.of(time.beats(), time.beatType());
            String len = measure.getAttribute("len");
            if (!len.isBlank()) {
                measureLength = fraction(len);
            }

            int voiceNumber = 0;
            for (Element voice : children(measure, "voice")) {
                voiceNumber++;
                parseVoice(voice, staff, voiceNumber, measureLength, time, result);
            }
            TimeSignature beamTime = result.time != null ? result.time : time;
            for (Stream stream : result.streams) {
                beam(stream.events(), beamTime);
            }
            return result;
        }

        private void parseVoice(Element voice, int staff, int voiceNumber, Fraction measureLength,
                TimeSignature time, StaffMeasure out) {
            List<Ev> events = new ArrayList<>();
            List<OpenTuplet> tuplets = new ArrayList<>();
            List<Pitch> pendingGraces = new ArrayList<>();
            List<Slur> pendingSlurs = new ArrayList<>();
            Fraction cursor = Fraction.ZERO;
            Fraction streamEnd = Fraction.ZERO;
            int tupletNumber = 0;

            for (Element e : children(voice, null)) {
                switch (e.getTagName()) {
                    case "location" -> cursor = cursor.plus(fraction(text(e, "fractions")));
                    case "Tuplet" -> {
                        int actual = intOr(text(e, "actualNotes"), 3);
                        int normal = intOr(text(e, "normalNotes"), 2);
                        tuplets.add(new OpenTuplet(Math.max(1, actual), Math.max(1, normal), new ArrayList<>()));
                    }
                    case "endTuplet" -> {
                        if (!tuplets.isEmpty()) {
                            closeTuplet(tuplets.remove(tuplets.size() - 1), ++tupletNumber);
                        }
                    }
                    case "Chord", "Rest" -> {
                        boolean rest = e.getTagName().equals("Rest");
                        Ev ev = event(e, rest, tuplets, measureLength);
                        if (ev == null) {
                            break;
                        }
                        if (ev.grace) {
                            if (!rest && !ev.notes.isEmpty()) {
                                pendingGraces.add(ev.notes.get(0).pitch());
                            }
                            break;
                        }
                        if (cursor.compareTo(streamEnd) > 0) {
                            Fraction gap = cursor.minus(streamEnd);
                            events.addAll(restPieces(streamEnd, gap, false));
                        }
                        ev.onset = cursor;
                        if (!rest) {
                            ev.graces.addAll(pendingGraces);
                            pendingGraces.clear();
                            ev.slurs.addAll(pendingSlurs);
                            pendingSlurs.clear();
                        }
                        events.add(ev);
                        for (OpenTuplet open : tuplets) {
                            open.members().add(ev);
                        }
                        ev.group = tuplets.isEmpty() ? null : tuplets.get(tuplets.size() - 1);
                        cursor = cursor.plus(ev.dur);
                        streamEnd = cursor;
                    }
                    case "Spanner" -> spanner(e, pendingSlurs);
                    case "Harmony" -> {
                        Harmony harmony = harmony(e);
                        if (harmony != null) {
                            out.untimed.add(new Untimed(cursor, harmony));
                        }
                    }
                    case "Tempo" -> {
                        Direction d = tempo(e);
                        if (d != null) {
                            out.untimed.add(new Untimed(cursor, d));
                        }
                    }
                    case "SystemText", "StaffText", "PlayTechAnnotation", "ExpressionText" -> {
                        String value = plain(child(e, "text"));
                        if (!value.isBlank()) {
                            out.untimed.add(new Untimed(cursor, new Direction(
                                    new DirectionType.Words(value, false, false), Placement.ABOVE)));
                        }
                    }
                    case "RehearsalMark" -> {
                        String value = plain(child(e, "text"));
                        if (!value.isBlank()) {
                            out.untimed.add(new Untimed(cursor, new Direction(
                                    new DirectionType.Rehearsal(value), Placement.ABOVE)));
                        }
                    }
                    case "Dynamic" -> {
                        DynamicMark mark = dynamic(text(e, "subtype"));
                        if (mark != null) {
                            out.untimed.add(new Untimed(cursor, new Direction(
                                    new DirectionType.Dynamic(mark), Placement.BELOW)));
                        }
                    }
                    case "KeySig" -> {
                        String key = firstNonBlank(text(e, "actualKey"), firstNonBlank(text(e, "concertKey"),
                                text(e, "accidental")));
                        if (key != null) {
                            out.key = new KeySignature(Math.max(-7, Math.min(7, intOr(key, 0))));
                        }
                    }
                    case "TimeSig" -> {
                        int n = intOr(text(e, "sigN"), 0);
                        int d = intOr(text(e, "sigD"), 0);
                        if (n > 0 && d > 0) {
                            out.time = new TimeSignature(n, d, symbolOf(text(e, "subtype")));
                        }
                    }
                    case "Clef" -> {
                        Clef clef = clefOf(firstNonBlank(text(e, "concertClefType"), text(e, "transposingClefType")));
                        if (clef != null) {
                            out.clef = clef;
                        }
                    }
                    case "BarLine" -> {
                        String subtype = text(e, "subtype");
                        if ("double".equals(subtype)) {
                            out.endStyle = Barline.Style.DOUBLE;
                        } else if ("end".equals(subtype)) {
                            out.endStyle = Barline.Style.FINAL;
                        }
                    }
                    default -> {
                    }
                }
            }
            if (!events.isEmpty()) {
                out.streams.add(new Stream(staff, voiceNumber, events));
            }
        }

        private static TimeSignature.Symbol symbolOf(String subtype) {
            if (subtype == null) {
                return TimeSignature.Symbol.NUMBERS;
            }
            return switch (subtype.toLowerCase(Locale.ROOT)) {
                case "fourfour", "common" -> TimeSignature.Symbol.COMMON;
                case "allabreve", "cut" -> TimeSignature.Symbol.CUT;
                default -> TimeSignature.Symbol.NUMBERS;
            };
        }

        private void closeTuplet(OpenTuplet open, int number) {
            if (open.members().isEmpty()) {
                return;
            }
            boolean bracket = false;
            for (Ev ev : open.members()) {
                if (ev.rest || ev.type.quarterValue() >= 1.0) {
                    bracket = true;
                }
            }
            Ev first = open.members().get(0);
            Ev last = open.members().get(open.members().size() - 1);
            first.tuplets.add(new Tuplet(number, Tuplet.Type.START, bracket, open.actual(), open.normal(),
                    Placement.DEFAULT));
            last.tuplets.add(new Tuplet(number, Tuplet.Type.STOP, bracket, open.actual(), open.normal(),
                    Placement.DEFAULT));
        }

        // ---- events

        private Ev event(Element e, boolean rest, List<OpenTuplet> tuplets, Fraction measureLength) {
            String durationType = text(e, "durationType");
            Ev ev = new Ev();
            ev.rest = rest;
            ev.dots = Math.max(0, intOr(text(e, "dots"), 0));
            ev.grace = children(e, null).stream().anyMatch(c -> {
                String t = c.getTagName();
                return t.equals("acciaccatura") || t.equals("appoggiatura") || t.startsWith("grace");
            });

            Fraction written;
            if (durationType == null || durationType.equals("measure")) {
                if (!rest) {
                    return null;
                }
                written = fraction(text(e, "duration"));
                if (written.isZero()) {
                    written = measureLength;
                }
                ev.type = noteTypeOf(written);
                ev.dots = written.compareTo(wholeFraction(ev.type).times(Fraction.of(3, 2))) == 0 ? 1 : 0;
            } else {
                ev.type = noteTypeOf(durationType);
                if (ev.type == null) {
                    return null;
                }
                written = wholeFraction(ev.type);
                Fraction add = written;
                for (int i = 0; i < ev.dots; i++) {
                    add = add.times(Fraction.of(1, 2));
                    written = written.plus(add);
                }
            }
            int actual = 1;
            int normal = 1;
            for (OpenTuplet open : tuplets) {
                actual *= open.actual();
                normal *= open.normal();
            }
            if (actual != normal) {
                ev.timeModification = new TimeModification(actual, normal);
                written = written.times(Fraction.of(normal, actual));
            }
            ev.dur = ev.grace ? Fraction.ZERO : written;
            if (rest) {
                ev.visible = !"0".equals(text(e, "visible"));
                return ev;
            }

            String stem = text(e, "StemDirection");
            if (stem != null) {
                ev.stemUp = stem.equalsIgnoreCase("up") ? Boolean.TRUE
                        : stem.equalsIgnoreCase("down") ? Boolean.FALSE : null;
            }
            for (Element n : children(e, "Note")) {
                int midi = intOr(text(n, "pitch"), 60);
                int tpc = intOr(text(n, "tpc"), 14);
                Accidental shown = null;
                Element accidental = child(n, "Accidental");
                if (accidental != null) {
                    shown = accidentalOf(text(accidental, "subtype"));
                }
                boolean tieStart = false;
                boolean tieStop = false;
                for (Element sp : children(n, "Spanner")) {
                    if ("Tie".equals(sp.getAttribute("type"))) {
                        tieStart |= child(sp, "next") != null;
                        tieStop |= child(sp, "prev") != null;
                    }
                }
                ev.notes.add(new NoteData(pitch(midi, tpc), shown, tieStart, tieStop));
            }
            if (ev.notes.isEmpty()) {
                return null;
            }
            for (Element a : children(e, "Articulation")) {
                Articulation articulation = articulationOf(text(a, "subtype"));
                if (articulation != null && !ev.articulations.contains(articulation)) {
                    ev.articulations.add(articulation);
                }
            }
            if (child(e, "Fermata") != null) {
                ev.articulations.add(Articulation.FERMATA);
            }
            for (Element l : children(e, "Lyrics")) {
                String value = plain(child(l, "text"));
                if (!value.isBlank()) {
                    Syllabic syllabic = switch (firstNonBlank(text(l, "syllabic"), "single")) {
                        case "begin" -> Syllabic.BEGIN;
                        case "middle" -> Syllabic.MIDDLE;
                        case "end" -> Syllabic.END;
                        default -> Syllabic.SINGLE;
                    };
                    ev.lyrics.add(new Lyric(value, syllabic, intOr(text(l, "no"), 0) + 1));
                }
            }
            return ev;
        }

        private void spanner(Element e, List<Slur> pending) {
            if (!"Slur".equals(e.getAttribute("type"))) {
                return;
            }
            if (child(e, "next") != null) {
                openSlurs++;
                pending.add(new Slur(Math.max(1, openSlurs), Slur.Type.START, Placement.DEFAULT));
            } else if (child(e, "prev") != null && openSlurs > 0) {
                pending.add(new Slur(openSlurs, Slur.Type.STOP, Placement.DEFAULT));
                openSlurs--;
            }
        }

        private static Fraction wholeFraction(NoteType type) {
            return switch (type) {
                case MAXIMA -> Fraction.of(8);
                case LONG -> Fraction.of(4);
                case BREVE -> Fraction.of(2);
                case WHOLE -> Fraction.of(1);
                case HALF -> Fraction.of(1, 2);
                case QUARTER -> Fraction.of(1, 4);
                case EIGHTH -> Fraction.of(1, 8);
                case SIXTEENTH -> Fraction.of(1, 16);
                case THIRTY_SECOND -> Fraction.of(1, 32);
                case SIXTY_FOURTH -> Fraction.of(1, 64);
                case HUNDRED_TWENTY_EIGHTH -> Fraction.of(1, 128);
            };
        }

        private static NoteType noteTypeOf(String value) {
            return switch (value) {
                case "long" -> NoteType.LONG;
                case "breve" -> NoteType.BREVE;
                case "whole" -> NoteType.WHOLE;
                case "half" -> NoteType.HALF;
                case "quarter" -> NoteType.QUARTER;
                case "eighth" -> NoteType.EIGHTH;
                case "16th" -> NoteType.SIXTEENTH;
                case "32nd" -> NoteType.THIRTY_SECOND;
                case "64th" -> NoteType.SIXTY_FOURTH;
                case "128th" -> NoteType.HUNDRED_TWENTY_EIGHTH;
                default -> null;
            };
        }

        /** The largest plain note type that fits in a rest of this length. */
        private static NoteType noteTypeOf(Fraction whole) {
            for (NoteType type : NoteType.values()) {
                if (type.ordinal() >= NoteType.WHOLE.ordinal()
                        && wholeFraction(type).compareTo(whole) <= 0) {
                    return type;
                }
            }
            return NoteType.HUNDRED_TWENTY_EIGHTH;
        }

        /** Visible or invisible rests of standard lengths covering {@code length} from {@code from}. */
        private static List<Ev> restPieces(Fraction from, Fraction length, boolean visible) {
            List<Ev> pieces = new ArrayList<>();
            Fraction at = from;
            Fraction left = length;
            Fraction smallest = wholeFraction(NoteType.HUNDRED_TWENTY_EIGHTH);
            while (left.compareTo(smallest) >= 0) {
                NoteType type = noteTypeOf(left);
                if (type.ordinal() < NoteType.WHOLE.ordinal()) {
                    type = NoteType.WHOLE;
                }
                Fraction piece = wholeFraction(type);
                if (piece.compareTo(left) > 0) {
                    break;
                }
                Ev ev = new Ev();
                ev.rest = true;
                ev.visible = visible;
                ev.type = type;
                ev.onset = at;
                ev.dur = piece;
                pieces.add(ev);
                at = at.plus(piece);
                left = left.minus(piece);
            }
            return pieces;
        }

        // ---- beams

        private static void beam(List<Ev> events, TimeSignature time) {
            Fraction beat = Fraction.of(1, time.beatType());
            Fraction eighthSpan = time.beatType() == 4 && time.beats() % 2 == 0 ? Fraction.of(1, 2)
                    : time.beatType() == 8 && time.beats() % 3 == 0 ? Fraction.of(3, 8) : beat;
            if (time.beatType() == 8 && time.beats() % 3 == 0) {
                beat = Fraction.of(3, 8);
            }
            List<Ev> group = new ArrayList<>();
            Ev previous = null;
            for (Ev ev : events) {
                boolean beamable = !ev.rest && ev.type.quarterValue() < 1.0;
                if (!beamable) {
                    flushBeams(group);
                    previous = null;
                    continue;
                }
                if (previous != null && previous.group != ev.group) {
                    // A tuplet is beamed on its own, never joined to the notes before or after it.
                    flushBeams(group);
                } else if (previous != null && ev.group == null) {
                    Fraction span = previous.type == NoteType.EIGHTH && ev.type == NoteType.EIGHTH ? eighthSpan
                            : beat;
                    boolean contiguous = previous.onset.plus(previous.dur).compareTo(ev.onset) == 0;
                    if (!contiguous || divisible(ev.onset, span)) {
                        flushBeams(group);
                    }
                }
                group.add(ev);
                previous = ev;
            }
            flushBeams(group);
        }

        private static boolean divisible(Fraction value, Fraction by) {
            Fraction q = value.times(Fraction.of(by.denominator(), by.numerator()));
            return q.denominator() == 1;
        }

        private static void flushBeams(List<Ev> group) {
            if (group.size() >= 2) {
                int max = 1;
                for (Ev ev : group) {
                    max = Math.max(max, level(ev.type));
                }
                for (int level = 1; level <= max; level++) {
                    int i = 0;
                    while (i < group.size()) {
                        if (level(group.get(i).type) < level) {
                            i++;
                            continue;
                        }
                        int j = i;
                        while (j + 1 < group.size() && level(group.get(j + 1).type) >= level) {
                            j++;
                        }
                        if (j == i) {
                            Beam.State hook = i == 0 ? Beam.State.FORWARD_HOOK : Beam.State.BACKWARD_HOOK;
                            group.get(i).beams.add(new Beam(level, hook));
                        } else {
                            for (int k = i; k <= j; k++) {
                                Beam.State state = k == i ? Beam.State.BEGIN
                                        : k == j ? Beam.State.END : Beam.State.CONTINUE;
                                group.get(k).beams.add(new Beam(level, state));
                            }
                        }
                        i = j + 1;
                    }
                }
            }
            group.clear();
        }

        private static int level(NoteType type) {
            return switch (type) {
                case EIGHTH -> 1;
                case SIXTEENTH -> 2;
                case THIRTY_SECOND -> 3;
                case SIXTY_FOURTH -> 4;
                case HUNDRED_TWENTY_EIGHTH -> 5;
                default -> 0;
            };
        }

        // ---- model elements

        private MusicElement toElement(Ev ev, Stream stream) {
            Duration duration = durationOf(ev.dur);
            if (ev.rest) {
                Rest.Builder rest = Rest.builder()
                        .duration(duration)
                        .type(ev.type)
                        .dots(ev.dots)
                        .staff(stream.staff())
                        .voice(stream.voice())
                        .visible(ev.visible)
                        .timeModification(ev.timeModification);
                ev.tuplets.forEach(rest::addTuplet);
                return rest.build();
            }
            List<Note> notes = new ArrayList<>();
            for (int i = 0; i < ev.notes.size(); i++) {
                NoteData data = ev.notes.get(i);
                Note.Builder note = Note.builder()
                        .pitch(data.pitch())
                        .duration(duration)
                        .type(ev.type)
                        .dots(ev.dots)
                        .tieStart(data.tieStart())
                        .tieStop(data.tieStop())
                        .displayedAccidental(data.shown())
                        .staff(stream.staff())
                        .voice(stream.voice())
                        .stemUp(ev.stemUp)
                        .timeModification(ev.timeModification);
                ev.beams.forEach(note::addBeam);
                if (i == 0) {
                    ev.articulations.forEach(note::addArticulation);
                    ev.lyrics.forEach(note::addLyric);
                    ev.slurs.forEach(note::addSlur);
                    ev.tuplets.forEach(note::addTuplet);
                    note.graceNotes(ev.graces);
                }
                notes.add(note.build());
            }
            return notes.size() == 1 ? notes.get(0) : new Chord(notes);
        }

        private Duration durationOf(Fraction whole) {
            Fraction quarters = whole.times(4);
            long d = quarters.denominator();
            if (d <= division && division % d == 0) {
                return new Duration((int) (quarters.numerator() * (division / d)), division);
            }
            return new Duration((int) quarters.numerator(), (int) d);
        }

        // ---- text objects

        private static Harmony harmony(Element e) {
            Element info = child(e, "harmonyInfo");
            if (info == null) {
                return null;
            }
            String rootText = text(info, "root");
            if (rootText == null) {
                return null;
            }
            int rootTpc = intOr(rootText, 14);
            String name = firstNonBlank(text(info, "name"), "");
            Harmony.Bass bass = null;
            String bassText = text(info, "bass");
            if (bassText != null) {
                int tpc = intOr(bassText, 14);
                bass = new Harmony.Bass(stepOfTpc(tpc), alterOfTpc(tpc));
            }
            return new Harmony(new Harmony.Root(stepOfTpc(rootTpc), alterOfTpc(rootTpc)), kindOf(name),
                    Optional.ofNullable(bass), Optional.of(name));
        }

        private static HarmonyKind kindOf(String name) {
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

        private static Direction tempo(Element e) {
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
            String raw = e.getElementsByTagName("sym").getLength() > 0
                    ? e.getElementsByTagName("sym").item(0).getTextContent() : "";
            NoteType unit = raw.contains("Half") ? NoteType.HALF : raw.contains("8th") ? NoteType.EIGHTH
                    : NoteType.QUARTER;
            boolean dotted = e.getElementsByTagName("sym").getLength() > 1
                    && e.getElementsByTagName("sym").item(1).getTextContent().contains("AugmentationDot");
            double unitQuarters = unit.quarterValue() * (dotted ? 1.5 : 1.0);
            int bpm = (int) Math.round(quartersPerMinute / unitQuarters);
            return new Direction(new DirectionType.Metronome(unit, dotted, bpm), Placement.ABOVE);
        }

        private static DynamicMark dynamic(String subtype) {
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

        private static Accidental accidentalOf(String subtype) {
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
            if (s.equals("accidentalflat")) {
                return Accidental.FLAT;
            }
            if (s.equals("accidentalsharp")) {
                return Accidental.SHARP;
            }
            if (s.equals("accidentalnatural")) {
                return Accidental.NATURAL;
            }
            return null;
        }

        private static Articulation articulationOf(String subtype) {
            if (subtype == null) {
                return null;
            }
            if (subtype.startsWith("articAccent")) {
                return Articulation.ACCENT;
            }
            if (subtype.startsWith("articStaccatissimo")) {
                return Articulation.STACCATISSIMO;
            }
            if (subtype.startsWith("articStaccato")) {
                return Articulation.STACCATO;
            }
            if (subtype.startsWith("articTenuto")) {
                return Articulation.TENUTO;
            }
            if (subtype.startsWith("articMarcato")) {
                return Articulation.MARCATO;
            }
            if (subtype.startsWith("articUpBow") || subtype.startsWith("stringsUpBow")) {
                return Articulation.UP_BOW;
            }
            if (subtype.startsWith("articDownBow") || subtype.startsWith("stringsDownBow")) {
                return Articulation.DOWN_BOW;
            }
            return null;
        }

        /** MuseScore clef type name ({@code G}, {@code F8vb}, {@code C3} ...). */
        private static Clef clefOf(String type) {
            if (type == null || type.isBlank()) {
                return null;
            }
            String t = type.trim();
            return switch (t) {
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

    /** Test hook: decode a UTF-8 {@code .mscx} string. */
    static Score readXml(String xml) {
        return new MuseScoreReader().read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }
}
