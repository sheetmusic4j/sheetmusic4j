package com.sheetmusic4j.core.musicxml;

import static com.sheetmusic4j.core.musicxml.MusicXmlNames.ALTER;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.ATTRIBUTES;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BACKUP;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BARLINE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BAR_STYLE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.BASS;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.CLEF;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DIRECTION_TYPE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DURATION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DYNAMICS;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.FORWARD;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.HARMONY;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.HEAVY_LIGHT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.IDENTIFICATION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.KIND;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LIGHT_HEAVY;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LINE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LOCATION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.LYRIC;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.MEASURE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.METRONOME;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.NOTE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.OCTAVE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PART;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PART_GROUP;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PRINT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.ROOT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.SCORE_PART;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.SIGN;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.STEP;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TEXT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TIME;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TUPLET;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.TYPE;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.DIRECTION;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.NUMBER;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.PLACEMENT;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.START;
import static com.sheetmusic4j.core.musicxml.MusicXmlNames.STOP;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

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
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.DynamicMark;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.GroupSymbol;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.PartGroup;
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
 * Reads a MusicXML {@code score-partwise} document into a {@link Score}.
 *
 * <p>Only a renderable subset is handled: part list, measures, attributes
 * (divisions, key, time, clef), and notes (pitch, rest, chord, duration, type,
 * dots, ties). Unknown elements are ignored leniently.
 */
public final class MusicXmlReader implements ScoreReader {
    private static final String PRINT_OBJECT = "print-object";

    /**
     * Set of {@code <credit-type>} values recognised as creator roles when we
     * fall back to {@code <credit>} elements (only used if the corresponding
     * role is not already in {@code <identification>}).
     */

    private static final Set<String> KNOWN_CREATOR_ROLES = Set.of(
            "composer", "lyricist", "arranger", "poet", "translator", "transcriber");

    private final XMLInputFactory factory;

    public MusicXmlReader() {
        this.factory = XMLInputFactory.newFactory();
        // Harden against XXE: disable external entities and DTD loading.
        this.factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        this.factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
    }

    @Override
    public Score read(Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            return read(in);
        } catch (IOException e) {
            throw new MusicXmlException("Could not read MusicXML file: " + path, e);
        }
    }

    @Override
    public Score read(InputStream in) {
        XMLStreamReader reader = null;
        try {
            InputStream xml = unwrapIfCompressed(in);
            reader = factory.createXMLStreamReader(xml);
            return parseDocument(reader);
        } catch (IOException | XMLStreamException e) {
            throw new MusicXmlException("Failed to parse MusicXML", e);
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (XMLStreamException ignored) {
                    // ignore
                }
            }
        }
    }

    /**
     * Compressed MusicXML ({@code .mxl}) is a ZIP archive whose
     * {@code META-INF/container.xml} points at the actual score document;
     * detect the ZIP signature and unpack it before handing the stream to StAX.
     */
    private InputStream unwrapIfCompressed(InputStream in) throws IOException {
        BufferedInputStream buffered = new BufferedInputStream(in);
        buffered.mark(4);
        byte[] signature = buffered.readNBytes(4);
        buffered.reset();
        if (!isZipSignature(signature)) {
            return buffered;
        }

        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(buffered)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    byte[] bytes = BoundedRead.readAtMost(zip, BoundedRead.MAX_ENTRY_BYTES, entry.getName());
                    total += bytes.length;
                    if (total > BoundedRead.MAX_TOTAL_BYTES) {
                        throw new IOException("Compressed MusicXML archive exceeds the maximum total size of "
                                + BoundedRead.MAX_TOTAL_BYTES + " bytes");
                    }
                    entries.put(entry.getName(), bytes);
                }
            }
        }

        String rootFile = findRootFile(entries.get("META-INF/container.xml"));
        byte[] xmlBytes = rootFile != null ? entries.get(rootFile) : null;
        if (xmlBytes == null) {
            xmlBytes = entries.entrySet().stream()
                    .filter(e -> !e.getKey().startsWith("META-INF/")
                            && e.getKey().toLowerCase(Locale.ROOT).endsWith(".xml"))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElseThrow(() -> new MusicXmlException(
                            "No MusicXML root file found in compressed archive"));
        }
        return new ByteArrayInputStream(xmlBytes);
    }

    private static boolean isZipSignature(byte[] signature) {
        return signature.length >= 4
                && signature[0] == 'P' && signature[1] == 'K'
                && signature[2] == 3 && signature[3] == 4;
    }

    private String findRootFile(byte[] containerXml) {
        if (containerXml == null) {
            return null;
        }
        try {
            XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(containerXml));
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT && "rootfile".equals(reader.getLocalName())) {
                        return reader.getAttributeValue(null, "full-path");
                    }
                }
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            return null;
        }
        return null;
    }

    private Score parseDocument(XMLStreamReader reader) throws XMLStreamException {
        Score.Builder score = Score.builder();
        Map<String, ScorePartInfo> scoreParts = new LinkedHashMap<>();
        Map<String, Part.Builder> partBuilders = new LinkedHashMap<>();
        List<String> partOrder = new ArrayList<>();
        // Groups pending a matching type="stop" sentinel. In canonical
        // formatting <part-group start> appears immediately before the
        // <score-part>s it wraps and <part-group stop> immediately after,
        // so "startIndex = current partOrder.size()" and "endIndex =
        // partOrder.size() - 1 at stop" together yield inclusive part
        // ranges. Malformed groups (stop without start, unclosed at EOF)
        // are silently dropped.
        Map<Integer, PendingGroup> openGroups = new LinkedHashMap<>();
        // Number of <score-part> entries seen so far inside <part-list>.
        // Drives inclusive part-index bookkeeping for <part-group> sentinels
        // — <part> elements themselves appear only after <part-list>, so we
        // cannot use partOrder.size() here.
        int[] scorePartCount = {0};

        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                String name = reader.getLocalName();
                switch (name) {
                    case "work-title" -> score.workTitle(readText(reader));
                    case "movement-title" -> score.movementTitle(readText(reader));
                    case IDENTIFICATION -> readIdentification(reader, score);
                    case "credit" -> readCredit(reader, score);
                    case SCORE_PART -> {
                        readScorePart(reader, scoreParts);
                        scorePartCount[0]++;
                    }
                    case PART_GROUP -> handlePartGroup(reader, score, openGroups, scorePartCount[0]);
                    case PART -> {
                        String id = reader.getAttributeValue(null, "id");
                        Part.Builder part = partBuilder(id, scoreParts.get(id));
                        partBuilders.put(id, part);
                        partOrder.add(id);
                        readPart(reader, part);
                    }
                    default -> { /* ignore */ }
                }
            }
        }

        for (String id : partOrder) {
            score.addPart(partBuilders.get(id).build());
        }
        return score.build();
    }

    /** A part builder named as the {@code <score-part>} declared it (or unnamed without one). */
    private static Part.Builder partBuilder(String id, ScorePartInfo info) {
        Part.Builder part = Part.builder(id);
        if (info != null) {
            part.name(info.name()).abbreviation(info.abbreviation())
                    .namePrinted(info.namePrinted()).abbreviationPrinted(info.abbreviationPrinted());
        }
        return part;
    }

    /**
     * Handle a single {@code <part-group>} element. On {@code type="start"}
     * records a {@link PendingGroup} keyed by the group number; on
     * {@code type="stop"} closes the matching pending group and appends the
     * resulting {@link PartGroup} to the score. Malformed cases (stop
     * without start, missing type attribute, unknown type) are dropped
     * without throwing.
     *
     * @param reader       the XML reader positioned on the start element
     * @param score        the target score builder
     * @param openGroups   currently pending group starts, keyed by number
     * @param currentIndex the index of the next {@code <score-part>} that
     *                     will follow (i.e. {@code partOrder.size()})
     */
    private void handlePartGroup(XMLStreamReader reader, Score.Builder score,
                                 Map<Integer, PendingGroup> openGroups, int currentIndex)
            throws XMLStreamException {
        int number = parseIntOr(reader.getAttributeValue(null, NUMBER), 1);
        String type = reader.getAttributeValue(null, TYPE);
        ParsedPartGroup parsed = readPartGroup(reader);
        if (START.equalsIgnoreCase(type)) {
            openGroups.put(number, new PendingGroup(
                    number, currentIndex, parsed.symbol, parsed.barline,
                    parsed.name, parsed.abbreviation));
        } else if (STOP.equalsIgnoreCase(type)) {
            PendingGroup pending = openGroups.remove(number);
            if (pending == null) {
                // Malformed input — drop silently.
                return;
            }
            int endIndex = currentIndex - 1;
            if (endIndex < pending.startIndex) {
                // Empty group (no score-parts in between) — drop.
                return;
            }
            score.addPartGroup(new PartGroup(
                    pending.number, pending.startIndex, endIndex,
                    pending.symbol, pending.barline, pending.name, pending.abbreviation));
        }
    }

    /**
     * Read the body of a {@code <part-group>} element up to its matching
     * end tag, collecting the optional child elements the model cares
     * about.
     */
    private ParsedPartGroup readPartGroup(XMLStreamReader reader) throws XMLStreamException {
        String name = null;
        String abbreviation = null;
        GroupSymbol symbol = GroupSymbol.NONE;
        boolean barline = false;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (reader.getLocalName()) {
                    case "group-name" -> name = readText(reader);
                    case "group-abbreviation" -> abbreviation = readText(reader);
                    case "group-symbol" -> symbol = GroupSymbol.fromXml(readText(reader));
                    case "group-barline" -> {
                        String text = readText(reader);
                        barline = text != null && text.trim().equalsIgnoreCase("yes");
                    }
                    default -> skipElement(reader);
                }
            } else if (event == XMLStreamConstants.END_ELEMENT
                    && PART_GROUP.equals(reader.getLocalName())) {
                break;
            }
        }
        return new ParsedPartGroup(symbol, barline, name, abbreviation);
    }

    /**
     * Transient record capturing the payload of a single {@code <part-group>}
     * element (without its number/type attributes, which drive the
     * pairing logic).
     */
    private record ParsedPartGroup(GroupSymbol symbol, boolean barline,
                                   String name, String abbreviation) {
    }

    /**
     * Bookkeeping for a {@code <part-group type="start"/>} awaiting its
     * matching stop sentinel.
     */
    private record PendingGroup(int number, int startIndex, GroupSymbol symbol,
                                boolean barline, String name, String abbreviation) {
    }

    /**
     * Immutable pair of a part's full name and abbreviation, gathered from
     * a single {@code <score-part>} entry in the {@code <part-list>}.
     */
    private record ScorePartInfo(String name, String abbreviation,
                                 boolean namePrinted, boolean abbreviationPrinted) {
    }

    /** Reads the children of the current element up to its end tag; the handler must read or skip each one. */
    private void eachChild(XMLStreamReader reader, String end, ChildReader handler) throws XMLStreamException {
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                handler.read(reader.getLocalName());
            } else if (event == XMLStreamConstants.END_ELEMENT && end.equals(reader.getLocalName())) {
                return;
            }
        }
    }

    @FunctionalInterface
    private interface ChildReader {
        void read(String name) throws XMLStreamException;
    }

    private void readIdentification(XMLStreamReader reader, Score.Builder score) throws XMLStreamException {
        eachChild(reader, IDENTIFICATION, name -> {
            if (!"creator".equals(name)) {
                skipElement(reader);
                return;
            }
            String type = reader.getAttributeValue(null, TYPE);
            Creator creator = Creator.of(type, readText(reader));
            if (creator != null && !score.hasCreatorRole(creator.role())) {
                score.addCreator(creator);
            }
        });
    }

    private void readCredit(XMLStreamReader reader, Score.Builder score) throws XMLStreamException {
        String[] credit = new String[2]; // type, words: the first of each wins
        eachChild(reader, "credit", name -> {
            switch (name) {
                case "credit-type" -> credit[0] = firstNonNull(credit[0], creditText(reader, true));
                case "credit-words" -> credit[1] = firstNonNull(credit[1], creditText(reader, false));
                default -> skipElement(reader);
            }
        });
        if (credit[0] != null && credit[1] != null) {
            applyCredit(score, credit[0], credit[1]);
        }
    }

    private static String firstNonNull(String first, String second) {
        return first != null ? first : second;
    }

    /** The text of a credit element, or null when blank; a type is lower-cased. */
    private String creditText(XMLStreamReader reader, boolean type) throws XMLStreamException {
        String text = readText(reader);
        if (text == null || text.isBlank()) {
            return null;
        }
        return type ? text.trim().toLowerCase(Locale.ROOT) : text;
    }

    /**
     * What the credits print on the page is what the author sees, and what notation programs keep current:
     * work-title is often left at the program's placeholder ("Untitled score"). Creators are different:
     * {@code <identification>} deliberately wins over a credit for the same role.
     */
    private static void applyCredit(Score.Builder score, String type, String words) {
        switch (type) {
            case "title" -> score.workTitle(words.trim());
            case "subtitle" -> score.movementTitle(words.trim());
            default -> {
                // Other values need no handling.
            }
        }
        if (KNOWN_CREATOR_ROLES.contains(type) && !score.hasCreatorRole(type)) {
            Creator creator = Creator.of(type, words);
            if (creator != null) {
                score.addCreator(creator);
            }
        }
    }

    /**
     * Consume the current element including all nested content. Used to
     * safely skip unknown children when scanning {@code <identification>} /
     * {@code <credit>}.
     */
    private void skipElement(XMLStreamReader reader) throws XMLStreamException {
        int depth = 1;
        while (reader.hasNext() && depth > 0) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    private void readScorePart(XMLStreamReader reader, Map<String, ScorePartInfo> scoreParts) throws XMLStreamException {
        String id = reader.getAttributeValue(null, "id");
        String name = null;
        String abbreviation = null;
        boolean namePrinted = true;
        boolean abbreviationPrinted = true;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (reader.getLocalName()) {
                    case "part-name" -> {
                        namePrinted = !"no".equals(reader.getAttributeValue(null, PRINT_OBJECT));
                        String text = readText(reader);
                        name = text.isBlank() ? null : text;
                    }
                    case "part-abbreviation" -> {
                        abbreviationPrinted = !"no".equals(reader.getAttributeValue(null, PRINT_OBJECT));
                        abbreviation = readText(reader);
                    }
                    default -> { /* ignore other score-part children */ }
                }
            } else if (event == XMLStreamConstants.END_ELEMENT && SCORE_PART.equals(reader.getLocalName())) {
                break;
            }
        }
        if (id != null) {
            scoreParts.put(id, new ScorePartInfo(name, abbreviation, namePrinted, abbreviationPrinted));
        }
    }

    private void readPart(XMLStreamReader reader, Part.Builder part) throws XMLStreamException {
        // divisions carry over between measures within a part, same as
        // clefsByStaff below.
        int[] divisions = {1};
        // Carries each staff's most recently seen clef across the whole
        // part, keyed by <clef number="..."> (1-indexed staff number) -
        // shared across every measure so a later measure's partial clef
        // change (naming only one staff) merges positionally onto the
        // right staff instead of shifting into whichever list index the
        // partial block alone would occupy (see readAttributes).
        Map<Integer, Clef> clefsByStaff = new TreeMap<>();
        // The volta bracket that is open, which may span several measures.
        String[] openEnding = {null};
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                if (MEASURE.equals(reader.getLocalName())) {
                    int number = parseIntOr(reader.getAttributeValue(null, NUMBER), 0);
                    part.addMeasure(readMeasure(reader, number, divisions, clefsByStaff, openEnding));
                }
            } else if (event == XMLStreamConstants.END_ELEMENT && PART.equals(reader.getLocalName())) {
                break;
            }
        }
    }

    private Measure readMeasure(XMLStreamReader reader, int number, int[] divisions,
                                Map<Integer, Clef> clefsByStaff, String[] openEnding) throws XMLStreamException {
        MeasureParse parse = new MeasureParse(number, divisions, clefsByStaff, openEnding);
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                parse.element(reader);
            } else if (event == XMLStreamConstants.END_ELEMENT && MEASURE.equals(reader.getLocalName())) {
                break;
            }
        }
        return parse.finish();
    }

    /**
     * The state of reading one measure. The time position moves with notes and with {@code <backup>} and
     * {@code <forward>}; a voice that resumes later than its own end (a second voice entering after a backup) gets
     * an invisible rest for the gap, so every voice reads as one gap-free timeline (see {@link MeasureTiming}).
     */
    private final class MeasureParse {
        private final Measure.Builder measure;
        private final int[] divisions;
        private final Map<Integer, Clef> clefsByStaff;
        private final String[] openEnding;
        private final List<Note> pendingChord = new ArrayList<>();
        private final Map<MeasureTiming.VoiceKey, Fraction> voiceEnds = new HashMap<>();
        /** Grace notes take no time; they are attached to the next real note. */
        private final List<Pitch> pendingGrace = new ArrayList<>();
        /** Chord symbols with a positive {@code <offset>} belong later in the bar than where they are written. */
        private final List<OffsetHarmony> delayed = new ArrayList<>();
        /**
         * A measure can carry several {@code <attributes>} blocks (a mid-measure clef change on one staff of a
         * multi-staff part, say); each states only what changed, so its fields merge onto the ones before it.
         */
        private Attributes currentAttributes;
        private Fraction position = Fraction.ZERO;

        MeasureParse(int number, int[] divisions, Map<Integer, Clef> clefsByStaff, String[] openEnding) {
            this.measure = Measure.builder(number);
            this.divisions = divisions;
            this.clefsByStaff = clefsByStaff;
            this.openEnding = openEnding;
            measure.ending(openEnding[0]);
        }

        void element(XMLStreamReader reader) throws XMLStreamException {
            switch (reader.getLocalName()) {
                case PRINT -> print(reader);
                case BARLINE -> readBarline(reader, measure, openEnding);
                case ATTRIBUTES -> attributes(reader);
                case NOTE -> note(reader);
                case BACKUP -> position = Fraction.max(Fraction.ZERO,
                        position.minus(Fraction.of(readDuration(reader, BACKUP), divisions[0])));
                case FORWARD -> position = position.plus(Fraction.of(readDuration(reader, FORWARD), divisions[0]));
                case DIRECTION -> direction(reader);
                case HARMONY -> harmony(reader);
                default -> { /* other children ignored */ }
            }
        }

        Measure finish() {
            flushChord(measure, pendingChord);
            delayed.forEach(d -> measure.addElement(d.harmony()));
            return measure.build();
        }

        private void print(XMLStreamReader reader) throws XMLStreamException {
            if ("yes".equals(reader.getAttributeValue(null, "new-system"))
                    || "yes".equals(reader.getAttributeValue(null, "new-page"))) {
                measure.preferSystemBreak(true);
            }
            skipElement(reader);
        }

        private void attributes(XMLStreamReader reader) throws XMLStreamException {
            Attributes attributes = readAttributes(reader, divisions, currentAttributes, clefsByStaff);
            if (!attributes.isEmpty()) {
                currentAttributes = attributes;
                measure.attributes(attributes);
            }
        }

        private void note(XMLStreamReader reader) throws XMLStreamException {
            ParsedNote parsed = readNote(reader, divisions[0], pendingGrace);
            if (parsed.grace) {
                if (!parsed.rest && !parsed.chord) {
                    pendingGrace.add(parsed.note.pitch());
                }
                return;
            }
            if (!parsed.rest) {
                pendingGrace.clear();
            }
            if (parsed.chord && !pendingChord.isEmpty()) {
                pendingChord.add(parsed.note);
                return;
            }
            flushChord(measure, pendingChord);
            MusicElement element = parsed.rest ? parsed.restElement : parsed.note;
            MeasureTiming.VoiceKey key = MeasureTiming.voiceKey(element);
            Fraction voiceEnd = voiceEnds.getOrDefault(key, Fraction.ZERO);
            if (voiceEnd.compareTo(position) < 0) {
                measure.addElement(spacerRest(position.minus(voiceEnd), key));
            }
            releaseHarmonies(measure, delayed, position);
            if (parsed.rest) {
                addRest(measure, parsed.restElement, position, delayed, divisions[0]);
            } else {
                pendingChord.add(parsed.note);
            }
            position = position.plus(element.duration().quarters());
            voiceEnds.put(key, Fraction.max(voiceEnd, position));
        }

        private void direction(XMLStreamReader reader) throws XMLStreamException {
            Direction direction = readDirection(reader);
            if (direction != null) {
                flushChord(measure, pendingChord);
                measure.addElement(direction);
            }
        }

        private void harmony(XMLStreamReader reader) throws XMLStreamException {
            int[] offset = {0};
            Harmony harmony = readHarmony(reader, offset);
            if (harmony == null) {
                return;
            }
            flushChord(measure, pendingChord);
            if (offset[0] > 0) {
                delayed.add(new OffsetHarmony(harmony, position.plus(Fraction.of(offset[0], divisions[0]))));
            } else {
                measure.addElement(harmony);
            }
        }

        /**
         * Applies one {@code <barline>} (style, repeat and volta ending) to the
         * measure; consumes the element. A barline without a location is the one
         * closing the measure.
         */
        private void readBarline(XMLStreamReader reader, Measure.Builder measure, String[] openEnding)
                throws XMLStreamException {
            boolean left = "left".equals(reader.getAttributeValue(null, LOCATION));
            String style = "";
            String repeat = "";
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (reader.getLocalName()) {
                        case BAR_STYLE -> style = readText(reader).trim();
                        case "repeat" -> {
                            repeat = Objects.toString(reader.getAttributeValue(null, DIRECTION), "");
                            skipElement(reader);
                        }
                        case "ending" -> {
                            if (START.equals(reader.getAttributeValue(null, TYPE))) {
                                openEnding[0] = reader.getAttributeValue(null, NUMBER);
                                measure.ending(openEnding[0]);
                            } else {
                                openEnding[0] = null; // "stop" or "discontinue": this measure is the last
                            }
                            skipElement(reader);
                        }
                        default -> skipElement(reader);
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && BARLINE.equals(reader.getLocalName())) {
                    break;
                }
            }
            applyBarline(measure, left, style, repeat);
        }

        /**
         * The {@code <duration>} of a {@code <backup>} or {@code <forward>}
         * element, in divisions; consumes the element.
         */
        private int readDuration(XMLStreamReader reader, String elementName) throws XMLStreamException {
            int duration = 0;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (DURATION.equals(reader.getLocalName())) {
                        duration = parseIntOr(readText(reader), 0);
                    } else {
                        skipElement(reader);
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && elementName.equals(reader.getLocalName())) {
                    break;
                }
            }
            return Math.max(duration, 0);
        }

        private void flushChord(Measure.Builder measure, List<Note> pendingChord) {
            if (pendingChord.isEmpty()) {
                return;
            }
            if (pendingChord.size() == 1) {
                measure.addElement(pendingChord.get(0));
            } else {
                measure.addElement(new Chord(new ArrayList<>(pendingChord)));
            }
            pendingChord.clear();
        }

        /**
         * Reads one {@code <attributes>} block, merging it onto whatever this
         * measure's previous {@code <attributes>} block(s) already established
         * (see the comment in {@link #readMeasure}). A field this block doesn't
         * mention falls back to {@code previousInMeasure}'s value instead of
         * coming out empty; {@code clefsByStaff} is shared across every
         * {@code <attributes>} block in the measure so a partial clef change
         * (naming only one {@code number}) updates just that staff's entry
         * while every other staff's clef is carried forward unchanged.
         */
        private Attributes readAttributes(XMLStreamReader reader, int[] divisions,
                                           Attributes previousInMeasure, Map<Integer, Clef> clefsByStaff)
                throws XMLStreamException {
            AttributesParse parse = new AttributesParse(divisions, clefsByStaff);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    parse.element(reader);
                } else if (event == XMLStreamConstants.END_ELEMENT && ATTRIBUTES.equals(reader.getLocalName())) {
                    break;
                }
            }
            return parse.build(previousInMeasure);
        }

        /**
         * Parse a MusicXML {@code <direction>} block. Returns {@code null} when
         * the block contains no recognised {@code <direction-type>} child
         * (segno/coda, octave shifts — still deferred). The
         * {@code placement} attribute drives {@link Placement}; when a
         * {@code <direction>} carries multiple {@code <direction-type>} children
         * only the first recognised one wins.
         */
        private Direction readDirection(XMLStreamReader reader) throws XMLStreamException {
            Placement placement = Placement.fromXml(reader.getAttributeValue(null, PLACEMENT));
            DirectionType type = null;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (DIRECTION_TYPE.equals(reader.getLocalName())) {
                        DirectionType parsed = readDirectionType(reader);
                        if (type == null && parsed != null) {
                            type = parsed;
                        }
                    } else {
                        // <sound>, <offset>, <staff>, <voice>, ... — skip for MVP.
                        skipElement(reader);
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && DIRECTION.equals(reader.getLocalName())) {
                    break;
                }
            }
            if (type == null) {
                return null;
            }
            return new Direction(type, placement);
        }

        /**
         * Parse a MusicXML {@code <harmony>} block into a {@link Harmony}
         * element. Returns {@code null} when the block contains no usable data
         * (missing root and kind). Unsupported children ({@code <degree>},
         * {@code <function>}, {@code <frame>}) are skipped for MVP.
         */
        private Harmony readHarmony(XMLStreamReader reader, int[] offset) throws XMLStreamException {
            Harmony.Root[] root = new Harmony.Root[1];
            Harmony.Bass[] bass = new Harmony.Bass[1];
            HarmonyKind[] kind = new HarmonyKind[1];
            String[] textOverride = new String[1];
            eachChild(reader, HARMONY, name -> {
                switch (name) {
                    case ROOT -> root[0] = readRoot(reader);
                    case KIND -> {
                        String attr = reader.getAttributeValue(null, TEXT);
                        kind[0] = HarmonyKind.fromXml(readText(reader));
                        if (attr != null && !attr.isBlank()) {
                            textOverride[0] = attr;
                        }
                    }
                    case BASS -> bass[0] = readBass(reader);
                    case "offset" -> offset[0] = parseIntOr(readText(reader), 0);
                    default -> skipElement(reader);
                }
            });
            if (root[0] == null && kind[0] == null) {
                return null;
            }
            // MusicXML requires a root; if the source omitted it, the kind is kept on a synthetic C root.
            return new Harmony(root[0] != null ? root[0] : new Harmony.Root(Step.C, 0),
                    kind[0] != null ? kind[0] : HarmonyKind.OTHER,
                    Optional.ofNullable(bass[0]),
                    Optional.ofNullable(textOverride[0]));
        }

        private ParsedNote readNote(XMLStreamReader reader, int divisions, List<Pitch> graceNotes)
                throws XMLStreamException {
            NoteParse parse = new NoteParse(!"no".equals(reader.getAttributeValue(null, PRINT_OBJECT)));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    parse.element(reader);
                } else if (event == XMLStreamConstants.END_ELEMENT && NOTE.equals(reader.getLocalName())) {
                    break;
                }
            }
            return parse.build(divisions, graceNotes);
        }
    }

    /** A chord symbol waiting for the point in the bar its {@code <offset>} puts it at (in quarters). */
    private record OffsetHarmony(Harmony harmony, Fraction at) {
    }

    /** Adds the delayed chord symbols whose time has come, just before an element starting at {@code position}. */
    private static void releaseHarmonies(Measure.Builder measure, List<OffsetHarmony> delayed, Fraction position) {
        delayed.removeIf(d -> {
            if (d.at().compareTo(position) <= 0) {
                measure.addElement(d.harmony());
                return true;
            }
            return false;
        });
    }

    /**
     * Adds a rest; when a delayed chord symbol falls inside it the rest is cut in two there, so the symbol
     * lands on its beat instead of after the rest.
     */
    private static void addRest(Measure.Builder measure, Rest rest, Fraction start, List<OffsetHarmony> delayed,
                                int divisions) {
        Fraction end = start.plus(rest.duration().quarters());
        Fraction cut = null;
        for (OffsetHarmony d : delayed) {
            if (d.at().compareTo(start) > 0 && d.at().compareTo(end) < 0
                    && (cut == null || d.at().compareTo(cut) < 0)) {
                cut = d.at();
            }
        }
        if (cut == null || !rest.tuplets().isEmpty() || rest.timeModification().isPresent()) {
            measure.addElement(rest);
            return;
        }
        Fraction at = start;
        for (Fraction until : new Fraction[] {cut, end}) {
            for (Rest piece : restPieces(rest, until.minus(at), divisions)) {
                measure.addElement(piece);
            }
            at = until;
            releaseHarmonies(measure, delayed, at);
        }
    }

    /** Rests of plain note values (largest first) filling {@code length} quarters, like {@code template}. */
    private static List<Rest> restPieces(Rest template, Fraction length, int divisions) {
        List<Rest> pieces = new ArrayList<>();
        Fraction left = length;
        NoteType[] types = {NoteType.WHOLE, NoteType.HALF, NoteType.QUARTER, NoteType.EIGHTH,
                NoteType.SIXTEENTH, NoteType.THIRTY_SECOND};
        Fraction[] sizes = {Fraction.of(4), Fraction.of(2), Fraction.of(1), Fraction.of(1, 2), Fraction.of(1, 4),
                Fraction.of(1, 8)};
        while (left.isPositive()) {
            int chosen = -1;
            for (int i = 0; i < types.length && chosen < 0; i++) {
                if (sizes[i].compareTo(left) <= 0) {
                    chosen = i;
                }
            }
            if (chosen < 0) {
                break;
            }
            pieces.add(Rest.builder()
                    .duration(new Duration((int) sizes[chosen].times(divisions).round(), divisions))
                    .type(types[chosen])
                    .staff(template.staff())
                    .voice(template.voice())
                    .visible(template.visible())
                    .build());
            left = left.minus(sizes[chosen]);
        }
        return pieces;
    }

    /** The bar line at the left or right of a measure from its style and repeat direction. */
    private static void applyBarline(Measure.Builder measure, boolean left, String style, String repeat) {
        if (left) {
            if (FORWARD.equals(repeat)) {
                measure.leadingBarline(new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.FORWARD));
            } else if (HEAVY_LIGHT.equals(style)) {
                measure.leadingBarline(new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.NONE));
            }
        } else if ("backward".equals(repeat)) {
            measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.BACKWARD));
        } else {
            switch (style) {
                case "light-light" -> measure.barline(new Barline(Barline.Style.DOUBLE, Barline.Repeat.NONE));
                case LIGHT_HEAVY -> measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.NONE));
                case HEAVY_LIGHT -> measure.barline(new Barline(Barline.Style.HEAVY_LIGHT, Barline.Repeat.NONE));
                default -> { /* plain single line */ }
            }
        }
    }

    /**
     * An invisible rest filling a gap of {@code length} quarter notes in the
     * given voice.
     */
    private static Rest spacerRest(Fraction length, MeasureTiming.VoiceKey key) {
        return Rest.builder()
                .duration(new Duration(Math.toIntExact(length.numerator()), Math.toIntExact(length.denominator())))
                .staff(key.staff())
                .voice(key.voice())
                .visible(false)
                .build();
    }

    /** What an {@code <attributes>} block states; what it leaves out is taken from the one before it. */
    private final class AttributesParse {
        private final int[] divisions;
        private final Map<Integer, Clef> clefsByStaff;
        private Integer divisionsValue;
        private Integer stavesValue;
        private Integer beats;
        private Integer beatType;
        private Integer fifths;
        private TimeSignature.Symbol timeSymbol = TimeSignature.Symbol.NUMBERS;
        /** A {@code <clef>} without a number is the first staff's; several unnumbered ones count upwards. */
        private int nextClefNumber = 1;

        AttributesParse(int[] divisions, Map<Integer, Clef> clefsByStaff) {
            this.divisions = divisions;
            this.clefsByStaff = clefsByStaff;
        }

        void element(XMLStreamReader reader) throws XMLStreamException {
            switch (reader.getLocalName()) {
                case "divisions" -> {
                    divisionsValue = parseIntOr(readText(reader), 1);
                    divisions[0] = divisionsValue;
                }
                case "fifths" -> fifths = parseIntOr(readText(reader), 0);
                case TIME -> timeSymbol = timeSymbolOf(reader.getAttributeValue(null, "symbol"));
                case "beats" -> beats = parseIntOr(readText(reader), 4);
                case "beat-type" -> beatType = parseIntOr(readText(reader), 4);
                case "staves" -> stavesValue = parseIntOr(readText(reader), 1);
                case CLEF -> {
                    int staffNumber = parseIntOr(reader.getAttributeValue(null, NUMBER), nextClefNumber);
                    Clef clef = readClef(reader);
                    if (clef != null) {
                        clefsByStaff.put(staffNumber, clef);
                        nextClefNumber = staffNumber + 1;
                    }
                }
                default -> { /* ignore */ }
            }
        }

        Attributes build(Attributes previous) {
            Attributes.Builder builder = Attributes.builder();
            builder.divisions(orPrevious(divisionsValue, previous, Attributes::divisions));
            builder.staves(orPrevious(stavesValue, previous, Attributes::staves));
            if (!clefsByStaff.isEmpty()) {
                builder.clefs(List.copyOf(clefsByStaff.values()));
            }
            builder.keySignature(fifths != null ? new KeySignature(fifths)
                    : orPrevious(null, previous, Attributes::keySignature));
            builder.timeSignature(beats != null && beatType != null ? new TimeSignature(beats, beatType, timeSymbol)
                    : orPrevious(null, previous, Attributes::timeSignature));
            return builder.build();
        }

        private Clef readClef(XMLStreamReader reader) throws XMLStreamException {
            ClefSign clefSign = null;
            Integer clefLine = null;
            int octaveChange = 0;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (reader.getLocalName()) {
                        case SIGN -> clefSign = ClefSign.fromXml(readText(reader));
                        case LINE -> clefLine = parseIntOr(readText(reader), 2);
                        case "clef-octave-change" -> octaveChange = parseIntOr(readText(reader), 0);
                        default -> { /* ignore */ }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && CLEF.equals(reader.getLocalName())) {
                    break;
                }
            }
            if (clefSign == null) {
                return null;
            }
            int defaultLine = switch (clefSign) {
                case F -> 4;
                case C -> 3;
                case G -> 2;
                default -> 2;
            };
            return new Clef(clefSign, clefLine != null ? clefLine : defaultLine, octaveChange);
        }
    }

    private static TimeSignature.Symbol timeSymbolOf(String symbol) {
        if ("common".equals(symbol)) {
            return TimeSignature.Symbol.COMMON;
        }
        return "cut".equals(symbol) ? TimeSignature.Symbol.CUT : TimeSignature.Symbol.NUMBERS;
    }

    /** The value, or when there is none the one the previous attributes block had, if any. */
    private static <T> T orPrevious(T value, Attributes previous, Function<Attributes, Optional<T>> getter) {
        if (value != null || previous == null) {
            return value;
        }
        return getter.apply(previous).orElse(null);
    }

    /** The {@code <words>} of a direction-type, which may come in several pieces. */
    private static final class Words {
        private StringBuilder text;
        private boolean italic;
        private boolean bold;

        void add(String fontStyle, String fontWeight, String chunk) {
            italic |= "italic".equalsIgnoreCase(fontStyle);
            bold |= "bold".equalsIgnoreCase(fontWeight);
            if (chunk == null) {
                return;
            }
            if (text == null) {
                text = new StringBuilder();
            } else if (!text.isEmpty() && !chunk.isEmpty()) {
                text.append(' ');
            }
            text.append(chunk);
        }

        DirectionType toDirectionType() {
            return text == null || text.isEmpty() ? null : new DirectionType.Words(text.toString(), italic, bold);
        }
    }

    /** The first recognised direction of a {@code <direction-type>}; words count only when it has nothing else. */
    private DirectionType readDirectionType(XMLStreamReader reader) throws XMLStreamException {
        DirectionType result = null;
        Words words = new Words();
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                DirectionType parsed = switch (reader.getLocalName()) {
                    case "words" -> {
                        words.add(reader.getAttributeValue(null, "font-style"),
                                reader.getAttributeValue(null, "font-weight"), readText(reader));
                        yield null;
                    }
                    case METRONOME -> readMetronome(reader);
                    case DYNAMICS -> readDynamics(reader);
                    case "rehearsal" -> rehearsal(readText(reader));
                    case "wedge" -> readWedge(reader);
                    default -> {
                        skipElement(reader);
                        yield null;
                    }
                };
                result = result == null ? parsed : result;
            } else if (event == XMLStreamConstants.END_ELEMENT
                    && DIRECTION_TYPE.equals(reader.getLocalName())) {
                break;
            }
        }
        return result != null ? result : words.toDirectionType();
    }

    private static DirectionType rehearsal(String label) {
        return label == null || label.isEmpty() ? null : new DirectionType.Rehearsal(label);
    }

    private DirectionType readWedge(XMLStreamReader reader) {
        String type = reader.getAttributeValue(null, TYPE);
        int number = parseIntOr(reader.getAttributeValue(null, NUMBER), 1);
        DirectionType.WedgeType wedgeType = switch (type == null ? "" : type) {
            case "crescendo" -> DirectionType.WedgeType.CRESCENDO;
            case "diminuendo" -> DirectionType.WedgeType.DIMINUENDO;
            case STOP -> DirectionType.WedgeType.STOP;
            default -> null;
        };
        return wedgeType == null ? null : new DirectionType.Wedge(wedgeType, number);
    }

    private DirectionType readMetronome(XMLStreamReader reader) throws XMLStreamException {
        NoteType beatUnit = null;
        boolean dotted = false;
        Integer perMinute = null;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (reader.getLocalName()) {
                    case "beat-unit" -> {
                        try {
                            beatUnit = NoteType.fromXml(readText(reader));
                        } catch (IllegalArgumentException e) {
                            beatUnit = null;
                        }
                    }
                    case "beat-unit-dot" -> {
                        dotted = true;
                        skipElement(reader);
                    }
                    case "per-minute" -> perMinute = parseIntOr(readText(reader), 0);
                    default -> skipElement(reader);
                }
            } else if (event == XMLStreamConstants.END_ELEMENT
                    && METRONOME.equals(reader.getLocalName())) {
                break;
            }
        }
        if (beatUnit == null || perMinute == null || perMinute <= 0) {
            return null;
        }
        return new DirectionType.Metronome(beatUnit, dotted, perMinute);
    }

    private DirectionType readDynamics(XMLStreamReader reader) throws XMLStreamException {
        DynamicMark mark = null;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                if (mark == null) {
                    DynamicMark candidate = DynamicMark.fromXml(reader.getLocalName());
                    if (candidate != null) {
                        mark = candidate;
                    }
                }
                skipElement(reader);
            } else if (event == XMLStreamConstants.END_ELEMENT
                    && DYNAMICS.equals(reader.getLocalName())) {
                break;
            }
        }
        if (mark == null) {
            return null;
        }
        return new DirectionType.Dynamic(mark);
    }

    /**
     * Parse the {@code <root>} child of a {@code <harmony>} element.
     * {@code <root-step>} is mandatory; {@code <root-alter>} defaults to 0.
     */
    private Harmony.Root readRoot(XMLStreamReader reader) throws XMLStreamException {
        StepAlter pitch = readStepAlter(reader, ROOT);
        return pitch == null ? null : new Harmony.Root(pitch.step(), pitch.alter());
    }

    /**
     * Parse the {@code <bass>} child of a {@code <harmony>} element.
     * {@code <bass-step>} is mandatory; {@code <bass-alter>} defaults to 0.
     */
    private Harmony.Bass readBass(XMLStreamReader reader) throws XMLStreamException {
        StepAlter pitch = readStepAlter(reader, BASS);
        return pitch == null ? null : new Harmony.Bass(pitch.step(), pitch.alter());
    }

    private record StepAlter(Step step, int alter) {
    }

    /** The {@code <X-step>} and {@code <X-alter>} of an element named {@code name}; null without a valid step. */
    private StepAlter readStepAlter(XMLStreamReader reader, String name) throws XMLStreamException {
        Step[] step = new Step[1];
        int[] alter = {0};
        eachChild(reader, name, element -> {
            if (element.equals(name + "-step")) {
                step[0] = stepOf(readText(reader));
            } else if (element.equals(name + "-alter")) {
                alter[0] = parseIntOr(readText(reader), 0);
            } else {
                skipElement(reader);
            }
        });
        return step[0] == null ? null : new StepAlter(step[0], alter[0]);
    }

    /** The step named by the text, or null when it is empty or not a step. */
    private static Step stepOf(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return Step.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final Map<String, Articulation> ARTICULATION_ELEMENTS = Map.of(
            "staccato", Articulation.STACCATO,
            "accent", Articulation.ACCENT,
            "staccatissimo", Articulation.STACCATISSIMO,
            "strong-accent", Articulation.MARCATO,
            "tenuto", Articulation.TENUTO,
            "fermata", Articulation.FERMATA,
            "down-bow", Articulation.DOWN_BOW,
            "up-bow", Articulation.UP_BOW,
            "turn", Articulation.ROLL);

    /** What a {@code <note>} says, collected element by element, and the model note or rest made from it. */
    private final class NoteParse {
        private final boolean printed;
        private boolean grace;
        private boolean rest;
        private boolean chord;
        private Step step;
        private int octave = 4;
        private int alter;
        private int duration;
        private NoteType type;
        private int dots;
        private boolean tieStart;
        private boolean tieStop;
        private Accidental accidental;
        private int staff = 1;
        private int voice = 1;
        private Boolean stemUp;
        private int actualNotes;
        private int normalNotes;
        private final List<Beam> beams = new ArrayList<>();
        private final List<Lyric> lyrics = new ArrayList<>();
        private final List<Articulation> articulations = new ArrayList<>();
        private final List<Slur> slurs = new ArrayList<>();
        private final List<Tuplet> tuplets = new ArrayList<>();

        NoteParse(boolean printed) {
            this.printed = printed;
        }

        void element(XMLStreamReader reader) throws XMLStreamException {
            String name = reader.getLocalName();
            Articulation articulation = ARTICULATION_ELEMENTS.get(name);
            if (articulation != null) {
                articulations.add(articulation);
                return;
            }
            switch (name) {
                case "chord" -> chord = true;
                case "grace" -> grace = true;
                case "rest" -> rest = true;
                case STEP -> step = Step.valueOf(readText(reader).trim().toUpperCase());
                case OCTAVE -> octave = parseIntOr(readText(reader), 4);
                case ALTER -> alter = parseIntOr(readText(reader), 0);
                case DURATION -> duration = parseIntOr(readText(reader), 0);
                case TYPE -> type = NoteType.fromXml(readText(reader).trim());
                case "dot" -> dots++;
                case "staff" -> staff = parseIntOr(readText(reader), 1);
                case "voice" -> voice = Math.max(1, parseIntOr(readText(reader), 1));
                case "accidental" -> accidental = parseAccidental(readText(reader));
                case "beam" -> beams.add(new Beam(parseIntOr(reader.getAttributeValue(null, NUMBER), 1),
                        Beam.State.fromXml(readText(reader))));
                case LYRIC -> addIfPresent(lyrics, readLyric(reader));
                case "tie" -> tie(reader.getAttributeValue(null, TYPE));
                case "stem" -> stemUp = stemDirection(readText(reader));
                case "slur" -> slur(reader);
                case TUPLET -> addIfPresent(tuplets, readTuplet(reader));
                case "actual-notes" -> actualNotes = parseIntOr(readText(reader), 0);
                case "normal-notes" -> normalNotes = parseIntOr(readText(reader), 0);
                default -> { /* ignore */ }
            }
        }

        private <T> void addIfPresent(List<T> list, T value) {
            if (value != null) {
                list.add(value);
            }
        }

        private void tie(String tieType) {
            tieStart |= START.equals(tieType);
            tieStop |= STOP.equals(tieType);
        }

        private Boolean stemDirection(String value) {
            if ("up".equalsIgnoreCase(value)) {
                return Boolean.TRUE;
            }
            return "down".equalsIgnoreCase(value) ? Boolean.FALSE : stemUp;
        }

        private void slur(XMLStreamReader reader) {
            int number = parseIntOr(reader.getAttributeValue(null, NUMBER), 1);
            Placement placement = Placement.fromXml(reader.getAttributeValue(null, PLACEMENT));
            String slurType = reader.getAttributeValue(null, TYPE);
            if (START.equals(slurType)) {
                slurs.add(new Slur(number, Slur.Type.START, placement));
            } else if (STOP.equals(slurType)) {
                slurs.add(new Slur(number, Slur.Type.STOP, placement));
            }
        }

        ParsedNote build(int divisions, List<Pitch> graceNotes) {
            TimeModification timeModification = actualNotes > 0 && normalNotes > 0
                    ? new TimeModification(actualNotes, normalNotes) : null;
            Duration dur = new Duration(Math.max(duration, 0), divisions);
            return rest ? buildRest(dur, timeModification) : buildNote(dur, timeModification, graceNotes);
        }

        private ParsedNote buildRest(Duration dur, TimeModification timeModification) {
            Rest.Builder rb = Rest.builder().duration(dur).dots(dots).tuplets(tuplets).staff(staff)
                    .voice(voice).visible(printed);
            if (type != null) {
                rb.type(type);
            }
            if (timeModification != null) {
                rb.timeModification(timeModification);
            }
            return ParsedNote.rest(rb.build(), grace);
        }

        private ParsedNote buildNote(Duration dur, TimeModification timeModification, List<Pitch> graceNotes) {
            Note.Builder nb = Note.builder()
                    .pitch(new Pitch(step != null ? step : Step.C, octave, alter))
                    .duration(dur)
                    .dots(dots)
                    .tieStart(tieStart)
                    .tieStop(tieStop)
                    .staff(staff)
                    .voice(voice)
                    .beams(beams)
                    .lyrics(lyrics)
                    .articulations(articulations)
                    .slurs(slurs)
                    .tuplets(tuplets)
                    .stemUp(stemUp);
            if (!grace && !chord) {
                nb.graceNotes(graceNotes);
            }
            if (accidental != null) {
                nb.displayedAccidental(accidental);
            }
            if (type != null) {
                nb.type(type);
            }
            if (timeModification != null) {
                nb.timeModification(timeModification);
            }
            return ParsedNote.note(nb.build(), chord, grace);
        }

        /**
         * A {@code <tuplet>} element with its optional {@code <tuplet-actual>} and {@code <tuplet-normal>} counts;
         * {@code null} for an unknown type.
         */
        private Tuplet readTuplet(XMLStreamReader reader) throws XMLStreamException {
            int number = parseIntOr(reader.getAttributeValue(null, NUMBER), 1);
            String type = reader.getAttributeValue(null, TYPE);
            boolean bracket = !"no".equals(reader.getAttributeValue(null, "bracket"));
            Placement placement = Placement.fromXml(reader.getAttributeValue(null, PLACEMENT));
            int actual = 0;
            int normal = 0;
            boolean inActual = false;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (reader.getLocalName()) {
                        case "tuplet-actual" -> inActual = true;
                        case "tuplet-normal" -> inActual = false;
                        case "tuplet-number" -> {
                            int count = parseIntOr(readText(reader), 0);
                            if (inActual) {
                                actual = count;
                            } else {
                                normal = count;
                            }
                        }
                        default -> { /* note types and dots of the portions are not kept */ }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && TUPLET.equals(reader.getLocalName())) {
                    break;
                }
            }
            if (START.equals(type)) {
                return new Tuplet(number, Tuplet.Type.START, bracket, actual, normal, placement);
            }
            return STOP.equals(type) ? new Tuplet(number, Tuplet.Type.STOP, bracket) : null;
        }

        /**
         * Parse a {@code <lyric>} element. Returns {@code null} when the
         * accumulated text is blank so the caller can drop the placeholder
         * entry.
         */
        private Lyric readLyric(XMLStreamReader reader) throws XMLStreamException {
            int verse = Math.max(1, parseIntOr(reader.getAttributeValue(null, NUMBER), 1));
            Syllabic[] syllabic = {Syllabic.SINGLE};
            StringBuilder text = new StringBuilder();
            eachChild(reader, LYRIC, name -> {
                if (name.equals("syllabic")) {
                    syllabic[0] = Syllabic.fromXml(readText(reader));
                } else if (name.equals(TEXT)) {
                    appendLyricChunk(text, readText(reader));
                } else {
                    skipElement(reader);
                }
            });
            String result = text.toString().trim();
            return result.isEmpty() ? null : new Lyric(result, syllabic[0], verse);
        }
    }

    /** Joins the pieces of a syllable ({@code <text>} elements), a space apart. */
    private static void appendLyricChunk(StringBuilder text, String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            if (!text.isEmpty()) {
                text.append(' ');
            }
            text.append(chunk);
        }
    }

    private static Accidental parseAccidental(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "sharp" -> Accidental.SHARP;
            case "flat" -> Accidental.FLAT;
            case "natural" -> Accidental.NATURAL;
            case "double-sharp", "sharp-sharp" -> Accidental.DOUBLE_SHARP;
            case "flat-flat", "double-flat" -> Accidental.DOUBLE_FLAT;
            default -> null;
        };
    }

    private String readText(XMLStreamReader reader) throws XMLStreamException {
        StringBuilder sb = new StringBuilder();
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                sb.append(reader.getText());
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
        }
        return sb.toString().trim();
    }

    private static int parseIntOr(String value, int fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private record ParsedNote(Note note, boolean chord, boolean rest, Rest restElement, boolean grace) {
        static ParsedNote note(Note note, boolean chord, boolean grace) {
            return new ParsedNote(note, chord, false, null, grace);
        }

        static ParsedNote rest(Rest rest, boolean grace) {
            return new ParsedNote(null, false, true, rest, grace);
        }
    }
}
