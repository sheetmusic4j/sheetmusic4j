package com.sheetmusic4j.core.model;

import java.util.List;
import java.util.Optional;

/**
 * A single pitched note.
 */
public final class Note implements MusicElement {

    private final Pitch pitch;
    private final Duration duration;
    private final NoteType type;
    private final int dots;
    private final boolean tieStart;
    private final boolean tieStop;
    private final Accidental displayedAccidental;
    private final List<Beam> beams;
    private final List<Lyric> lyrics;
    private final int staff;
    private final int voice;
    private final List<Articulation> articulations;
    private final List<Slur> slurs;
    private final List<Tuplet> tuplets;
    private final TimeModification timeModification;
    private final Boolean stemUp;
    private final List<Pitch> graceNotes;
    private final TabPosition tabPosition;

    private Note(Builder builder) {
        this.pitch = builder.pitch;
        this.duration = builder.duration;
        this.type = builder.type;
        this.dots = builder.dots;
        this.tieStart = builder.tieStart;
        this.tieStop = builder.tieStop;
        this.displayedAccidental = builder.displayedAccidental;
        this.beams = List.copyOf(builder.beams);
        this.lyrics = List.copyOf(builder.lyrics);
        this.stemUp = builder.stemUp;
        this.staff = builder.staff;
        this.voice = builder.voice;
        this.articulations = List.copyOf(builder.articulations);
        this.slurs = List.copyOf(builder.slurs);
        this.tuplets = List.copyOf(builder.tuplets);
        this.timeModification = builder.timeModification;
        this.graceNotes = List.copyOf(builder.graceNotes);
        this.tabPosition = builder.tabPosition;
    }

    public Pitch pitch() {
        return pitch;
    }

    @Override
    public Duration duration() {
        return duration;
    }

    public NoteType type() {
        return type;
    }

    public int dots() {
        return dots;
    }

    public boolean tieStart() {
        return tieStart;
    }

    public boolean tieStop() {
        return tieStop;
    }

    /**
     * The explicit accidental to display for this note occurrence, when the
     * MusicXML {@code <accidental>} element is present. Falls back to a
     * derivation from {@link Pitch#alter()} at rendering time when absent.
     */
    public Optional<Accidental> displayedAccidental() {
        return Optional.ofNullable(displayedAccidental);
    }

    /**
     * Beam entries attached to this note; empty for notes that are not part
     * of any beamed group.
     */
    public List<Beam> beams() {
        return beams;
    }

    /**
     * Whether this note participates in a beam of the given level.
     */
    public boolean isBeamed() {
        return !beams.isEmpty();
    }

    /**
     * Lyric syllables attached to this note (one entry per verse). Empty for
     * notes that carry no lyric.
     */
    public List<Lyric> lyrics() {
        return lyrics;
    }

    /**
     * The staff index (1-based) this note is assigned to within its part.
     * Defaults to {@code 1} for single-staff parts.
     */
    public int staff() {
        return staff;
    }

    /**
     * The voice (1-based) this note belongs to within its staff. Notes of
     * one voice follow each other in time; different voices on the same
     * staff sound simultaneously. Defaults to {@code 1}.
     */
    public int voice() {
        return voice;
    }

    /**
     * Performance articulations (staccato, accent, ...) attached to this
     * note; empty for notes carrying none.
     */
    public List<Articulation> articulations() {
        return articulations;
    }

    /**
     * Slur endpoints attached to this note; empty for notes not part of any
     * slur. A note may both start and stop different slur numbers.
     */
    public List<Slur> slurs() {
        return slurs;
    }

    /**
     * Tuplet bracket endpoints attached to this note; empty for notes not
     * part of any tuplet.
     */
    public List<Tuplet> tuplets() {
        return tuplets;
    }

    /**
     * The tuplet ratio (MusicXML {@code <time-modification>}) applied to
     * this note's written type, when present.
     */
    public java.util.Optional<TimeModification> timeModification() {
        return java.util.Optional.ofNullable(timeModification);
    }

    /**
     * The explicit stem direction from MusicXML {@code <stem>up|down</stem>},
     * when present. Notes in the same beamed group commonly span a pitch
     * range where a purely pitch-based heuristic would pick inconsistent
     * directions note-to-note; well-formed MusicXML always fixes the whole
     * group to one direction explicitly, so the engraver should prefer this
     * over guessing from {@link Pitch} alone.
     */
    public java.util.Optional<Boolean> stemUp() {
        return java.util.Optional.ofNullable(stemUp);
    }

    /**
     * Small ornamental grace notes played immediately before this note
     * (MusicXML {@code <grace/>} notes preceding it in document order,
     * carrying no printed duration of their own); empty for a note with no
     * grace notes attached. Ordered oldest-first, matching playing order.
     */
    public List<Pitch> graceNotes() {
        return graceNotes;
    }

    /** The string and fret the note is played at, when the source says. */
    public java.util.Optional<TabPosition> tabPosition() {
        return java.util.Optional.ofNullable(tabPosition);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private Pitch pitch;
        private Duration duration;
        private NoteType type;
        private int dots;
        private boolean tieStart;
        private boolean tieStop;
        private Accidental displayedAccidental;
        private java.util.List<Beam> beams = new java.util.ArrayList<>();
        private java.util.List<Lyric> lyrics = new java.util.ArrayList<>();
        private int staff = 1;
        private int voice = 1;
        private java.util.List<Articulation> articulations = new java.util.ArrayList<>();
        private java.util.List<Slur> slurs = new java.util.ArrayList<>();
        private java.util.List<Tuplet> tuplets = new java.util.ArrayList<>();
        private TimeModification timeModification;
        private Boolean stemUp;
        private java.util.List<Pitch> graceNotes = new java.util.ArrayList<>();

        public Builder pitch(Pitch pitch) {
            this.pitch = pitch;
            return this;
        }

        public Builder duration(Duration duration) {
            this.duration = duration;
            return this;
        }

        public Builder type(NoteType type) {
            this.type = type;
            return this;
        }

        public Builder dots(int dots) {
            this.dots = dots;
            return this;
        }

        public Builder tieStart(boolean tieStart) {
            this.tieStart = tieStart;
            return this;
        }

        public Builder tieStop(boolean tieStop) {
            this.tieStop = tieStop;
            return this;
        }

        public Builder displayedAccidental(Accidental displayedAccidental) {
            this.displayedAccidental = displayedAccidental;
            return this;
        }

        public Builder addBeam(Beam beam) {
            this.beams.add(beam);
            return this;
        }

        public Builder beams(java.util.List<Beam> beams) {
            this.beams = new java.util.ArrayList<>(beams);
            return this;
        }

        public Builder addLyric(Lyric lyric) {
            this.lyrics.add(lyric);
            return this;
        }

        public Builder lyrics(java.util.List<Lyric> lyrics) {
            this.lyrics = new java.util.ArrayList<>(lyrics);
            return this;
        }

        public Builder staff(int staff) {
            this.staff = staff;
            return this;
        }

        public Builder voice(int voice) {
            this.voice = voice;
            return this;
        }

        public Builder addArticulation(Articulation articulation) {
            this.articulations.add(articulation);
            return this;
        }

        public Builder articulations(java.util.List<Articulation> articulations) {
            this.articulations = new java.util.ArrayList<>(articulations);
            return this;
        }

        public Builder addSlur(Slur slur) {
            this.slurs.add(slur);
            return this;
        }

        public Builder slurs(java.util.List<Slur> slurs) {
            this.slurs = new java.util.ArrayList<>(slurs);
            return this;
        }

        public Builder addTuplet(Tuplet tuplet) {
            this.tuplets.add(tuplet);
            return this;
        }

        public Builder tuplets(java.util.List<Tuplet> tuplets) {
            this.tuplets = new java.util.ArrayList<>(tuplets);
            return this;
        }

        public Builder timeModification(TimeModification timeModification) {
            this.timeModification = timeModification;
            return this;
        }

        public Builder stemUp(Boolean stemUp) {
            this.stemUp = stemUp;
            return this;
        }

        public Builder graceNotes(java.util.List<Pitch> graceNotes) {
            this.graceNotes = new java.util.ArrayList<>(graceNotes);
            return this;
        }

        private TabPosition tabPosition;

        public Builder tabPosition(TabPosition tabPosition) {
            this.tabPosition = tabPosition;
            return this;
        }

        public Note build() {
            if (pitch == null) {
                throw new IllegalStateException("Note requires a pitch");
            }
            if (duration == null) {
                throw new IllegalStateException("Note requires a duration");
            }
            if (type == null) {
                type = NoteType.fromQuarterValue(duration.inQuarters());
            }
            return new Note(this);
        }
    }
}
