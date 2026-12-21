package com.sheetmusic4j.core.io;

import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.Direction;
import com.sheetmusic4j.core.model.Harmony;
import com.sheetmusic4j.core.model.Measure;
import com.sheetmusic4j.core.model.MusicElement;
import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.core.model.Part;
import com.sheetmusic4j.core.model.Rest;
import com.sheetmusic4j.core.model.Score;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Saves every sample in every writable format, loads it again and records which aspects of the music changed.
 *
 * <p>{@code roundtrip/losses.csv} holds today's losses per sample and target format, so a new loss fails the
 * build and a fixed one has to be removed from the file: run with {@code -Dsheetmusic4j.roundtrip.update=true}.
 */
class RoundTripTest {

    private static final Path LOSSES = Path.of("src", "test", "resources", "roundtrip", "losses.csv");
    private static final List<Path> ROOTS = List.of(Path.of("..", "fxdemo", "src", "test", "resources"),
            Path.of("src", "test", "resources"));
    private static final List<String> TARGETS = List.of("musicxml", "mid", "abc", "ly");
    private static final boolean UPDATE = Boolean.getBoolean("sheetmusic4j.roundtrip.update");

    private static final Map<String, String> recorded = new TreeMap<>();
    private static final Map<String, String> measured = new TreeMap<>();

    @TempDir
    static Path temp;

    @BeforeAll
    static void load() throws IOException {
        if (Files.exists(LOSSES)) {
            for (String line : Files.readAllLines(LOSSES)) {
                if (!line.startsWith("#")) {
                    int comma = line.lastIndexOf(',');
                    recorded.put(line.substring(0, comma), line.substring(comma + 1));
                }
            }
        }
    }

    /** Sample and target format. The many synthetic cases are represented by their MusicXML form. */
    static Stream<String> cases() throws IOException {
        List<String> samples = new ArrayList<>();
        for (Path root : ROOTS) {
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(f -> f.toString().matches(".*\\.(musicxml|mxl|abc|ly|mid|gp|mscz)"))
                        .filter(f -> !f.toString().matches(".*/(?:formats|realmusic|unsupported)/.*"))
                        .map(f -> f.toString().replace('\\', '/'))
                        .filter(f -> !(f.endsWith(".mxl") && Files.exists(Path.of(f.replace(".mxl", ".musicxml")))))
                        .forEach(samples::add);
            }
        }
        return samples.stream().sorted().flatMap(s -> TARGETS.stream().map(t -> s + "|" + t));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void onlyKnownAspectsAreLost(String key) {
        String[] parts = key.split("\\|");
        Score score;
        try {
            score = ScoreFile.load(Path.of(parts[0]));
        } catch (ScoreFormatException unreadable) {
            return;
        }
        String lost;
        try {
            Path written = Files.createTempFile(temp, "score", "." + parts[1]);
            ScoreFile.save(score, written);
            var before = describe(score);
            var after = describe(ScoreFile.load(written));
            lost = differences(before, after);
            if (key.contains(System.getProperty("sheetmusic4j.roundtrip.show", "-"))) {
                show(key, before, after);
            }
        } catch (IOException | RuntimeException e) {
            lost = "FAILS " + e.getClass().getSimpleName();
        }
        if (!lost.isEmpty()) {
            measured.put(key, lost);
        }
        if (!UPDATE) {
            assertEquals(recorded.getOrDefault(key, ""), lost, key);
        }
    }

    @AfterAll
    static void recordLosses() throws IOException {
        if (UPDATE) {
            Files.writeString(LOSSES, "# sample|target,aspects lost - see RoundTripTest\n" + measured.entrySet().stream()
                    .map(e -> e.getKey() + "," + e.getValue() + "\n").collect(Collectors.joining()));
        }
    }

    /** Prints the first facts that differ, for {@code -Dsheetmusic4j.roundtrip.show=<part of a case>}. */
    private static void show(String key, Map<String, List<String>> before, Map<String, List<String>> after) {
        for (String aspect : differences(before, after).split(" ")) {
            List<String> gone = new ArrayList<>(before.getOrDefault(aspect, List.of()));
            List<String> added = new ArrayList<>(after.getOrDefault(aspect, List.of()));
            after.getOrDefault(aspect, List.of()).forEach(gone::remove);
            before.getOrDefault(aspect, List.of()).forEach(added::remove);
            System.out.println(key + " " + aspect + " -" + gone.stream().limit(3).toList()
                    + " +" + added.stream().limit(3).toList());
        }
    }

    private static String differences(Map<String, List<String>> before, Map<String, List<String>> after) {
        return Stream.concat(before.keySet().stream(), after.keySet().stream())
                .distinct()
                .sorted()
                .filter(aspect -> !before.getOrDefault(aspect, List.of()).equals(after.getOrDefault(aspect, List.of())))
                .collect(Collectors.joining(" "));
    }

    /** The music as sorted lists of facts per aspect; part ids and how voices are numbered are left out. */
    private static Map<String, List<String>> describe(Score score) {
        Map<String, List<String>> facts = new TreeMap<>();
        add(facts, "title", score.workTitle().or(score::movementTitle).orElse(null));
        score.creators().forEach(c -> add(facts, "creators", c.role() + " " + c.name()));
        score.partGroups().forEach(g -> add(facts, "partGroups", g.toString()));
        int p = 0;
        for (Part part : score.parts()) {
            add(facts, "partCount", "part");
            add(facts, "partNames", part.name());
            int m = 0;
            Map<Integer, Clef> clefs = new TreeMap<>();
            Map<String, Object> signatures = new TreeMap<>();
            for (Measure measure : part.measures()) {
                String at = p + ":" + m++ + " ";
                add(facts, "measureCount", at);
                measure.attributes().ifPresent(a -> describe(facts, at, a, clefs, signatures));
                measure.barline().ifPresent(b -> add(facts, "barlines", at + b));
                measure.leadingBarline().ifPresent(b -> add(facts, "barlines", at + "start " + b));
                measure.ending().ifPresent(e -> add(facts, "endings", at + e));
                if (measure.preferSystemBreak() || measure.forceSystemBreak()) {
                    add(facts, "systemBreaks", at);
                }
                for (MusicElement element : measure.elements()) {
                    describe(facts, at, element);
                }
            }
            p++;
        }
        facts.values().forEach(list -> list.sort(null));
        return facts;
    }

    /** Clefs and signatures count where they change: a reader may or may not repeat an unchanged one. */
    private static void describe(Map<String, List<String>> facts, String at, Attributes attributes,
                                 Map<Integer, Clef> clefs, Map<String, Object> signatures) {
        attributes.keySignature().ifPresent(k -> {
            if (!Integer.valueOf(k.fifths()).equals(signatures.put("key", k.fifths()))) {
                add(facts, "key", at + k.fifths());
            }
        });
        attributes.timeSignature().ifPresent(t -> {
            if (!t.equals(signatures.put("time", t))) {
                add(facts, "time", at + t);
            }
        });
        for (int staff = 0; staff < attributes.clefs().size(); staff++) {
            Clef clef = attributes.clefs().get(staff);
            if (!clef.equals(clefs.put(staff, clef))) {
                add(facts, "clefs", at + staff + " " + clef);
            }
        }
    }

    private static void describe(Map<String, List<String>> facts, String at, MusicElement element) {
        switch (element) {
            case Note note -> describe(facts, at, note);
            case Chord chord -> chord.notes().forEach(n -> describe(facts, at, n));
            case Rest rest -> {
                if (rest.visible()) {
                    add(facts, "rests", at + quarters(rest.duration()));
                }
            }
            case Harmony harmony -> add(facts, "chordSymbols", at + harmony.displayLabel());
            case Direction direction -> add(facts, "directions", at + direction.type());
            default -> add(facts, "other", at + element);
        }
    }

    private static void describe(Map<String, List<String>> facts, String at, Note note) {
        String id = at + note.pitch();
        add(facts, "notes", id + " " + quarters(note.duration()));
        if (note.tieStart() || note.tieStop()) {
            add(facts, "ties", id + note.tieStart() + note.tieStop());
        }
        note.articulations().forEach(a -> add(facts, "articulations", id + a));
        note.slurs().forEach(s -> add(facts, "slurs", id + s.type()));
        note.beams().forEach(b -> add(facts, "beams", id + b.number() + b.state()));
        note.tuplets().forEach(t -> add(facts, "tuplets", id + t.type() + t.actualNotes() + ":" + t.normalNotes()));
        note.lyrics().forEach(l -> add(facts, "lyrics", id + l.verse() + " " + l.text() + " " + l.syllabic()));
        note.graceNotes().forEach(g -> add(facts, "graceNotes", id + g));
    }

    private static String quarters(com.sheetmusic4j.core.model.Duration duration) {
        return String.format(java.util.Locale.ROOT, "%.4f", (double) duration.value() / duration.divisions());
    }

    private static void add(Map<String, List<String>> facts, String aspect, String fact) {
        if (fact != null) {
            facts.computeIfAbsent(aspect, a -> new ArrayList<>()).add(fact);
        }
    }
}
