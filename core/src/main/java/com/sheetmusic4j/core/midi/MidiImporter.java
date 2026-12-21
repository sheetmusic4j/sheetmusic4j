package com.sheetmusic4j.core.midi;

import com.sheetmusic4j.core.io.ScoreReader;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.ClefSign;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.NoteType;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.Tuplet;
import com.sheetmusic4j.core.model.Clef;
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

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Imports a Standard MIDI File into a {@link Score}.
 *
 * <p>This mapping is inherently lossy. Assumptions:
 * <ul>
 *   <li>Only PPQ-based sequences are supported; the tick resolution becomes the
 *       MusicXML {@code divisions}.</li>
 *   <li>Time and key signatures, the tempo and track names come from the file; without a time
 *       signature the one given to the constructor (default 4/4) is used.</li>
 *   <li>Each track with notes becomes one {@link Part}; consecutive tracks with the same name are the
 *       staves of one part. A staff lying mostly below middle C gets a bass clef.</li>
 *   <li>Notes starting and ending together form a chord, overlapping ones go to further voices. Notes
 *       crossing a bar line or with no single written value are tied; eighths and shorter are beamed
 *       by beat; gaps become rests.</li>
 * </ul>
 */
public final class MidiImporter implements ScoreReader {

    private final TimeSignature timeSignature;

    public MidiImporter() {
        this(TimeSignature.fourFour());
    }

    public MidiImporter(TimeSignature timeSignature) {
        this.timeSignature = timeSignature;
    }

    public Score fromMidi(Path path) {
        try {
            return fromSequence(MidiSystem.getSequence(path.toFile()));
        } catch (InvalidMidiDataException | IOException e) {
            throw new MidiException("Could not read MIDI file: " + path, e);
        }
    }

    public Score fromMidi(InputStream in) {
        try {
            return fromSequence(MidiSystem.getSequence(in));
        } catch (InvalidMidiDataException | IOException e) {
            throw new MidiException("Could not read MIDI stream", e);
        }
    }

    @Override
    public Score read(Path path) {
        return fromMidi(path);
    }

    @Override
    public Score read(InputStream in) {
        return fromMidi(in);
    }

    public Score fromSequence(Sequence sequence) {
        if (sequence.getDivisionType() != Sequence.PPQ) {
            throw new MidiException("Only PPQ-based MIDI sequences are supported");
        }
        int divisions = sequence.getResolution();
        Meta meta = new Meta();
        List<NoteTrack> tracks = new ArrayList<>();
        Score.Builder score = Score.builder();
        Track[] all = sequence.getTracks();
        for (int t = 0; t < all.length; t++) {
            String name = readMeta(all[t], meta);
            List<TimedNote> notes = collectNotes(all[t], divisions);
            if (!notes.isEmpty()) {
                tracks.add(new NoteTrack(name, notes));
            } else if (t == 0 && all.length > 1 && !name.isBlank()) {
                // The name of the conductor track is the title of the piece.
                score.workTitle(name);
            }
        }

        long end = tracks.stream().flatMap(t -> t.notes().stream()).mapToLong(TimedNote::endTick).max().orElse(0);
        List<Bar> bars = bars(meta, divisions, end);
        for (int first = 0; first < tracks.size(); ) {
            int next = first + 1;
            String name = tracks.get(first).name();
            while (!name.isBlank() && next < tracks.size() && tracks.get(next).name().equals(name)) {
                next++;
            }
            score.addPart(buildPart("P" + (score.build().parts().size() + 1), name, tracks.subList(first, next),
                    bars, divisions, meta, first == 0));
            first = next;
        }
        return score.build();
    }

    /** Records time, key and tempo events and returns the track's name ("" without one). */
    private String readMeta(Track track, Meta meta) {
        String name = "";
        for (int i = 0; i < track.size(); i++) {
            MidiEvent event = track.get(i);
            if (event.getMessage() instanceof MetaMessage message) {
                if (message.getType() == META_TRACK_NAME) {
                    name = new String(message.getData(), StandardCharsets.UTF_8).trim();
                } else {
                    recordMeta(message, event.getTick(), meta);
                }
            }
        }
        return name;
    }

    private static final int META_TRACK_NAME = 0x03;
    private static final int META_TEMPO = 0x51;
    private static final int META_TIME_SIGNATURE = 0x58;
    private static final int META_KEY_SIGNATURE = 0x59;

    private static void recordMeta(MetaMessage message, long tick, Meta meta) {
        byte[] data = message.getData();
        switch (message.getType()) {
            case META_TEMPO -> {
                if (data.length == 3 && tick == 0) {
                    int microseconds = (data[0] & 0xFF) << 16 | (data[1] & 0xFF) << 8 | data[2] & 0xFF;
                    meta.tempo = microseconds == 0 ? 0 : Math.round(60_000_000f / microseconds);
                }
            }
            case META_TIME_SIGNATURE -> {
                if (data.length >= 2 && data[0] > 0 && data[1] >= 0 && data[1] <= 6) {
                    meta.times.put(tick, new TimeSignature(data[0], 1 << data[1]));
                }
            }
            case META_KEY_SIGNATURE -> {
                if (data.length >= 1 && data[0] >= -7 && data[0] <= 7) {
                    meta.keys.put(tick, new KeySignature(data[0]));
                }
            }
            default -> {
                // Other meta events have no counterpart in the model.
            }
        }
    }

    private List<TimedNote> collectNotes(Track track, int divisions) {
        // Snap to 1/24 of a quarter (32nds and 16th triplets), which absorbs small timing slips.
        long grid = divisions % 24 == 0 ? divisions / 24 : 1;
        Map<Integer, Long> onTicks = new HashMap<>();
        List<TimedNote> notes = new ArrayList<>();
        for (int i = 0; i < track.size(); i++) {
            MidiEvent event = track.get(i);
            if (!(event.getMessage() instanceof ShortMessage sm)) {
                continue;
            }
            int key = sm.getData1() | sm.getChannel() << 8;
            boolean noteOn = sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() > 0;
            boolean noteOff = sm.getCommand() == ShortMessage.NOTE_OFF
                    || (sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() == 0);
            if (noteOn) {
                onTicks.put(key, event.getTick());
            } else if (noteOff) {
                addNote(notes, onTicks.remove(key), sm.getData1(), event.getTick(), grid);
            }
        }
        notes.sort(Comparator.comparingLong(TimedNote::startTick).thenComparingInt(TimedNote::key));
        return notes;
    }

    /** A note from its start to its end tick, both snapped to the grid, at least one grid step long. */
    private static void addNote(List<TimedNote> notes, Long start, int key, long end, long grid) {
        if (start != null && end > start) {
            long from = Math.round((double) start / grid) * grid;
            long to = Math.max(from + grid, Math.round((double) end / grid) * grid);
            notes.add(new TimedNote(key, from, to));
        }
    }

    /** A beam continues through the note, starts or ends at it, or is a lone hook. */
    private static Beam.State beamState(boolean before, boolean after, boolean hookBackward) {
        if (before) {
            return after ? Beam.State.CONTINUE : Beam.State.END;
        }
        if (after) {
            return Beam.State.BEGIN;
        }
        return hookBackward ? Beam.State.BACKWARD_HOOK : Beam.State.FORWARD_HOOK;
    }

    private List<Bar> bars(Meta meta, int divisions, long end) {
        List<Bar> bars = new ArrayList<>();
        long at = 0;
        do {
            Map.Entry<Long, TimeSignature> change = meta.times.floorEntry(at);
            TimeSignature time = change == null ? timeSignature : change.getValue();
            Map.Entry<Long, KeySignature> key = meta.keys.floorEntry(at);
            long length = Math.max(1, Math.round(time.measureLengthInQuarters() * divisions));
            bars.add(new Bar(at, at + length, time, key == null ? KeySignature.cMajor() : key.getValue()));
            at += length;
        } while (at < end);
        return bars;
    }

    /**
     * MIDI players commonly release a note a few percent early for articulation; such a gap before the
     * next note or bar line must not become a written rest.
     */
    private List<TimedNote> closeGaps(List<TimedNote> notes, List<Bar> bars, int divisions) {
        TreeMap<Long, Boolean> onsets = new TreeMap<>();
        notes.forEach(n -> onsets.put(n.startTick(), true));
        bars.forEach(b -> onsets.put(b.end(), true));
        long floor = Math.max(1, divisions / 32);
        return notes.stream().map(note -> {
            Long next = onsets.higherKey(note.startTick());
            if (next != null && note.endTick() < next
                    && next - note.endTick() <= Math.max(floor, Math.round((next - note.startTick()) * 0.15))) {
                return new TimedNote(note.key(), note.startTick(), next);
            }
            return note;
        }).toList();
    }

    /** Groups notes into chords and gives each a voice in which it overlaps nothing. */
    private List<List<Group>> voices(List<TimedNote> notes) {
        Map<List<Long>, List<Integer>> chords = new java.util.LinkedHashMap<>();
        notes.forEach(n -> chords.computeIfAbsent(List.of(n.startTick(), n.endTick()), x -> new ArrayList<>())
                .add(n.key()));
        List<Group> groups = chords.entrySet().stream()
                .map(e -> new Group(e.getKey().get(0), e.getKey().get(1),
                        e.getValue().stream().distinct().sorted().toList()))
                // The higher line becomes the first voice.
                .sorted(Comparator.comparingLong(Group::start)
                        .thenComparing(g -> -g.keys().get(g.keys().size() - 1)))
                .toList();
        List<List<Group>> voices = new ArrayList<>();
        for (Group group : groups) {
            List<Group> free = voices.stream()
                    .filter(v -> v.get(v.size() - 1).end() <= group.start())
                    .findFirst()
                    .orElseGet(() -> {
                        List<Group> voice = new ArrayList<>();
                        voices.add(voice);
                        return voice;
                    });
            free.add(group);
        }
        return voices;
    }

    private Part buildPart(String id, String name, List<NoteTrack> staves, List<Bar> bars, int divisions,
                           Meta meta, boolean first) {
        Part.Builder part = Part.builder(id).name(name.isBlank() ? null : name);
        List<List<List<Group>>> staffVoices = new ArrayList<>();
        List<Clef> clefs = new ArrayList<>();
        for (NoteTrack staff : staves) {
            staffVoices.add(voices(closeGaps(staff.notes(), bars, divisions)));
            double average = staff.notes().stream().mapToInt(TimedNote::key).average().orElse(60);
            clefs.add(average < 60 ? new Clef(ClefSign.F, 4) : Clef.treble());
        }

        for (int m = 0; m < bars.size(); m++) {
            Measure.Builder measure = Measure.builder(m + 1);
            Bar bar = bars.get(m);
            if (m == 0) {
                measure.attributes(Attributes.builder()
                        .divisions(divisions)
                        .keySignature(bar.key())
                        .timeSignature(bar.time())
                        .staves(staves.size() > 1 ? staves.size() : null)
                        .clefs(clefs)
                        .build());
                if (first && meta.tempo > 0 && meta.tempo != 120) {
                    measure.addElement(new Direction(
                            new DirectionType.Metronome(NoteType.QUARTER, false, meta.tempo), Placement.ABOVE));
                }
            } else if (!bars.get(m - 1).key().equals(bar.key()) || !bars.get(m - 1).time().equals(bar.time())) {
                measure.attributes(Attributes.builder().keySignature(bar.key()).timeSignature(bar.time()).build());
            }
            fillVoices(measure, bar, staffVoices, divisions);
            if (m == bars.size() - 1) {
                measure.barline(new Barline(Barline.Style.FINAL, Barline.Repeat.NONE));
            }
            part.addMeasure(measure.build());
        }
        return part.build();
    }

    /** Every voice of every staff in the bar; a staff without notes still has its one voice of rests. */
    private void fillVoices(Measure.Builder measure, Bar bar, List<List<List<Group>>> staffVoices, int divisions) {
        for (int s = 0; s < staffVoices.size(); s++) {
            List<List<Group>> voices = staffVoices.get(s);
            for (int v = 0; v < Math.max(1, voices.size()); v++) {
                List<Group> groups = v < voices.size() ? voices.get(v) : List.of();
                fillVoice(measure, bar, groups, divisions, s + 1, s * 4 + v + 1, v == 0);
            }
        }
    }

    /** Writes one voice of one measure: tied values for its notes and rests for its gaps. */
    private void fillVoice(Measure.Builder measure, Bar bar, List<Group> groups, int divisions, int staff,
                           int voice, boolean mainVoice) {
        List<Written> written = new ArrayList<>();
        long cursor = bar.start();
        for (Group group : groups) {
            if (group.end() <= bar.start() || group.start() >= bar.end()) {
                continue;
            }
            long start = Math.max(group.start(), bar.start());
            long end = Math.min(group.end(), bar.end());
            rests(written, cursor, start, divisions);
            long at = start;
            for (MidiNotation.Value value : MidiNotation.split(end - start, divisions)) {
                written.add(new Written(at, value, group.keys(), at > group.start(),
                        at + value.ticks() < group.end()));
                at += value.ticks();
            }
            cursor = end;
        }
        if (written.isEmpty()) {
            if (mainVoice) {
                measure.addElement(Rest.builder()
                        .duration(new Duration((int) (bar.end() - bar.start()), divisions))
                        .type(NoteType.WHOLE)
                        .staff(staff)
                        .voice(voice)
                        .build());
            }
            return;
        }
        rests(written, cursor, bar.end(), divisions);
        List<List<Beam>> beams = beams(written, bar, divisions);
        TripletTracker triplets = new TripletTracker();
        for (int i = 0; i < written.size(); i++) {
            Written w = written.get(i);
            Duration duration = new Duration((int) w.value().ticks(), divisions);
            Tuplet tuplet = triplets.next(w.value());
            measure.addElement(w.keys().isEmpty()
                    ? restOf(w, duration, tuplet, staff, voice, mainVoice)
                    : notesOf(w, duration, tuplet, beams.get(i), bar, staff, voice));
        }
    }

    /** Opens a tuplet bracket at the first value of a triplet and closes it after three values' worth. */
    private static final class TripletTracker {
        private long ticks;
        private long length;

        Tuplet next(MidiNotation.Value value) {
            if (!value.triplet()) {
                return null;
            }
            Tuplet tuplet = null;
            if (ticks == 0) {
                length = 3 * value.ticks();
                tuplet = new Tuplet(1, Tuplet.Type.START, true);
            }
            ticks += value.ticks();
            if (ticks >= length) {
                tuplet = new Tuplet(1, Tuplet.Type.STOP, true);
                ticks = 0;
            }
            return tuplet;
        }
    }

    private static Rest restOf(Written w, Duration duration, Tuplet tuplet, int staff, int voice, boolean visible) {
        Rest.Builder rest = Rest.builder().duration(duration).staff(staff).voice(voice).visible(visible);
        if (w.value().type() != null) {
            rest.type(w.value().type()).dots(w.value().dots());
        }
        if (w.value().triplet()) {
            rest.timeModification(new TimeModification(3, 2));
        }
        if (tuplet != null) {
            rest.addTuplet(tuplet);
        }
        return rest.build();
    }

    /** A note, or a chord of the written keys; the beams and tuplet mark belong to its first note. */
    private static MusicElement notesOf(Written w, Duration duration, Tuplet tuplet, List<Beam> beams, Bar bar,
                                        int staff, int voice) {
        List<Note> notes = new ArrayList<>();
        for (int key : w.keys()) {
            Note.Builder note = Note.builder()
                    .pitch(Pitch.fromMidiNumber(key, bar.key()))
                    .duration(duration)
                    .tieStop(w.tieStop())
                    .tieStart(w.tieStart())
                    .staff(staff)
                    .voice(voice);
            if (w.value().type() != null) {
                note.type(w.value().type()).dots(w.value().dots());
            }
            if (w.value().triplet()) {
                note.timeModification(new TimeModification(3, 2));
            }
            if (notes.isEmpty()) {
                beams.forEach(note::addBeam);
                if (tuplet != null) {
                    note.addTuplet(tuplet);
                }
            }
            notes.add(note.build());
        }
        return notes.size() == 1 ? notes.get(0) : new Chord(notes);
    }

    private void rests(List<Written> written, long from, long to, int divisions) {
        long at = from;
        for (MidiNotation.Value value : MidiNotation.split(Math.max(0, to - from), divisions)) {
            written.add(new Written(at, value, List.of(), false, false));
            at += value.ticks();
        }
    }

    /** Beams the eighths and shorter notes that follow each other within one beat. */
    private List<List<Beam>> beams(List<Written> written, Bar bar, int divisions) {
        long beat = bar.time().beatType() >= 8 && bar.time().beats() % 3 == 0
                ? divisions * 12L / bar.time().beatType()
                : divisions * 4L / bar.time().beatType();
        List<List<Beam>> beams = new ArrayList<>();
        written.forEach(w -> beams.add(new ArrayList<>()));
        for (int from = 0; from < written.size(); ) {
            int to = from + 1;
            if (levels(written.get(from)) > 0) {
                long group = (written.get(from).start() - bar.start()) / Math.max(1, beat);
                while (to < written.size() && levels(written.get(to)) > 0
                        && (written.get(to).start() - bar.start()) / Math.max(1, beat) == group) {
                    to++;
                }
            }
            if (to - from > 1) {
                for (int i = from; i < to; i++) {
                    for (int level = 1; level <= levels(written.get(i)); level++) {
                        boolean before = i > from && levels(written.get(i - 1)) >= level;
                        boolean after = i < to - 1 && levels(written.get(i + 1)) >= level;
                        beams.get(i).add(new Beam(level, beamState(before, after, i > from)));
                    }
                }
            }
            from = to;
        }
        return beams;
    }

    /** Number of beams or flags of a written note; 0 for rests and quarters or longer. */
    private int levels(Written written) {
        NoteType type = written.value().type();
        return written.keys().isEmpty() || type == null ? 0
                : Math.max(0, type.ordinal() - NoteType.QUARTER.ordinal());
    }

    private static final class Meta {
        final NavigableMap<Long, TimeSignature> times = new TreeMap<>();
        final NavigableMap<Long, KeySignature> keys = new TreeMap<>();
        int tempo;
    }

    private record NoteTrack(String name, List<TimedNote> notes) {
    }

    private record TimedNote(int key, long startTick, long endTick) {
    }

    private record Group(long start, long end, List<Integer> keys) {
    }

    private record Bar(long start, long end, TimeSignature time, KeySignature key) {
    }

    private record Written(long start, MidiNotation.Value value, List<Integer> keys, boolean tieStop,
                           boolean tieStart) {
    }
}
