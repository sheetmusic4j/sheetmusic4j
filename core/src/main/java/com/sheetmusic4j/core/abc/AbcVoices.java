package com.sheetmusic4j.core.abc;

import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.GroupSymbol;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.PartGroup;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a tune with several {@code V:} voices. Each voice is read on its own as a single-voice tune;
 * the results are then laid on top of each other, following {@code %%score}: {@code {...}} makes one
 * part with several staves, {@code (...)} puts voices on one staff and {@code [...]} brackets parts.
 */
final class AbcVoices {

    private static final Pattern INLINE_VOICE = Pattern.compile("^\\[V:([^\\]]*)]");
    private static final Pattern NAME = Pattern.compile("\\b(?:name|nm)=(?:\"([^\"]*)\"|(\\S+))");
    private static final Pattern SCORE_TOKEN = Pattern.compile("[{}\\[\\]()]|[^\\s{}\\[\\]()|]+");
    private static final Pattern CLEF_PARAMETER = Pattern.compile("\\s*clef=\\S+");

    private static final class Voice {
        final List<String> lines = new ArrayList<>();
        Clef clef;
        String name;
    }

    /** A part to be: its staves, each a list of voice ids. */
    private record Staves(List<List<String>> staves, boolean bracketed) {
    }

    private AbcVoices() {
    }

    static boolean isLayoutDirective(String line) {
        return line.startsWith("%%score") || line.startsWith("%%staves");
    }

    static boolean isMultiVoice(List<String> tune) {
        return tune.stream().map(AbcVoices::voiceId).filter(id -> id != null).distinct().count() > 1;
    }

    private static String voiceId(String line) {
        String value = null;
        if (line.startsWith("V:")) {
            value = line.substring(2);
        } else {
            Matcher inline = INLINE_VOICE.matcher(line);
            if (inline.find()) {
                value = inline.group(1);
            }
        }
        return value == null || value.isBlank() ? null : value.trim().split("\\s+")[0];
    }

    /** A tune taken apart: its header, the lines shared by all voices, each voice's lines, the key and layout. */
    private static final class Split {
        final Map<String, Voice> voices = new LinkedHashMap<>();
        final List<String> header = new ArrayList<>();
        final List<String> shared = new ArrayList<>();
        String key = "K:C";
        String layout = "";
        private Voice current;
        private boolean body;

        void add(String line) {
            if (isLayoutDirective(line)) {
                layout = line.substring(line.indexOf(' ') + 1);
                return;
            }
            String id = voiceId(line);
            if (id != null) {
                addVoiceLine(id, line);
            } else if (!body) {
                if (line.startsWith("K:")) {
                    key = line;
                    body = true;
                } else {
                    header.add(line);
                }
            } else if (current == null) {
                shared.add(line);
            } else {
                current.lines.add(line);
            }
        }

        /** A {@code V:} line, or an inline {@code [V:]} field in the body, declares the voice and its properties. */
        private void addVoiceLine(String id, String line) {
            Voice voice = voices.computeIfAbsent(id, x -> new Voice());
            Matcher inline = INLINE_VOICE.matcher(line);
            boolean isInline = !line.startsWith("V:") && inline.find();
            String properties = isInline ? inline.group(1) : line.substring(2);
            AbcClef.parse(properties.trim().substring(id.length())).ifPresent(clef -> voice.clef = clef);
            Matcher name = NAME.matcher(properties);
            if (name.find()) {
                voice.name = name.group(name.group(1) != null ? 1 : 2);
            }
            if (body) {
                current = voice;
                if (isInline) {
                    voice.lines.add(line.substring(inline.end()));
                }
            }
        }
    }

    static void read(Score.Builder score, List<String> tune, BiConsumer<Score.Builder, List<String>> readTune) {
        Split split = new Split();
        tune.forEach(split::add);

        Map<String, Part> parts = new LinkedHashMap<>();
        for (Map.Entry<String, Voice> entry : split.voices.entrySet()) {
            Score result = readVoice(split, entry.getValue(), !parts.isEmpty(), readTune);
            if (result.parts().isEmpty()) {
                continue;
            }
            if (parts.isEmpty()) {
                result.workTitle().ifPresent(score::workTitle);
                result.movementTitle().ifPresent(score::movementTitle);
                result.creators().forEach(score::addCreator);
            }
            parts.put(entry.getKey(), result.parts().get(0));
        }
        addParts(score, split, parts);
    }

    /** One voice read as a tune of its own: the header, its clef on the key line, the shared and its own lines. */
    private static Score readVoice(Split split, Voice voice, boolean notFirst,
                                   BiConsumer<Score.Builder, List<String>> readTune) {
        List<String> lines = new ArrayList<>(split.header);
        // One tempo mark is enough, the first voice carries it.
        if (notFirst) {
            lines.removeIf(l -> l.startsWith("Q:"));
        }
        lines.add(voice.clef == null ? split.key
                : CLEF_PARAMETER.matcher(split.key).replaceAll("") + " clef=" + AbcClef.name(voice.clef));
        lines.addAll(split.shared);
        lines.addAll(voice.lines);
        Score.Builder single = Score.builder();
        readTune.accept(single, lines);
        return single.build();
    }

    /** The parts as the {@code %%score} line lays them out, with one bracket over the bracketed ones. */
    private static void addParts(Score.Builder score, Split split, Map<String, Part> parts) {
        int partIndex = 0;
        int firstBracketed = -1;
        int lastBracketed = -1;
        for (Staves staves : layout(split.layout, List.copyOf(parts.keySet()))) {
            score.addPart(merge("P" + (partIndex + 1), staves, parts, split.voices));
            if (staves.bracketed()) {
                firstBracketed = firstBracketed < 0 ? partIndex : firstBracketed;
                lastBracketed = partIndex;
            }
            partIndex++;
        }
        if (lastBracketed > firstBracketed) {
            score.addPartGroup(new PartGroup(1, firstBracketed, lastBracketed, GroupSymbol.BRACKET, true,
                    null, null));
        }
    }

    /** The parts of a {@code %%score} line; voices it does not name get a part of their own. */
    private static List<Staves> layout(String directive, List<String> ids) {
        ScoreLayout layout = new ScoreLayout(ids);
        Matcher token = SCORE_TOKEN.matcher(directive);
        while (token.find()) {
            layout.accept(token.group());
        }
        layout.remaining.forEach(id -> layout.parts.add(new Staves(List.of(List.of(id)), false)));
        return layout.parts;
    }

    /** The state while reading a {@code %%score} line: the open brace, staff and bracket. */
    private static final class ScoreLayout {
        final List<Staves> parts = new ArrayList<>();
        final List<String> remaining;
        private List<List<String>> braced;
        private List<String> staff;
        private boolean bracket;

        ScoreLayout(List<String> ids) {
            remaining = new ArrayList<>(ids);
        }

        void accept(String token) {
            switch (token) {
                case "{" -> braced = new ArrayList<>();
                case "}" -> closeBrace();
                case "[" -> bracket = true;
                case "]" -> bracket = false;
                case "(" -> staff = new ArrayList<>();
                case ")" -> closeStaff();
                default -> voice(token);
            }
        }

        private void closeBrace() {
            if (braced != null && !braced.isEmpty()) {
                parts.add(new Staves(braced, bracket));
            }
            braced = null;
        }

        private void closeStaff() {
            if (staff != null && !staff.isEmpty()) {
                addStaff(parts, braced, staff, bracket);
            }
            staff = null;
        }

        private void voice(String id) {
            if (!remaining.remove(id)) {
                return;
            }
            if (staff != null) {
                staff.add(id);
            } else {
                addStaff(parts, braced, List.of(id), bracket);
            }
        }

        private static void addStaff(List<Staves> parts, List<List<String>> braced, List<String> staff,
                                     boolean bracket) {
            if (braced != null) {
                braced.add(staff);
            } else {
                parts.add(new Staves(List.of(staff), bracket));
            }
        }
    }

    private static Part merge(String id, Staves part, Map<String, Part> parts, Map<String, Voice> voices) {
        List<List<String>> staves = part.staves();
        Part first = parts.get(staves.get(0).get(0));
        Part.Builder merged = Part.builder(id).name(voices.get(staves.get(0).get(0)).name);
        int length = staves.stream().flatMap(List::stream).mapToInt(v -> parts.get(v).measures().size())
                .max().orElse(0);
        List<Clef> clefs = new ArrayList<>();
        for (List<String> staff : staves) {
            Clef clef = voices.get(staff.get(0)).clef;
            clefs.add(clef == null ? Clef.treble() : clef);
        }
        for (int m = 0; m < length; m++) {
            merged.addMeasure(mergeMeasure(m, staves, parts, clefs));
        }
        first.postTuneText().forEach(merged::addPostTuneText);
        return merged.build();
    }

    /** Measure {@code m} of the merged part: the first voice's measure properties, every voice's elements. */
    private static Measure mergeMeasure(int m, List<List<String>> staves, Map<String, Part> parts, List<Clef> clefs) {
        Measure source = staves.stream().flatMap(List::stream)
                .filter(voice -> m < parts.get(voice).measures().size())
                .map(voice -> parts.get(voice).measures().get(m))
                .findFirst().orElseThrow();
        Measure.Builder measure = Measure.builder(source.number())
                .leadingRepeatStart(source.leadingRepeatStart())
                .forceSystemBreak(source.forceSystemBreak())
                .preferSystemBreak(source.preferSystemBreak());
        source.barline().ifPresent(measure::barline);
        source.leadingBarline().ifPresent(measure::leadingBarline);
        source.ending().ifPresent(measure::ending);
        source.sectionTitle().ifPresent(measure::sectionTitle);
        source.attributes().ifPresent(a -> measure.attributes(staves.size() == 1 ? a : grandStaff(a, clefs)));
        for (int s = 0; s < staves.size(); s++) {
            for (int v = 0; v < staves.get(s).size(); v++) {
                Part voice = parts.get(staves.get(s).get(v));
                if (m < voice.measures().size()) {
                    for (MusicElement element : voice.measures().get(m).elements()) {
                        measure.addElement(place(element, s + 1, s * 4 + v + 1));
                    }
                }
            }
        }
        return measure.build();
    }

    private static Attributes grandStaff(Attributes source, List<Clef> clefs) {
        Attributes.Builder attributes = Attributes.builder().staves(clefs.size()).clefs(clefs);
        source.divisions().ifPresent(attributes::divisions);
        source.keySignature().ifPresent(attributes::keySignature);
        source.timeSignature().ifPresent(attributes::timeSignature);
        return attributes.build();
    }

    private static MusicElement place(MusicElement element, int staff, int voice) {
        return switch (element) {
            case Note note -> place(note, staff, voice);
            case Chord chord -> new Chord(chord.notes().stream().map(n -> place(n, staff, voice)).toList());
            case Rest rest -> {
                Rest.Builder b = Rest.builder().duration(rest.duration()).type(rest.type()).dots(rest.dots())
                        .visible(rest.visible()).tuplets(rest.tuplets()).staff(staff).voice(voice);
                rest.timeModification().ifPresent(b::timeModification);
                yield b.build();
            }
            default -> element;
        };
    }

    private static Note place(Note note, int staff, int voice) {
        return AbcReader.rebuildNote(note, b -> b.staff(staff).voice(voice));
    }
}
