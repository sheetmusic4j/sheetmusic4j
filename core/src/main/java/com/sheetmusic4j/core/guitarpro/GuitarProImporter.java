package com.sheetmusic4j.core.guitarpro;

import com.sheetmusic4j.core.model.Step;
import com.sheetmusic4j.core.model.TabPosition;
import com.sheetmusic4j.core.model.HarmonyKind;
import com.sheetmusic4j.core.model.Harmony;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.Optional;
import java.util.Arrays;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Direction;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.sheetmusic4j.core.internal.BoundedRead;
import com.sheetmusic4j.core.internal.InMemoryZip;
import com.sheetmusic4j.core.io.ScoreReader;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;
import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Pitch;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.TimeSignature;

/**
 * Imports a Guitar Pro 8 file ({@code .gp}) into a {@link Score}.
 *
 * <p>A {@code .gp} file is a plain ZIP archive whose main payload is a
 * {@code score.gpif} document &mdash; the GPIF XML format shared by Guitar Pro 7
 * and 8. This importer reads it with the JDK only (no third-party
 * dependency): {@link ZipFile} to extract the GPIF entry and DOM to
 * parse it. Older Guitar Pro formats ({@code .gp3}/{@code .gp4}/{@code .gp5}
 * binary, {@code .gpx}) are intentionally not supported.
 *
 * <p>The mapping mirrors {@link com.sheetmusic4j.core.midi.MidiImporter}:
 * <ul>
 *   <li>Each GPIF {@code Track} &rarr; one {@link Part} ({@code P1},
 *       {@code P2}, &hellip;). All of a track's staves are imported into the
 *       same part with full multi-staff (grand-staff) support: notes/rests are
 *       tagged with a 1-based staff index and the first measure emits
 *       {@link Attributes#staves()} plus one clef per staff.</li>
 *   <li>Each {@code MasterBar} &rarr; one {@link Measure}.</li>
 *   <li>Durations use {@value #TICKS_PER_QUARTER} divisions per quarter note,
 *       derived from each beat's GPIF rhythm (note value + augmentation dots +
 *       tuplet).</li>
 *   <li>Pitches are resolved from the tablature: string tuning + fret + capo,
 *       then spelled with {@link Pitch#fromMidiNumber(int, KeySignature)}.
 *       Standard-notation pitch only &mdash; the fret/string tablature itself
 *       is not preserved.</li>
 * </ul>
 *
 * <p>GuitarPro bars can carry several concurrent voices per staff (up to four).
 * Each present voice is imported with its 1-based slot number as the
 * element's {@link Note#voice() voice}, one after the other within the
 * measure; voices that are present always span the whole bar.
 *
 * <p>GPIF stores no explicit beam grouping (Guitar Pro beams automatically by
 * beat), so beams are reconstructed here: consecutive beamable beats (eighth or
 * shorter, uninterrupted by a rest or longer note) are grouped within each beat
 * of the measure's time signature and tagged with {@link Beam} entries so the
 * engraver draws beams rather than individual flags.
 *
 * <p>Loading is one-directional: there is no GuitarPro export.
 */
public final class GuitarProImporter implements ScoreReader {
    private static final String PROPERTIES = "Properties";

    private static final Logger logger = LoggerFactory.getLogger(GuitarProImporter.class);

    /** Divisions (ticks) per quarter note used for imported durations. */
    private static final int TICKS_PER_QUARTER = 960;

    /** Root, accidental, quality and optional bass note of a chord name. */
    private static final Pattern CHORD_NAME = Pattern.compile("([A-G])([#b]?)([^/]*)(?:/([A-G])([#b]?))?");

    /**
     * Read and import a Guitar Pro 8 ({@code .gp}) file.
     *
     * @param path the file to read
     * @return the imported score
     * @throws GuitarProException when the file cannot be read or parsed
     */
    public Score fromGuitarPro(Path path) {
        try {
            return fromGpif(parseXml(extractGpif(path)));
        } catch (IOException e) {
            logger.error("Could not read GuitarPro file: {}", path, e);
            throw new GuitarProException("Could not read GuitarPro file: " + path, e);
        }
    }

    /**
     * Read and import a Guitar Pro 8 ({@code .gp}) stream.
     *
     * @param in the stream to read (fully consumed)
     * @return the imported score
     * @throws GuitarProException when the stream cannot be read or parsed
     */
    public Score fromGuitarPro(InputStream in) {
        try {
            byte[] archive = BoundedRead.readAtMost(in, BoundedRead.MAX_TOTAL_BYTES, "Guitar Pro stream");
            return fromGpif(parseXml(extractGpif(archive)));
        } catch (IOException e) {
            logger.error("Could not read GuitarPro stream", e);
            throw new GuitarProException("Could not read GuitarPro stream", e);
        }
    }

    @Override
    public Score read(Path path) {
        return fromGuitarPro(path);
    }

    @Override
    public Score read(InputStream in) {
        return fromGuitarPro(in);
    }

    // ------------------------------------------------------------------
    // Container + XML plumbing
    // ------------------------------------------------------------------

    private byte[] extractGpif(Path path) throws IOException {
        // Guitar Pro .gp is a standard ZIP. Use ZipFile (central-directory
        // based) rather than ZipInputStream: the streaming reader validates
        // local-header sizes and fails on GP's data-descriptor entries with
        // "invalid entry size".
        try (ZipFile zip = new ZipFile(path.toFile())) {
            ZipEntry entry = findGpifEntry(zip);
            if (entry == null) {
                throw new GuitarProException("Not a Guitar Pro 8 (.gp) file: no score.gpif entry found");
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return BoundedRead.readAtMost(in, BoundedRead.MAX_ENTRY_BYTES, entry.getName());
            }
        }
    }

    /** The score of a Guitar Pro archive held in memory (no temporary file is written). */
    private byte[] extractGpif(byte[] archive) throws IOException {
        InMemoryZip zip = new InMemoryZip(archive);
        InMemoryZip.Entry chosen = null;
        for (InMemoryZip.Entry entry : zip.entries()) {
            String name = entry.name().toLowerCase(Locale.ROOT);
            if (entry.isDirectory()) {
                continue;
            }
            if (name.endsWith("score.gpif")) {
                chosen = entry;
                break;
            }
            if (name.endsWith(".gpif") && chosen == null) {
                chosen = entry;
            }
        }
        if (chosen == null) {
            throw new GuitarProException("Not a Guitar Pro 8 (.gp) file: no score.gpif entry found");
        }
        return zip.read(chosen, BoundedRead.MAX_ENTRY_BYTES);
    }

    private ZipEntry findGpifEntry(ZipFile zip) {
        ZipEntry fallback = null;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith("score.gpif")) {
                return entry;
            }
            if (name.endsWith(".gpif") && fallback == null) {
                fallback = entry;
            }
        }
        return fallback;
    }

    private Element parseXml(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document document = builder.parse(new ByteArrayInputStream(xml));
            return document.getDocumentElement();
        } catch (Exception e) {
            throw new GuitarProException("Could not parse Guitar Pro GPIF XML", e);
        }
    }

    // ------------------------------------------------------------------
    // GPIF -> Score translation
    // ------------------------------------------------------------------

    /**
     * Translate a parsed GPIF document (its {@code <GPIF>} root element) into
     * the sheetmusic4j model. Exposed for unit testing of the mapping in
     * isolation.
     *
     * @param root the GPIF root element
     * @return the imported score
     */
    Score fromGpif(Element root) {
        Lookup lookup = new Lookup(
                indexById(childElements(firstChild(root, "Bars"), "Bar")),
                indexById(childElements(firstChild(root, "Voices"), "Voice")),
                indexById(childElements(firstChild(root, "Beats"), "Beat")),
                indexById(childElements(firstChild(root, "Notes"), "Note")),
                indexById(childElements(firstChild(root, "Rhythms"), "Rhythm")));
        List<Element> masterBars = childElements(firstChild(root, "MasterBars"), "MasterBar");
        List<Element> tracks = childElements(firstChild(root, "Tracks"), "Track");
        Element scoreElement = firstChild(root, "Score");
        Layout layout = new Layout(lookup, masterBars, systemStarts(scoreElement, tracks),
                tempos(firstChild(root, "MasterTrack")));

        Score.Builder score = Score.builder();
        addMetadata(score, scoreElement);
        // Each track's staves, and their offset into the flat bar list of each MasterBar.
        int barOffset = 0;
        for (int t = 0; t < tracks.size(); t++) {
            List<StaffInfo> staves = staffInfos(tracks.get(t));
            score.addPart(buildPart(t, tracks.get(t), staves, barOffset, layout));
            barOffset += staves.size();
        }
        return score.build();
    }

    /** The elements of a GPIF document by id. */
    private record Lookup(Map<Integer, Element> bars, Map<Integer, Element> voices, Map<Integer, Element> beats,
                          Map<Integer, Element> notes, Map<Integer, Element> rhythms) {
    }

    /** What the measures of every part share: the lookups, the master bars, system breaks and tempos. */
    private record Layout(Lookup lookup, List<Element> masterBars, Set<Integer> systemStarts,
                          Map<Integer, DirectionType.Metronome> tempos) {
    }

    /** What changes along the measures of one part. */
    private static final class PartState {
        final KeySignature key;
        final List<StaffInfo> staves;
        final int barOffset;
        final Map<String, String> chordNames;
        /** GP only stores a time on master bars where it changes: the last one carries forward for beaming. */
        TimeSignature time = TimeSignature.fourFour();

        PartState(KeySignature key, List<StaffInfo> staves, int barOffset, Map<String, String> chordNames) {
            this.key = key;
            this.staves = staves;
            this.barOffset = barOffset;
            this.chordNames = chordNames;
        }
    }

    private void addMetadata(Score.Builder score, Element scoreElement) {
        if (scoreElement == null) {
            return;
        }
        String title = textOf(firstChild(scoreElement, "Title"));
        if (title != null && !title.isBlank()) {
            score.workTitle(title);
        }
        score.addCreator(Creator.of("composer", textOf(firstChild(scoreElement, "Music"))));
        score.addCreator(Creator.of("lyricist", textOf(firstChild(scoreElement, "Words"))));
    }

    private Part buildPart(int t, Element track, List<StaffInfo> staves, int barOffset, Layout layout) {
        Objects.requireNonNull(track, "track");
        Part.Builder part = Part.builder("P" + (t + 1))
                .name(blankToNull(textOf(firstChild(track, "Name"))))
                .abbreviation(blankToNull(textOf(firstChild(track, "ShortName"))))
                .tabStrings(tabStrings(track, staves));
        List<Element> masterBars = layout.masterBars();
        KeySignature key = masterBars.isEmpty() ? KeySignature.cMajor() : keyFrom(masterBars.get(0));
        PartState state = new PartState(key, staves, barOffset, chordNames(track));
        for (int m = 0; m < masterBars.size(); m++) {
            part.addMeasure(buildMeasure(m, t == 0, track, state, layout));
        }
        return part.build();
    }

    private Measure buildMeasure(int m, boolean firstPart, Element track, PartState state, Layout layout) {
        List<Element> masterBars = layout.masterBars();
        Element masterBar = masterBars.get(m);
        int[] barIds = intList(textOf(firstChild(masterBar, "Bars")));
        Measure.Builder measure = Measure.builder(m + 1);
        TimeSignature explicit = explicitTime(masterBar);
        if (explicit != null) {
            state.time = explicit;
        }
        if (m == 0) {
            Attributes.Builder attributes = Attributes.builder()
                    .divisions(TICKS_PER_QUARTER)
                    .keySignature(state.key)
                    .timeSignature(state.time)
                    .staves(state.staves.size());
            for (int s = 0; s < state.staves.size(); s++) {
                attributes.addClef(clefFrom(barAt(layout.lookup().bars(), barIds, state.barOffset + s),
                        transposeOctave(track)));
            }
            measure.attributes(attributes.build());
        }
        // Tempo marks and section names are printed once, over the first part.
        if (firstPart) {
            String section = textOf(firstChild(firstChild(masterBar, "Section"), "Text"));
            if (section != null && !section.isBlank()) {
                measure.addElement(new Direction(new DirectionType.Words(section.trim(), false, true),
                        Placement.ABOVE));
            }
            if (layout.tempos().containsKey(m)) {
                measure.addElement(new Direction(layout.tempos().get(m), Placement.ABOVE));
            }
        }
        for (int s = 0; s < state.staves.size(); s++) {
            Element bar = barAt(layout.lookup().bars(), barIds, state.barOffset + s);
            if (bar != null) {
                addVoices(measure, bar, s, state, layout.lookup());
            }
        }
        measure.preferSystemBreak(layout.systemStarts().contains(m));
        applyBarlines(measure, masterBar, m == masterBars.size() - 1);
        return measure.build();
    }

    /** The voices of one staff's bar; each voice slot becomes a voice of the measure. */
    private void addVoices(Measure.Builder measure, Element bar, int staffIndex, PartState state, Lookup lookup) {
        int[] voiceIds = intList(textOf(firstChild(bar, "Voices")));
        for (int slot = 0; slot < voiceIds.length; slot++) {
            Element voice = voiceIds[slot] >= 0 ? lookup.voices().get(voiceIds[slot]) : null;
            if (voice == null) {
                continue;
            }
            List<BeatItem> items = new ArrayList<>();
            // The chord named at a beat, by the beat's position in the voice.
            Map<Integer, MusicElement> chords = new HashMap<>();
            for (int beatId : intList(textOf(firstChild(voice, "Beats")))) {
                Element beat = lookup.beats().get(beatId);
                BeatItem item = beatItem(beat, lookup.rhythms(), lookup.notes(), state.staves.get(staffIndex),
                        staffIndex + 1, state.key);
                if (item != null) {
                    String chordId = textOf(firstChild(beat, "Chord"));
                    if (chordId != null && state.chordNames.containsKey(chordId.trim())) {
                        chords.put(items.size(), chordSymbol(state.chordNames.get(chordId.trim())));
                    }
                    items.add(item);
                }
            }
            assignBeams(items, state.time);
            for (int i = 0; i < items.size(); i++) {
                if (chords.containsKey(i)) {
                    measure.addElement(chords.get(i));
                }
                measure.addElement(toElement(items.get(i), slot + 1));
            }
        }
    }

    /** The names of a track's chord diagrams by the id its beats refer to. */
    private Map<String, String> chordNames(Element track) {
        Map<String, String> names = new HashMap<>();
        NodeList properties = track.getElementsByTagName("Property");
        for (int i = 0; i < properties.getLength(); i++) {
            Element property = (Element) properties.item(i);
            Element items = "DiagramCollection".equals(property.getAttribute("name"))
                    ? firstChild(property, "Items") : null;
            if (items == null) {
                continue;
            }
            for (Element item : childElements(items, "Item")) {
                String name = item.getAttribute("name").trim();
                if (!name.isEmpty()) {
                    names.put(item.getAttribute("id"), name);
                }
            }
        }
        return names;
    }

    /**
     * A chord name such as {@code Amadd9/G#} as a chord symbol printed as written; a name that does not start
     * with a note, such as {@code (G/B)Am}, as words.
     */
    private MusicElement chordSymbol(String name) {
        Matcher matcher = CHORD_NAME.matcher(name);
        if (!matcher.matches()) {
            return new Direction(new DirectionType.Words(name, false, false), Placement.ABOVE);
        }
        String suffix = matcher.group(3);
        HarmonyKind kind = Arrays.stream(HarmonyKind.values())
                .filter(k -> k != HarmonyKind.NONE && k != HarmonyKind.OTHER && k.shortLabel().equals(suffix))
                .findFirst()
                .orElse(HarmonyKind.OTHER);
        Harmony.Bass bass = matcher.group(4) == null ? null
                : new Harmony.Bass(Step.valueOf(matcher.group(4)), alter(matcher.group(5)));
        return new Harmony(new Harmony.Root(Step.valueOf(matcher.group(1)), alter(matcher.group(2))), kind,
                Optional.ofNullable(bass), Optional.of(suffix));
    }

    private static int alter(String accidental) {
        if ("#".equals(accidental)) {
            return 1;
        }
        return "b".equals(accidental) ? -1 : 0;
    }

    /**
     * Tempo changes by bar index, from the master track's automations. A value such as {@code "76 2"} is the
     * number of beats per minute and the beat: eighth, quarter, dotted quarter, half or dotted half (1 to 5).
     */
    private Map<Integer, DirectionType.Metronome> tempos(Element masterTrack) {
        Map<Integer, DirectionType.Metronome> tempos = new HashMap<>();
        Element automations = masterTrack == null ? null : firstChild(masterTrack, "Automations");
        if (automations == null) {
            return tempos;
        }
        for (Element automation : childElements(automations, "Automation")) {
            String value = textOf(firstChild(automation, "Value"));
            Integer bar = parseIntOrNull(textOf(firstChild(automation, "Bar")));
            if (!"Tempo".equals(textOf(firstChild(automation, "Type"))) || value == null || bar == null) {
                continue;
            }
            String[] tokens = value.trim().split("\\s+");
            int beat = tokens.length > 1 ? (int) Double.parseDouble(tokens[1]) : 2;
            NoteType unit = switch (beat) {
                case 1 -> NoteType.EIGHTH;
                case 4, 5 -> NoteType.HALF;
                default -> NoteType.QUARTER;
            };
            tempos.putIfAbsent(bar, new DirectionType.Metronome(unit, beat == 3 || beat == 5,
                    (int) Math.round(Double.parseDouble(tokens[0]))));
        }
        return tempos;
    }

    /**
     * Indexes of the bars that start a system in the file's own layout: the score's {@code SystemsLayout}
     * (bars per system), or else that of the first track.
     */
    private Set<Integer> systemStarts(Element scoreElement, List<Element> tracks) {
        int[] layout = scoreElement == null
                ? new int[0]
                : intList(textOf(firstChild(scoreElement, "ScoreSystemsLayout")));
        if (layout.length == 0 && !tracks.isEmpty()) {
            layout = intList(textOf(firstChild(tracks.get(0), "SystemsLayout")));
        }
        Set<Integer> starts = new HashSet<>();
        int bar = 0;
        for (int i = 0; i + 1 < layout.length; i++) {
            bar += layout[i];
            starts.add(bar);
        }
        return starts;
    }

    /**
     * Repeat signs, alternate endings and double bars of a master bar, plus
     * the final bar line closing the piece.
     */
    private void applyBarlines(Measure.Builder measure, Element masterBar, boolean last) {
        Element repeat = firstChild(masterBar, "Repeat");
        if (repeat != null && "true".equals(repeat.getAttribute("start"))) {
            measure.leadingRepeatStart(true);
        }
        if (repeat != null && "true".equals(repeat.getAttribute("end"))) {
            measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.BACKWARD));
        } else if (last) {
            measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.NONE));
        } else if (firstChild(masterBar, "DoubleBar") != null) {
            measure.barline(new Barline(Barline.Style.DOUBLE, Barline.Repeat.NONE));
        }
        String endings = textOf(firstChild(masterBar, "AlternateEndings"));
        if (endings != null && !endings.isBlank()) {
            measure.ending(String.join(", ", endings.trim().split("\\s+")));
        }
    }

    /**
     * Resolve one GPIF beat into pitches + duration + beam level, without yet
     * committing beam entries (those are assigned once the whole staff's beat
     * sequence is known). Returns {@code null} only for a missing beat.
     */
    private BeatItem beatItem(Element beat, Map<Integer, Element> rhythms,
                              Map<Integer, Element> notesById, StaffInfo staff, int staffNumber,
                              KeySignature key) {
        if (beat == null) {
            return null;
        }
        Element rhythmRef = firstChild(beat, "Rhythm");
        Integer rhythmId = rhythmRef == null ? null : attrInt(rhythmRef, "ref");
        Element rhythm = rhythmId == null ? null : rhythms.get(rhythmId);
        Duration duration = durationFrom(rhythm);
        int beamLevels = beamLevels(rhythm);

        List<Pitch> pitches = new ArrayList<>();
        Set<Pitch> tieStarts = new HashSet<>();
        Set<Pitch> tieStops = new HashSet<>();
        Map<Pitch, TabPosition> positions = new HashMap<>();
        for (int noteId : intList(textOf(firstChild(beat, "Notes")))) {
            Element note = notesById.get(noteId);
            Integer midi = midiOf(note, staff);
            if (midi != null) {
                Pitch pitch = Pitch.fromMidiNumber(clampMidi(midi), key);
                pitches.add(pitch);
                TabPosition position = tabPosition(note, staff);
                if (position != null) {
                    positions.put(pitch, position);
                }
                // <Tie origin="true" destination="false"/>: origin starts a tie, destination ends one.
                Element tie = firstChild(note, "Tie");
                if (tie != null && "true".equals(tie.getAttribute("origin"))) {
                    tieStarts.add(pitch);
                }
                if (tie != null && "true".equals(tie.getAttribute("destination"))) {
                    tieStops.add(pitch);
                }
            }
        }
        return new BeatItem(pitches, duration, staffNumber, beamLevels, tieStarts, tieStops, positions);
    }

    /** Build the model element for a resolved beat, attaching any beams. */
    private MusicElement toElement(BeatItem item, int voice) {
        if (item.isRest()) {
            return Rest.builder().duration(item.duration).staff(item.staffNumber).voice(voice).build();
        }
        if (item.pitches.size() == 1) {
            return buildNote(item.pitches.get(0), item, voice);
        }
        List<Note> chordNotes = new ArrayList<>(item.pitches.size());
        for (Pitch pitch : item.pitches) {
            chordNotes.add(buildNote(pitch, item, voice));
        }
        return new Chord(chordNotes);
    }

    private Note buildNote(Pitch pitch, BeatItem item, int voice) {
        Note.Builder note = Note.builder()
                .pitch(pitch)
                .duration(item.duration)
                .staff(item.staffNumber)
                .voice(voice)
                .tieStart(item.tieStarts.contains(pitch))
                .tieStop(item.tieStops.contains(pitch))
                .tabPosition(item.positions.get(pitch));
        for (Beam beam : item.beams) {
            note.addBeam(beam);
        }
        return note.build();
    }

    // ------------------------------------------------------------------
    // Beaming (reconstructed: GPIF has no explicit beam grouping)
    // ------------------------------------------------------------------

    /**
     * Assign beam entries to a staff's ordered beats. Consecutive beamable
     * beats that begin within the same beat of the time signature are joined
     * into one beamed group; rests and quarter-or-longer notes break the group.
     */
    private void assignBeams(List<BeatItem> items, TimeSignature time) {
        int groupTicks = beamGroupTicks(time);
        int n = items.size();
        int[] startPos = new int[n];
        int cursor = 0;
        for (int i = 0; i < n; i++) {
            startPos[i] = cursor;
            cursor += items.get(i).duration.value();
        }
        int i = 0;
        while (i < n) {
            if (!items.get(i).beamable()) {
                i++;
                continue;
            }
            int group = startPos[i] / groupTicks;
            int j = i + 1;
            while (j < n && items.get(j).beamable() && startPos[j] / groupTicks == group) {
                j++;
            }
            if (j - i >= 2) {
                applyBeamRun(items.subList(i, j));
            }
            i = j;
        }
    }

    /**
     * Assign begin/continue/end beam states across one beamed run, per beam
     * level. A secondary beam that occurs in isolation (e.g. the sixteenth of a
     * dotted-eighth + sixteenth pair) becomes a hook pointing back toward the
     * run when it has a predecessor, otherwise forward.
     */
    private void applyBeamRun(List<BeatItem> run) {
        int maxLevel = 0;
        for (BeatItem item : run) {
            maxLevel = Math.max(maxLevel, item.beamLevels);
        }
        int size = run.size();
        for (int level = 1; level <= maxLevel; level++) {
            int k = 0;
            while (k < size) {
                if (run.get(k).beamLevels < level) {
                    k++;
                    continue;
                }
                int start = k;
                int end = k;
                while (end + 1 < size && run.get(end + 1).beamLevels >= level) {
                    end++;
                }
                if (end == start) {
                    Beam.State state = start > 0 ? Beam.State.BACKWARD_HOOK : Beam.State.FORWARD_HOOK;
                    run.get(start).beams.add(new Beam(level, state));
                } else {
                    run.get(start).beams.add(new Beam(level, Beam.State.BEGIN));
                    for (int x = start + 1; x < end; x++) {
                        run.get(x).beams.add(new Beam(level, Beam.State.CONTINUE));
                    }
                    run.get(end).beams.add(new Beam(level, Beam.State.END));
                }
                k = end + 1;
            }
        }
    }

    /** Ticks per beam group: one time-signature beat, or a dotted beat in compound meter. */
    private int beamGroupTicks(TimeSignature time) {
        int beatType = time.beatType();
        int quarterUnits = TICKS_PER_QUARTER * 4;
        int denomBeat = beatType > 0 && quarterUnits % beatType == 0
                ? quarterUnits / beatType
                : TICKS_PER_QUARTER;
        if (beatType >= 8 && time.beats() % 3 == 0) {
            return denomBeat * 3;
        }
        return denomBeat;
    }

    /** Number of beams a rhythm's base note value carries (0 for quarter or longer, or a rest). */
    private int beamLevels(Element rhythm) {
        if (rhythm == null) {
            return 0;
        }
        double base = baseTicks(textOf(firstChild(rhythm, "NoteValue")));
        int levels = 0;
        while (base < TICKS_PER_QUARTER) {
            base *= 2;
            levels++;
        }
        return levels;
    }

    private Element barAt(Map<Integer, Element> bars, int[] barIds, int index) {
        if (index < 0 || index >= barIds.length) {
            return null;
        }
        return bars.get(barIds[index]);
    }

    private Integer midiOf(Element note, StaffInfo staff) {
        if (note == null) {
            return null;
        }
        Element properties = firstChild(note, PROPERTIES);
        if (properties == null) {
            return null;
        }
        // Explicit MIDI value (non-fretted instruments) takes precedence.
        Element midiProperty = propertyByName(properties, "Midi");
        if (midiProperty != null) {
            Integer number = parseIntOrNull(textOf(firstChild(midiProperty, "Number")));
            if (number != null) {
                return number;
            }
        }
        // Tablature: open-string tuning + fret + capo.
        Integer string = propertyInt(properties, "String");
        Integer fret = propertyInt(properties, "Fret");
        if (string != null && fret != null && staff.tuning != null
                && string >= 0 && string < staff.tuning.size()) {
            return staff.tuning.get(string) + fret + staff.capo;
        }
        // Concert pitch fallback (non-fretted).
        Element concertPitch = propertyByName(properties, "ConcertPitch");
        if (concertPitch != null) {
            return midiFromPitch(firstChild(concertPitch, "Pitch"));
        }
        return null;
    }

    /** GPIF counts strings from 0 for the lowest; a tablature staff counts from 1 at the top. */
    private TabPosition tabPosition(Element note, StaffInfo staff) {
        Element properties = firstChild(note, PROPERTIES);
        if (properties == null || staff.tuning == null) {
            return null;
        }
        Integer string = propertyInt(properties, "String");
        Integer fret = propertyInt(properties, "Fret");
        if (string == null || fret == null || fret < 0 || string < 0 || string >= staff.tuning.size()) {
            return null;
        }
        return new TabPosition(staff.tuning.size() - string, fret);
    }

    /**
     * The strings of the track's tablature: only single-staff guitars and basses get one, since other tracks
     * (a viola, say) carry a guitar tuning too.
     */
    private int tabStrings(Element track, List<StaffInfo> staves) {
        String type = textOf(firstChild(firstChild(track, "InstrumentSet"), "Type"));
        if (type == null || staves.size() != 1 || staves.get(0).tuning == null) {
            return 0;
        }
        String instrument = type.toLowerCase(Locale.ROOT);
        boolean plucked = instrument.contains("guitar") || instrument.endsWith("electricbass")
                || instrument.endsWith("acousticbass") || instrument.contains("banjo")
                || instrument.contains("ukulele") || instrument.contains("mandolin");
        return plucked ? staves.get(0).tuning.size() : 0;
    }

    private Integer midiFromPitch(Element pitch) {
        if (pitch == null) {
            return null;
        }
        String step = textOf(firstChild(pitch, "Step"));
        Integer octave = parseIntOrNull(textOf(firstChild(pitch, "Octave")));
        if (step == null || step.isEmpty() || octave == null) {
            return null;
        }
        int semitone = switch (step.charAt(0)) {
            case 'C' -> 0;
            case 'D' -> 2;
            case 'E' -> 4;
            case 'F' -> 5;
            case 'G' -> 7;
            case 'A' -> 9;
            case 'B' -> 11;
            default -> -1;
        };
        if (semitone < 0) {
            return null;
        }
        String accidental = textOf(firstChild(pitch, "Accidental"));
        int alter = 0;
        if (accidental != null) {
            for (int i = 0; i < accidental.length(); i++) {
                char c = accidental.charAt(i);
                if (c == '#') {
                    alter++;
                } else if (c == 'b') {
                    alter--;
                }
            }
        }
        return (octave + 1) * 12 + semitone + alter;
    }

    // ------------------------------------------------------------------
    // Attribute mapping
    // ------------------------------------------------------------------

    /** The master bar's explicit time signature, or {@code null} when it carries none. */
    private TimeSignature explicitTime(Element masterBar) {
        String time = textOf(firstChild(masterBar, "Time"));
        if (time != null && time.contains("/")) {
            String[] parts = time.split("/");
            Integer beats = parseIntOrNull(parts[0]);
            Integer beatType = parseIntOrNull(parts[1]);
            if (beats != null && beats > 0 && beatType != null && beatType > 0) {
                return new TimeSignature(beats, beatType);
            }
        }
        return null;
    }

    private KeySignature keyFrom(Element masterBar) {
        Element key = firstChild(masterBar, "Key");
        if (key != null) {
            Integer accidentals = parseIntOrNull(textOf(firstChild(key, "AccidentalCount")));
            if (accidentals != null) {
                return new KeySignature(accidentals);
            }
        }
        return KeySignature.cMajor();
    }

    /**
     * The octaves between written and sounding pitch of a track ({@code -1} for guitar and bass). The model keeps
     * sounding pitches, so the clef carries this and the notes are written where the player reads them.
     */
    private int transposeOctave(Element track) {
        Element transpose = firstChild(track, "Transpose");
        Integer octave = transpose == null ? null : parseIntOrNull(textOf(firstChild(transpose, "Octave")));
        return octave == null ? 0 : octave;
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    private Clef clefFrom(Element bar, int octaveChange) {
        if (bar == null) {
            return Clef.treble();
        }
        String clef = textOf(firstChild(bar, "Clef"));
        if (clef == null) {
            return Clef.treble();
        }
        return switch (clef) {
            case "F4" -> new Clef(ClefSign.F, 4, octaveChange);
            case "C3" -> new Clef(ClefSign.C, 3, octaveChange);
            case "C4" -> new Clef(ClefSign.C, 4, octaveChange);
            case "Neutral" -> Clef.treble();
            default -> new Clef(ClefSign.G, 2, octaveChange);
        };
    }

    private Duration durationFrom(Element rhythm) {
        if (rhythm == null) {
            return new Duration(TICKS_PER_QUARTER, TICKS_PER_QUARTER);
        }
        double ticks = baseTicks(textOf(firstChild(rhythm, "NoteValue")));

        Element dot = firstChild(rhythm, "AugmentationDot");
        int dots = 0;
        if (dot != null) {
            Integer count = attrInt(dot, "count");
            dots = count == null ? 1 : count;
        }
        ticks *= 2 - Math.pow(0.5, dots);

        Element tuplet = firstChild(rhythm, "PrimaryTuplet");
        if (tuplet != null) {
            Integer num = attrInt(tuplet, "num");
            Integer den = attrInt(tuplet, "den");
            if (num != null && num > 0 && den != null && den > 0) {
                ticks = ticks * den / num;
            }
        }
        return new Duration(Math.max(1, (int) Math.round(ticks)), TICKS_PER_QUARTER);
    }

    private double baseTicks(String noteValue) {
        String value = noteValue == null ? "Quarter" : noteValue;
        return switch (value) {
            case "Long" -> 16.0 * TICKS_PER_QUARTER;
            case "DoubleWhole" -> 8.0 * TICKS_PER_QUARTER;
            case "Whole" -> 4.0 * TICKS_PER_QUARTER;
            case "Half" -> 2.0 * TICKS_PER_QUARTER;
            case "Quarter" -> TICKS_PER_QUARTER;
            case "Eighth" -> TICKS_PER_QUARTER / 2.0;
            case "16th" -> TICKS_PER_QUARTER / 4.0;
            case "32nd" -> TICKS_PER_QUARTER / 8.0;
            case "64th" -> TICKS_PER_QUARTER / 16.0;
            case "128th" -> TICKS_PER_QUARTER / 32.0;
            case "256th" -> TICKS_PER_QUARTER / 64.0;
            default -> TICKS_PER_QUARTER;
        };
    }

    private List<StaffInfo> staffInfos(Element track) {
        List<StaffInfo> result = new ArrayList<>();
        Element staves = firstChild(track, "Staves");
        if (staves != null) {
            for (Element staff : childElements(staves, "Staff")) {
                result.add(staffInfo(staff));
            }
        }
        if (result.isEmpty()) {
            // Older GPIF (or single-staff tracks) keep properties on the track.
            result.add(staffInfo(track));
        }
        return result;
    }

    private StaffInfo staffInfo(Element element) {
        Element properties = firstChild(element, PROPERTIES);
        List<Integer> tuning = null;
        int capo = 0;
        if (properties != null) {
            Element tuningProperty = propertyByName(properties, "Tuning");
            if (tuningProperty != null) {
                tuning = intListToList(textOf(firstChild(tuningProperty, "Pitches")));
            }
            Element capoProperty = propertyByName(properties, "CapoFret");
            if (capoProperty != null) {
                Integer fret = parseIntOrNull(textOf(firstChild(capoProperty, "Fret")));
                if (fret != null) {
                    capo = fret;
                }
            }
        }
        return new StaffInfo(tuning, capo);
    }

    // ------------------------------------------------------------------
    // DOM helpers
    // ------------------------------------------------------------------

    private Map<Integer, Element> indexById(List<Element> elements) {
        Map<Integer, Element> map = new HashMap<>();
        for (Element element : elements) {
            Integer id = attrInt(element, "id");
            if (id != null) {
                map.put(id, element);
            }
        }
        return map;
    }

    private Element firstChild(Element parent, String name) {
        if (parent == null) {
            return null;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals(name)) {
                return (Element) node;
            }
        }
        return null;
    }

    private List<Element> childElements(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals(name)) {
                result.add((Element) node);
            }
        }
        return result;
    }

    private Element propertyByName(Element properties, String name) {
        for (Element property : childElements(properties, "Property")) {
            if (name.equals(property.getAttribute("name"))) {
                return property;
            }
        }
        return null;
    }

    private Integer propertyInt(Element properties, String name) {
        Element property = propertyByName(properties, name);
        if (property == null) {
            return null;
        }
        Element value = firstChild(property, name);
        return value != null ? parseIntOrNull(textOf(value)) : null;
    }

    private String textOf(Element element) {
        if (element == null) {
            return null;
        }
        String text = element.getTextContent();
        return text == null ? null : text.trim();
    }

    private Integer attrInt(Element element, String attribute) {
        return parseIntOrNull(element.getAttribute(attribute));
    }

    private int[] intList(String text) {
        if (text == null || text.isBlank()) {
            return new int[0];
        }
        String[] tokens = text.trim().split("\\s+");
        int[] values = new int[tokens.length];
        int count = 0;
        for (String token : tokens) {
            Integer value = parseIntOrNull(token);
            if (value != null) {
                values[count++] = value;
            }
        }
        if (count == values.length) {
            return values;
        }
        int[] trimmed = new int[count];
        System.arraycopy(values, 0, trimmed, 0, count);
        return trimmed;
    }

    private List<Integer> intListToList(String text) {
        int[] values = intList(text);
        List<Integer> list = new ArrayList<>(values.length);
        for (int value : values) {
            list.add(value);
        }
        return list;
    }

    private Integer parseIntOrNull(String text) {
        if (text == null) {
            return null;
        }
        try {
            return Integer.valueOf(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private int clampMidi(int midi) {
        return Math.max(0, Math.min(127, midi));
    }

    /** Tuning (open-string MIDI values, per string index) and capo for one staff. */
    private record StaffInfo(List<Integer> tuning, int capo) {
    }

    /**
     * A GPIF beat resolved to model data, awaiting beam assignment. An empty
     * {@link #pitches} list denotes a rest. {@link #beamLevels} is the number of
     * beams the note value carries (0 = quarter or longer); {@link #beams} is
     * filled in by {@link #assignBeams}.
     */
    private static final class BeatItem {
        private final List<Pitch> pitches;
        private final Duration duration;
        private final int staffNumber;
        private final int beamLevels;
        private final List<Beam> beams = new ArrayList<>();

        private final Set<Pitch> tieStarts;
        private final Set<Pitch> tieStops;
        private final Map<Pitch, TabPosition> positions;

        BeatItem(List<Pitch> pitches, Duration duration, int staffNumber, int beamLevels,
                 Set<Pitch> tieStarts, Set<Pitch> tieStops, Map<Pitch, TabPosition> positions) {
            this.positions = positions;
            this.tieStarts = tieStarts;
            this.tieStops = tieStops;
            this.pitches = pitches;
            this.duration = duration;
            this.staffNumber = staffNumber;
            this.beamLevels = beamLevels;
        }

        boolean isRest() {
            return pitches.isEmpty();
        }

        /** Whether this beat can participate in a beam (a note, eighth or shorter). */
        boolean beamable() {
            return beamLevels > 0 && !isRest();
        }
    }
}
