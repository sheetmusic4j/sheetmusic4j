package com.sheetmusic4j.core.midi;

import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Direction;
import java.util.TreeMap;
import java.util.Optional;
import java.util.Map;
import java.util.List;
import java.util.Iterator;
import java.util.HashMap;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;

import com.sheetmusic4j.core.io.ScoreWriter;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.TimeSignature;

/**
 * Exports a {@link Score} to a Standard MIDI File (format 1), one track per part.
 *
 * <p>The tick resolution is taken from the first divisions value found in the
 * score (defaulting to 480 PPQ). Note start/duration come from each element's
 * {@link com.sheetmusic4j.core.model.Duration}. Grace notes are not written; tied notes sound once.
 */
public final class MidiExporter implements ScoreWriter {

    private static final int DEFAULT_DIVISIONS = 480;
    private static final int DEFAULT_VELOCITY = 80;
    private static final int DEFAULT_TEMPO_BPM = 120;

    public void toMidi(Score score, Path path) {
        Sequence sequence = toSequence(score);
        try {
            MidiSystem.write(sequence, 1, path.toFile());
        } catch (IOException e) {
            throw new MidiException("Could not write MIDI file: " + path, e);
        }
    }

    public void toMidi(Score score, OutputStream out) {
        Sequence sequence = toSequence(score);
        try {
            MidiSystem.write(sequence, 1, out);
        } catch (IOException e) {
            throw new MidiException("Could not write MIDI stream", e);
        }
    }

    @Override
    public void write(Score score, Path path) {
        toMidi(score, path);
    }

    @Override
    public void write(Score score, OutputStream out) {
        toMidi(score, out);
    }

    /**
     * A first track carrying the title, tempo, time and key signatures, then one track per staff of each part,
     * named after the part so that the staves of a part are recognised again.
     */
    public Sequence toSequence(Score score) {
        int divisions = resolveDivisions(score);
        try {
            Sequence sequence = new Sequence(Sequence.PPQ, divisions);
            writeConductorTrack(sequence.createTrack(), score, divisions);
            String previousName = null;
            for (Part part : score.parts()) {
                int staves = part.measures().stream()
                        .flatMap(measure -> measure.elements().stream())
                        .filter(MeasureTiming::isTimed)
                        .mapToInt(element -> MeasureTiming.voiceKey(element).staff())
                        .max()
                        .orElse(1);
                String name = part.name();
                if (name == null && staves > 1) {
                    name = part.id();
                }
                // Neighbouring parts of one name would be read back as the staves of a single part.
                if (name != null && name.equals(previousName)) {
                    name = name + " (" + part.id() + ")";
                }
                previousName = name;
                for (int staff = 1; staff <= staves; staff++) {
                    writeStaffTrack(sequence.createTrack(), part, staff, name, divisions);
                }
            }
            return sequence;
        } catch (InvalidMidiDataException e) {
            throw new MidiException("Could not build MIDI sequence", e);
        }
    }

    private void writeConductorTrack(Track track, Score score, int divisions) throws InvalidMidiDataException {
        String title = score.workTitle().or(score::movementTitle).orElse(null);
        if (title != null) {
            track.add(metaEvent(0x03, title.getBytes(StandardCharsets.UTF_8), 0));
        }
        Map<Long, Integer> tempos = new TreeMap<>();
        tempos.put(0L, DEFAULT_TEMPO_BPM);
        for (Part part : score.parts()) {
            // The first part decides the time and key signatures; every part may change the tempo.
            writeConductorEvents(track, part, part == score.parts().get(0), divisions, tempos);
        }
        for (Map.Entry<Long, Integer> tempo : tempos.entrySet()) {
            track.add(tempoEvent(tempo.getValue(), tempo.getKey()));
        }
    }

    private void writeConductorEvents(Track track, Part part, boolean signatures, int divisions,
                                      Map<Long, Integer> tempos) throws InvalidMidiDataException {
        Fraction measureStart = Fraction.ZERO;
        TimeSignature time = null;
        KeySignature key = null;
        for (Measure measure : part.measures()) {
            long tick = measureStart.times(divisions).round();
            Optional<Attributes> attributes = measure.attributes();
            TimeSignature newTime = attributes.flatMap(Attributes::timeSignature).orElse(time);
            KeySignature newKey = attributes.flatMap(Attributes::keySignature).orElse(key);
            if (signatures && newTime != null && !newTime.equals(time)) {
                track.add(timeEvent(newTime, tick));
            }
            if (signatures && newKey != null && !newKey.equals(key)) {
                track.add(metaEvent(0x59, new byte[] {(byte) newKey.fifths(), 0}, tick));
            }
            time = newTime;
            key = newKey;
            MeasureTiming timing = MeasureTiming.of(measure);
            for (MeasureTiming.Timed timed : timing.elements()) {
                if (timed.element() instanceof Direction direction
                        && direction.type() instanceof DirectionType.Metronome mark && mark.perMinute() > 0) {
                    tempos.put(measureStart.plus(timed.onset()).times(divisions).round(), quartersPerMinute(mark));
                }
            }
            measureStart = measureStart.plus(measureLength(timing, time));
        }
    }

    private static int quartersPerMinute(DirectionType.Metronome mark) {
        double quarters = switch (mark.beatUnit()) {
            case WHOLE -> 4;
            case HALF -> 2;
            case EIGHTH -> 0.5;
            case SIXTEENTH -> 0.25;
            default -> 1;
        };
        return (int) Math.max(1, Math.round(mark.perMinute() * quarters * (mark.dotted() ? 1.5 : 1)));
    }

    private void writeStaffTrack(Track track, Part part, int staff, String name, int divisions)
            throws InvalidMidiDataException {
        if (name != null) {
            track.add(metaEvent(0x03, name.getBytes(StandardCharsets.UTF_8), 0));
        }
        // Notes tied forward are held until the note that ends the tie.
        Map<Integer, List<long[]>> held = new HashMap<>();
        Fraction measureStart = Fraction.ZERO;
        TimeSignature time = null;
        for (Measure measure : part.measures()) {
            time = measure.attributes().flatMap(Attributes::timeSignature).orElse(time);
            MeasureTiming timing = MeasureTiming.of(measure);
            for (MeasureTiming.Timed timed : timing.elements()) {
                MusicElement element = timed.element();
                if (MeasureTiming.isTimed(element) && MeasureTiming.voiceKey(element).staff() == staff) {
                    long tick = measureStart.plus(timed.onset()).times(divisions).round();
                    long end = tick + Math.max(1, element.duration().quarters().times(divisions).round());
                    for (Note note : notesOf(element)) {
                        sound(track, held, note, tick, end);
                    }
                }
            }
            measureStart = measureStart.plus(measureLength(timing, time));
        }
        // Ties that were never ended.
        for (Map.Entry<Integer, List<long[]>> entry : held.entrySet()) {
            for (long[] span : entry.getValue()) {
                addNote(track, entry.getKey(), span[0], span[1] - span[0]);
            }
        }
    }

    private static List<Note> notesOf(MusicElement element) {
        return switch (element) {
            case Note note -> List.of(note);
            case Chord chord -> chord.notes();
            default -> List.of();
        };
    }

    private void sound(Track track, Map<Integer, List<long[]>> held, Note note, long tick, long end)
            throws InvalidMidiDataException {
        int key = note.pitch().toMidiNumber();
        long start = tick;
        List<long[]> spans = held.computeIfAbsent(key, k -> new ArrayList<>());
        for (Iterator<long[]> open = spans.iterator(); open.hasNext(); ) {
            long[] span = open.next();
            if (note.tieStop() && span[1] == tick) {
                start = span[0];
                open.remove();
                break;
            }
        }
        if (note.tieStart()) {
            spans.add(new long[] {start, end});
        } else {
            addNote(track, key, start, end - start);
        }
    }

    /**
     * Length of a measure: its notes' extent, or - for a measure without any
     * time-consuming element - the time signature's length.
     */
    private static Fraction measureLength(MeasureTiming timing, TimeSignature time) {
        if (timing.duration().isPositive() || time == null) {
            return timing.duration();
        }
        return Fraction.of(time.beats() * 4L, time.beatType());
    }

    private void addNote(Track track, int midiKey, long startTick, long durationTicks)
            throws InvalidMidiDataException {
        int key = Math.clamp(midiKey, 0, 127);
        ShortMessage on = new ShortMessage();
        on.setMessage(ShortMessage.NOTE_ON, 0, key, DEFAULT_VELOCITY);
        track.add(new MidiEvent(on, startTick));
        ShortMessage off = new ShortMessage();
        off.setMessage(ShortMessage.NOTE_OFF, 0, key, 0);
        track.add(new MidiEvent(off, startTick + Math.max(1, durationTicks)));
    }

    private MidiEvent tempoEvent(int bpm, long tick) throws InvalidMidiDataException {
        int microsecondsPerQuarter = 60_000_000 / bpm;
        return metaEvent(0x51, new byte[] {
                (byte) ((microsecondsPerQuarter >> 16) & 0xFF),
                (byte) ((microsecondsPerQuarter >> 8) & 0xFF),
                (byte) (microsecondsPerQuarter & 0xFF)
        }, tick);
    }

    private MidiEvent timeEvent(TimeSignature time, long tick) throws InvalidMidiDataException {
        byte[] data = {(byte) time.beats(), (byte) Integer.numberOfTrailingZeros(time.beatType()), 24, 8};
        return metaEvent(0x58, data, tick);
    }

    private MidiEvent metaEvent(int type, byte[] data, long tick) throws InvalidMidiDataException {
        MetaMessage message = new MetaMessage();
        message.setMessage(type, data, data.length);
        return new MidiEvent(message, tick);
    }

    private int resolveDivisions(Score score) {
        for (Part part : score.parts()) {
            for (Measure measure : part.measures()) {
                if (measure.attributes().isPresent()) {
                    Attributes attributes = measure.attributes().get();
                    if (attributes.divisions().isPresent()) {
                        return attributes.divisions().get();
                    }
                }
            }
        }
        return DEFAULT_DIVISIONS;
    }
}
