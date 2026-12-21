package com.sheetmusic4j.engraving.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.DirectionType;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Lyric;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MeasureTiming;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Placement;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;

/**
 * Per-part immutable metadata plus a per-measure trace of the clef/key/time
 * signature state (the state effective from that measure onwards).
 */
public final class PartInfo {
    private final Part part;
    private final int staveCount;
    private final int tabStrings;
    private final Clef[][] clefsPerMeasure; // [measureIndex][staffIndex]
    private final KeySignature[] keyPerMeasure;
    private final TimeSignature[] timePerMeasure;
    private final int lyricVerses;
    private final boolean[] hasDirectionsAbovePerMeasure;
    private final boolean hasDirectionsBelow;
    private final boolean[] hasHarmonyPerMeasure;
    private final MeasureTiming[] timings;

    /** The clef, key and time signature in force at every measure. */
    private static final class Notation {
        private final Clef[][] clefs;
        private final KeySignature[] keys;
        private final TimeSignature[] times;

        Notation(Clef[][] clefs, KeySignature[] keys, TimeSignature[] times) {
            this.clefs = clefs;
            this.keys = keys;
            this.times = times;
        }

        Clef[][] clefs() {
            return clefs;
        }

        KeySignature[] keys() {
            return keys;
        }

        TimeSignature[] times() {
            return times;
        }
    }

    /** Which measures need room for directions above the staff and chord symbols, and whether any go below. */
    private static final class Markings {
        private final boolean[] directionsAbove;
        private final boolean directionsBelow;
        private final boolean[] harmony;

        Markings(boolean[] directionsAbove, boolean directionsBelow, boolean[] harmony) {
            this.directionsAbove = directionsAbove;
            this.directionsBelow = directionsBelow;
            this.harmony = harmony;
        }

        boolean[] directionsAbove() {
            return directionsAbove;
        }

        boolean directionsBelow() {
            return directionsBelow;
        }

        boolean[] harmony() {
            return harmony;
        }
    }

    private PartInfo(Part part, int staveCount, int tabStrings, Notation notation, int lyricVerses,
                     Markings markings, MeasureTiming[] timings) {
        this.part = part;
        this.staveCount = staveCount;
        this.tabStrings = tabStrings;
        this.clefsPerMeasure = notation.clefs();
        this.keyPerMeasure = notation.keys();
        this.timePerMeasure = notation.times();
        this.lyricVerses = lyricVerses;
        this.hasDirectionsAbovePerMeasure = markings.directionsAbove();
        this.hasDirectionsBelow = markings.directionsBelow();
        this.hasHarmonyPerMeasure = markings.harmony();
        this.timings = timings;
    }

    /**
     * Onsets of the elements of measure {@code measureIdx}, see
     * {@link MeasureTiming}.
     */
    public MeasureTiming timing(int measureIdx) {
        return timings[measureIdx];
    }

    public boolean hasLyrics() {
        return lyricVerses > 0;
    }

    /** How many rows of lyrics the part needs. */
    public int lyricVerses() {
        return lyricVerses;
    }

    public boolean hasDirectionsBelow() {
        return hasDirectionsBelow;
    }

    public boolean hasDirectionsAboveInRange(int start, int endExclusive) {
        int upper = Math.min(endExclusive, hasDirectionsAbovePerMeasure.length);
        for (int i = Math.max(0, start); i < upper; i++) {
            if (hasDirectionsAbovePerMeasure[i]) {
                return true;
            }
        }
        return false;
    }

    public boolean hasHarmonyInRange(int start, int endExclusive) {
        int upper = Math.min(endExclusive, hasHarmonyPerMeasure.length);
        for (int i = Math.max(0, start); i < upper; i++) {
            if (hasHarmonyPerMeasure[i]) {
                return true;
            }
        }
        return false;
    }

    public Part part() {
        return part;
    }

    public List<Measure> measures() {
        return part.measures();
    }

    /** The strings of the tablature staff drawn under the part, or {@code 0} without one. */
    public int tabStrings() {
        return tabStrings;
    }

    public int staveCount() {
        return staveCount;
    }

    public Clef clefAt(int measureIdx, int staffIdx) {
        if (clefsPerMeasure.length == 0) {
            return Clef.treble();
        }
        int m = Math.min(measureIdx, clefsPerMeasure.length - 1);
        return clefsPerMeasure[m][Math.min(staffIdx, staveCount - 1)];
    }

    public KeySignature keyAt(int measureIdx) {
        if (keyPerMeasure.length == 0) {
            return KeySignature.cMajor();
        }
        return keyPerMeasure[Math.min(measureIdx, keyPerMeasure.length - 1)];
    }

    public TimeSignature timeAt(int measureIdx) {
        if (timePerMeasure.length == 0) {
            return null;
        }
        return timePerMeasure[Math.min(measureIdx, timePerMeasure.length - 1)];
    }

    /** Whether the key at {@code measureIdx} differs from the one of the previous measure. */
    public boolean keyChangedAt(int measureIdx) {
        return measureIdx > 0 && keyAt(measureIdx).fifths() != keyAt(measureIdx - 1).fifths();
    }

    /**
     * Whether the time signature effective at {@code measureIdx} differs
     * from the one effective at the previous measure. Used to decide
     * whether to re-emit the time signature at the start of a new system.
     */
    public boolean timeChangedAt(int measureIdx) {
        if (measureIdx <= 0 || timePerMeasure.length == 0) {
            return timeAt(measureIdx) != null;
        }
        TimeSignature previous = timePerMeasure[Math.min(measureIdx - 1, timePerMeasure.length - 1)];
        TimeSignature current = timeAt(measureIdx);
        if (previous == null || current == null) {
            return previous == null && current != null;
        }
        return previous.beats() != current.beats() || previous.beatType() != current.beatType();
    }

    /**
     * Analyses a part. Directions, chord symbols and lyrics whose category is not {@code visible} are ignored, so
     * no room is reserved for them.
     */
    public static PartInfo of(Part part, Predicate<MarkingCategory> visible) {
        int staveCount = determineStaveCount(part);
        MeasureTiming[] timings = part.measures().stream().map(MeasureTiming::of).toArray(MeasureTiming[]::new);
        return new PartInfo(part, staveCount,
                visible.test(MarkingCategory.TABLATURE) ? part.tabStrings() : 0,
                trackNotation(part, staveCount), visible.test(MarkingCategory.LYRIC) ? countLyricVerses(part) : 0,
                scanMarkings(part, visible), timings);
    }

    private static Notation trackNotation(Part part, int staveCount) {
        int n = part.measures().size();
        Clef[][] clefs = new Clef[n][];
        KeySignature[] keys = new KeySignature[n];
        TimeSignature[] times = new TimeSignature[n];
        Clef[] currentClefs = defaultClefsFor(part, staveCount).toArray(new Clef[0]);
        KeySignature currentKey = KeySignature.cMajor();
        TimeSignature currentTime = null;
        for (int idx = 0; idx < n; idx++) {
            Attributes a = part.measures().get(idx).attributes().orElse(null);
            if (a != null) {
                applyClefs(a, currentClefs);
                currentKey = a.keySignature().orElse(currentKey);
                currentTime = a.timeSignature().orElse(currentTime);
            }
            clefs[idx] = currentClefs.clone();
            keys[idx] = currentKey;
            times[idx] = currentTime;
        }
        return new Notation(clefs, keys, times);
    }

    /** A clef list sets the clefs of its staves; a lone clef, or one for a missing staff, sets the rest. */
    private static void applyClefs(Attributes a, Clef[] current) {
        List<Clef> listed = a.clefs();
        for (int i = 0; i < current.length; i++) {
            if (i < listed.size()) {
                current[i] = listed.get(i);
            } else if (a.clef().isPresent()) {
                current[i] = a.clef().get();
            }
        }
    }

    private static Markings scanMarkings(Part part, Predicate<MarkingCategory> visible) {
        int n = part.measures().size();
        boolean[] above = new boolean[n];
        boolean[] harmony = new boolean[n];
        boolean below = false;
        for (int idx = 0; idx < n; idx++) {
            Measure measure = part.measures().get(idx);
            for (MusicElement element : measure.elements()) {
                if (element instanceof Direction direction
                        && visible.test(ScoreAnalysis.categoryOf(direction.type()))) {
                    Placement resolved = ScoreAnalysis.resolvedPlacement(direction);
                    // Words ending a bar with chord symbols share their row and need no room of their own.
                    above[idx] |= resolved == Placement.ABOVE
                            && !(closesBarWithChords(measure, element, visible)
                                    && direction.type() instanceof DirectionType.Words);
                    below |= resolved == Placement.BELOW;
                } else if (element instanceof Harmony && visible.test(MarkingCategory.CHORD_SYMBOL)) {
                    harmony[idx] = true;
                }
            }
        }
        return new Markings(above, below, harmony);
    }

    /** Whether the element follows the last note of a bar that has chord symbols. */
    private static boolean closesBarWithChords(Measure measure, MusicElement element,
                                               Predicate<MarkingCategory> visible) {
        List<MusicElement> elements = measure.elements();
        boolean followsAll = elements.subList(elements.indexOf(element) + 1, elements.size()).stream()
                .noneMatch(MeasureTiming::isTimed);
        return followsAll && visible.test(MarkingCategory.CHORD_SYMBOL)
                && elements.stream().anyMatch(Harmony.class::isInstance);
    }

    /** The highest verse number with non-empty text on any note, or {@code 0} without lyrics. */
    private static int countLyricVerses(Part part) {
        int verses = 0;
        for (Measure measure : part.measures()) {
            for (MusicElement element : measure.elements()) {
                Note note = ScoreAnalysis.lyricCarrier(element);
                if (note == null) {
                    continue;
                }
                for (Lyric lyric : note.lyrics()) {
                    if (!lyric.text().isEmpty()) {
                        verses = Math.max(verses, lyric.verse());
                    }
                }
            }
        }
        return verses;
    }

    /**
     * Number of staves declared by the first measure of the part that carries an
     * {@code Attributes#staves()} value.
     */
    private static int determineStaveCount(Part part) {
        for (Measure measure : part.measures()) {
            if (measure.attributes().isPresent()) {
                Attributes attr = measure.attributes().get();
                if (attr.staves().isPresent()) {
                    return Math.max(1, attr.staves().get());
                }
            }
        }
        return 1;
    }

    /**
     * Initial clef per staff, taken from the first measure's clef list when
     * available and falling back to standard treble/bass grand-staff defaults.
     */
    private static List<Clef> defaultClefsFor(Part part, int staveCount) {
        for (Measure measure : part.measures()) {
            if (measure.attributes().isPresent()) {
                Attributes attr = measure.attributes().get();
                if (!attr.clefs().isEmpty()) {
                    List<Clef> clefs = new ArrayList<>(staveCount);
                    for (int i = 0; i < staveCount; i++) {
                        if (i < attr.clefs().size()) {
                            clefs.add(attr.clefs().get(i));
                        } else {
                            clefs.add(i == 0 ? Clef.treble() : Clef.bass());
                        }
                    }
                    return clefs;
                }
            }
        }
        List<Clef> defaults = new ArrayList<>(staveCount);
        for (int i = 0; i < staveCount; i++) {
            defaults.add(i == 0 ? Clef.treble() : Clef.bass());
        }
        return defaults;
    }
}
