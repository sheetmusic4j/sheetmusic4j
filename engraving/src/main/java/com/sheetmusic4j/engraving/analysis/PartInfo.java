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

    private PartInfo(Part part, int staveCount, int tabStrings,
                     Clef[][] clefs, KeySignature[] keys, TimeSignature[] times,
                     int lyricVerses,
                     boolean[] hasDirectionsAbovePerMeasure,
                     boolean hasDirectionsBelow,
                     boolean[] hasHarmonyPerMeasure,
                     MeasureTiming[] timings) {
        this.part = part;
        this.staveCount = staveCount;
        this.tabStrings = tabStrings;
        this.clefsPerMeasure = clefs;
        this.keyPerMeasure = keys;
        this.timePerMeasure = times;
        this.lyricVerses = lyricVerses;
        this.hasDirectionsAbovePerMeasure = hasDirectionsAbovePerMeasure;
        this.hasDirectionsBelow = hasDirectionsBelow;
        this.hasHarmonyPerMeasure = hasHarmonyPerMeasure;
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
        if (previous == null) {
            return current != null;
        }
        if (current == null) {
            return false;
        }
        return previous.beats() != current.beats() || previous.beatType() != current.beatType();
    }

    /**
     * Analyse a part. Directions, chord symbols and lyrics whose category is
     * not {@code visible} are ignored, so no room is reserved for them.
     */
    public static PartInfo of(Part part, Predicate<MarkingCategory> visible) {
        int staveCount = determineStaveCount(part);
        List<Clef> defaults = defaultClefsFor(part, staveCount);

        int n = part.measures().size();
        Clef[][] clefs = new Clef[n][staveCount];
        KeySignature[] keys = new KeySignature[n];
        TimeSignature[] times = new TimeSignature[n];

        Clef[] currentClefs = new Clef[staveCount];
        for (int i = 0; i < staveCount; i++) {
            currentClefs[i] = defaults.get(i);
        }
        KeySignature currentKey = KeySignature.cMajor();
        TimeSignature currentTime = null;

        for (int idx = 0; idx < n; idx++) {
            Measure measure = part.measures().get(idx);
            if (measure.attributes().isPresent()) {
                Attributes a = measure.attributes().get();
                if (!a.clefs().isEmpty()) {
                    for (int i = 0; i < staveCount; i++) {
                        if (i < a.clefs().size()) {
                            currentClefs[i] = a.clefs().get(i);
                        } else if (a.clef().isPresent()) {
                            currentClefs[i] = a.clef().get();
                        }
                    }
                } else if (a.clef().isPresent()) {
                    for (int i = 0; i < staveCount; i++) {
                        currentClefs[i] = a.clef().get();
                    }
                }
                if (a.keySignature().isPresent()) {
                    currentKey = a.keySignature().get();
                }
                if (a.timeSignature().isPresent()) {
                    currentTime = a.timeSignature().get();
                }
            }
            for (int i = 0; i < staveCount; i++) {
                clefs[idx][i] = currentClefs[i];
            }
            keys[idx] = currentKey;
            times[idx] = currentTime;
        }
        MeasureTiming[] timings = new MeasureTiming[n];
        for (int idx = 0; idx < n; idx++) {
            timings[idx] = MeasureTiming.of(part.measures().get(idx));
        }
        boolean[] aboveMask = new boolean[n];
        boolean belowAny = false;
        boolean[] harmonyMask = new boolean[n];
        for (int idx = 0; idx < n; idx++) {
            Measure measure = part.measures().get(idx);
            for (MusicElement element : measure.elements()) {
                if (element instanceof Direction direction
                        && visible.test(ScoreAnalysis.categoryOf(direction.type()))) {
                    Placement resolved = ScoreAnalysis.resolvedPlacement(direction);
                    if (resolved == Placement.ABOVE) {
                        // Words ending a bar with chord symbols share their row and need no room of their own.
                        aboveMask[idx] |= !(closesBarWithChords(measure, element, visible)
                                && direction.type() instanceof DirectionType.Words);
                    } else if (resolved == Placement.BELOW) {
                        belowAny = true;
                    }
                } else if (element instanceof Harmony && visible.test(MarkingCategory.CHORD_SYMBOL)) {
                    harmonyMask[idx] = true;
                }
            }
        }
        return new PartInfo(part, staveCount,
                visible.test(MarkingCategory.TABLATURE) ? part.tabStrings() : 0, clefs, keys, times,
                visible.test(MarkingCategory.LYRIC) ? countLyricVerses(part) : 0,
                aboveMask, belowAny, harmonyMask, timings);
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
