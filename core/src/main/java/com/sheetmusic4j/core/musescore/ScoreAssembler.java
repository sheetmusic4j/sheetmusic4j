package com.sheetmusic4j.core.musescore;

import static com.sheetmusic4j.core.musescore.MuseXml.child;
import static com.sheetmusic4j.core.musescore.MuseXml.children;
import static com.sheetmusic4j.core.musescore.MuseXml.firstNonBlank;
import static com.sheetmusic4j.core.musescore.MuseXml.fraction;
import static com.sheetmusic4j.core.musescore.MuseXml.intOr;
import static com.sheetmusic4j.core.musescore.MuseXml.text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.w3c.dom.Element;

import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.core.model.TimeSignature;

/** Builds the model {@link Score} from the {@code <Score>} element: its parts, each with its staves. */
final class ScoreAssembler {

    private static final int DEFAULT_DIVISIONS = 480;

    private final Element score;
    private final VoiceParser voiceParser = new VoiceParser();
    private final MeasureAssembler measureAssembler;

    ScoreAssembler(Element score) {
        this.score = score;
        this.measureAssembler = new MeasureAssembler(Math.max(1, intOr(text(score, "Division"), DEFAULT_DIVISIONS)));
    }

    Score build() {
        List<Element> parts = children(score, "Part");
        if (parts.isEmpty()) {
            throw new MuseScoreException("MuseScore score has no parts");
        }
        Score.Builder result = Score.builder();
        MuseMetadata.apply(score, result);
        // The staves of the score, in order, belong to the parts in order.
        List<List<Element>> measuresOfStaff = children(score, "Staff").stream()
                .map(staff -> children(staff, "Measure")).toList();
        int firstStaff = 0;
        for (int p = 0; p < parts.size(); p++) {
            int staves = Math.max(1, children(parts.get(p), "Staff").size());
            List<List<Element>> own = new ArrayList<>();
            for (int s = 0; s < staves; s++) {
                own.add(firstStaff + s < measuresOfStaff.size() ? measuresOfStaff.get(firstStaff + s) : List.of());
            }
            firstStaff += staves;
            result.addPart(buildPart(parts.get(p), p + 1, own, parts.size() > 1));
        }
        return result.build();
    }

    /** The key, time signature and clefs in force as the measures of a part are read. */
    private static final class Running {
        final Clef[] clefs;
        KeySignature key = KeySignature.cMajor();
        TimeSignature time = TimeSignature.fourFour();

        Running(Clef[] clefs) {
            this.clefs = clefs;
        }
    }

    private Part buildPart(Element partElement, int number, List<List<Element>> staffMeasures, boolean multiPart) {
        Element instrument = child(partElement, "Instrument");
        String name = instrument == null ? null
                : firstNonBlank(text(instrument, "longName"), text(instrument, "trackName"));
        String abbreviation = instrument == null ? null : text(instrument, "shortName");
        Part.Builder part = Part.builder("P" + number)
                .name(name != null ? name : firstNonBlank(text(partElement, "trackName"), "Part " + number))
                .abbreviation(abbreviation == null ? "" : abbreviation)
                .namePrinted(multiPart)
                .abbreviationPrinted(multiPart);

        Map<Integer, Clef> defaultClefs = instrument == null ? Map.of() : defaultClefs(instrument);
        Running running = new Running(new Clef[staffMeasures.size()]);
        for (int s = 0; s < running.clefs.length; s++) {
            running.clefs[s] = defaultClefs.getOrDefault(s + 1, Clef.treble());
        }
        int measureCount = staffMeasures.stream().mapToInt(List::size).max().orElse(0);
        for (int m = 0; m < measureCount; m++) {
            part.addMeasure(buildMeasure(m, measureCount, staffMeasures, running));
        }
        return part.build();
    }

    /** The clef of each staff (numbered from 1) the instrument starts with. */
    private static Map<Integer, Clef> defaultClefs(Element instrument) {
        Map<Integer, Clef> clefs = new HashMap<>();
        for (Element clef : children(instrument, "clef")) {
            Clef parsed = MuseValues.clefOf(clef.getTextContent().trim());
            if (parsed != null) {
                clefs.put(intOr(clef.getAttribute("staff"), 1), parsed);
            }
        }
        return clefs;
    }

    private Measure buildMeasure(int m, int measureCount,
                                                              List<List<Element>> staffMeasures, Running running) {
        List<StaffMeasure> parsed = new ArrayList<>();
        boolean clefChanged = false;
        boolean keyChanged = m == 0;
        boolean timeChanged = m == 0;
        for (int s = 0; s < staffMeasures.size(); s++) {
            List<Element> measures = staffMeasures.get(s);
            StaffMeasure staffMeasure = m < measures.size()
                    ? parseMeasure(measures.get(m), s + 1, running.time)
                    : new StaffMeasure();
            parsed.add(staffMeasure);
            if (staffMeasure.clef != null) {
                running.clefs[s] = staffMeasure.clef;
                clefChanged = true;
            }
            // The key and time signature of the first staff are those of the part.
            if (s == 0 && staffMeasure.key != null) {
                running.key = staffMeasure.key;
                keyChanged = true;
            }
            if (s == 0 && staffMeasure.time != null) {
                running.time = staffMeasure.time;
                timeChanged = true;
            }
        }
        return measureAssembler.build(m + 1, parsed,
                new MeasureAssembler.Signatures(List.of(running.clefs), running.key, running.time, clefChanged, keyChanged,
                        timeChanged),
                m == measureCount - 1);
    }

    private StaffMeasure parseMeasure(Element measure, int staff, TimeSignature time) {
        StaffMeasure result = new StaffMeasure();
        result.startRepeat = child(measure, "startRepeat") != null;
        result.endRepeat = child(measure, "endRepeat") != null;
        String len = measure.getAttribute("len");
        Fraction measureLength = len.isBlank() ? Fraction.of(time.beats(), time.beatType()) : fraction(len);
        int voiceNumber = 0;
        for (Element voice : children(measure, "voice")) {
            voiceParser.parse(voice, staff, ++voiceNumber, measureLength, result);
        }
        TimeSignature beamTime = result.time != null ? result.time : time;
        result.voices.forEach(voice -> Beaming.beam(voice.events(), beamTime));
        return result;
    }
}
