package com.sheetmusic4j.core.lilypond;

import static com.sheetmusic4j.core.lilypond.LyKeywords.ALTO;
import static com.sheetmusic4j.core.lilypond.LyKeywords.PERCUSSION;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.Ctx;
import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.CtxKind;
import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.Ev;
import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.Global;
import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.RepeatSpan;
import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.Timed;
import com.sheetmusic4j.core.lilypond.LilyPondInterpreter.TimedDirection;
import com.sheetmusic4j.core.internal.BeamRuns;
import com.sheetmusic4j.core.model.Accidental;
import com.sheetmusic4j.core.model.Attributes;
import com.sheetmusic4j.core.model.Barline;
import com.sheetmusic4j.core.model.Beam;
import com.sheetmusic4j.core.model.Chord;
import com.sheetmusic4j.core.model.Clef;
import com.sheetmusic4j.core.model.ClefSign;
import com.sheetmusic4j.core.model.Duration;
import com.sheetmusic4j.core.model.Fraction;
import com.sheetmusic4j.core.model.GroupSymbol;
import com.sheetmusic4j.core.model.KeySignature;
import com.sheetmusic4j.core.model.Measure;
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
import com.sheetmusic4j.core.model.TimeModification;
import com.sheetmusic4j.core.model.TimeSignature;
import com.sheetmusic4j.core.model.Tuplet;

/**
 * Turns an interpreted LilyPond score into parts and measures: it lays the
 * bar grid from time signatures, pickups and cadenzas, cuts notes at bar lines
 * (tying the pieces), fills each voice's gaps with invisible rests, and works
 * out what LilyPond leaves implicit - accidentals, beams, staff grouping.
 */
final class LilyPondScoreAssembler {

    private static final Fraction FOUR_FOUR = Fraction.of(4);
    private static final int MAX_DIVISIONS = 1 << 20;

    private final Global global;
    private final List<Fraction> bars;
    private final List<Fraction[]> cadenzas;
    private int divisions = 1;

    private LilyPondScoreAssembler(Global global) {
        this.global = global;
        this.cadenzas = cadenzaSpans(global);
        this.bars = barGrid();
    }

    /** Add the parts and part groups of an interpreted score to {@code score}. */
    static void assemble(LilyPondInterpreter.Result result, Score.Builder score) {
        new LilyPondScoreAssembler(result.global()).build(result.root(), score);
    }

    // ----- structure -----------------------------------------------------------------------------

    /** A part: one staff, or the staves of a piano/grand staff. */
    private static final class PartPlan {
        final Ctx owner;
        final List<Ctx> staves = new ArrayList<>();

        PartPlan(Ctx owner) {
            this.owner = owner;
        }
    }

    /** The parts of the score, and for every staff the part it belongs to. */
    private record PartPlans(List<PartPlan> parts, Map<Ctx, PartPlan> byStaff) {
    }

    private void build(Ctx root, Score.Builder score) {
        List<Ctx> order = new ArrayList<>();
        dfs(root, order);
        Map<Ctx, List<Ev>> eventsByStaff = eventsByStaff(order);
        PartPlans plans = planParts(order, eventsByStaff);
        if (plans.parts().isEmpty()) {
            return;
        }
        divisions = chooseDivisions(eventsByStaff);
        Map<PartPlan, List<Timed<MusicElement>>> markings = markingsByPart(order, plans);
        int index = 0;
        for (PartPlan plan : plans.parts()) {
            index++;
            score.addPart(buildPart(plan, "P" + index, eventsByStaff, markings.get(plan)));
        }
        addPartGroups(root, plans.parts(), plans.byStaff(), score);
    }

    private static Map<Ctx, List<Ev>> eventsByStaff(List<Ctx> order) {
        Map<Ctx, List<Ev>> eventsByStaff = new IdentityHashMap<>();
        for (Ctx ctx : order) {
            if (ctx.kind != CtxKind.VOICE) {
                continue;
            }
            for (Ev ev : ctx.events) {
                Ctx staff = ev.staff != null ? ev.staff : ctx.staff;
                if (staff != null) {
                    eventsByStaff.computeIfAbsent(staff, k -> new ArrayList<>()).add(ev);
                }
            }
        }
        return eventsByStaff;
    }

    /** Parts, in context order; staves without any voice are dropped. */
    private static PartPlans planParts(List<Ctx> order, Map<Ctx, List<Ev>> eventsByStaff) {
        List<PartPlan> parts = new ArrayList<>();
        Map<Ctx, PartPlan> partByOwner = new IdentityHashMap<>();
        Map<Ctx, PartPlan> partByStaff = new IdentityHashMap<>();
        for (Ctx ctx : order) {
            boolean hasVoice = ctx.isStaff() && (ctx.children.stream().anyMatch(c -> c.kind == CtxKind.VOICE)
                    || eventsByStaff.containsKey(ctx));
            if (hasVoice) {
                PartPlan plan = partByOwner.computeIfAbsent(partOwner(ctx), owner -> {
                    PartPlan created = new PartPlan(owner);
                    parts.add(created);
                    return created;
                });
                plan.staves.add(ctx);
                partByStaff.put(ctx, plan);
            }
        }
        return new PartPlans(parts, partByStaff);
    }

    /** A staff is its own part, unless it sits in a piano staff that is one instrument. */
    private static Ctx partOwner(Ctx staff) {
        for (Ctx c = staff.parent; c != null; c = c.parent) {
            if (c.kind == CtxKind.PIANO_STAFF) {
                return isInstrumentGroup(c) ? staff : c;
            }
        }
        return staff;
    }

    /** Exact divisions for every time and length that occurs. */
    private int chooseDivisions(Map<Ctx, List<Ev>> eventsByStaff) {
        long lcm = 1;
        for (Fraction b : bars) {
            lcm = lcm(lcm, b.denominator());
        }
        for (List<Ev> events : eventsByStaff.values()) {
            for (Ev ev : events) {
                lcm = lcm(lcm, ev.start.denominator());
                lcm = lcm(lcm, ev.length.denominator());
                // Decomposed pieces of a tuplet note need its own denominators.
                lcm = lcm(lcm, ev.length.denominator() * Math.max(1, ev.normalNotes));
            }
        }
        int chosen = Math.clamp(lcm, 1, MAX_DIVISIONS);
        return chosen % 2 != 0 && chosen * 2L <= MAX_DIVISIONS ? chosen * 2 : chosen;
    }

    /** The directions and chord symbols of each part. */
    private Map<PartPlan, List<Timed<MusicElement>>> markingsByPart(List<Ctx> order, PartPlans plans) {
        Map<PartPlan, List<Timed<MusicElement>>> markings = new IdentityHashMap<>();
        plans.parts().forEach(plan -> markings.put(plan, new ArrayList<>()));
        for (TimedDirection td : global.directions) {
            PartPlan target = td.context() == null ? plans.parts().get(0)
                    : partNear(td.context(), order, plans.byStaff(), plans.parts());
            markings.get(target).add(new Timed<>(td.time(), td.direction()));
        }
        for (Ctx ctx : order) {
            if (!ctx.harmonies.isEmpty()) {
                PartPlan target = ctx.isStaff() && plans.byStaff().containsKey(ctx) ? plans.byStaff().get(ctx)
                        : partNear(ctx, order, plans.byStaff(), plans.parts());
                ctx.harmonies.forEach(h -> markings.get(target).add(new Timed<>(h.time(), h.value())));
            }
        }
        return markings;
    }

    /**
     * A grand staff whose staves are named separately (percussion, say) is a
     * braced group of instruments rather than one instrument on several staves.
     */
    private static boolean isInstrumentGroup(Ctx ctx) {
        if (!ctx.type.contains("GrandStaff") || ctx.instrumentName != null) {
            return false;
        }
        List<Ctx> below = new ArrayList<>();
        dfs(ctx, below);
        return below.stream().anyMatch(c -> c.isStaff() && c.instrumentName != null);
    }

    private static void dfs(Ctx ctx, List<Ctx> out) {
        out.add(ctx);
        for (Ctx child : ctx.children) {
            dfs(child, out);
        }
    }

    /**
     * The part a non-staff context (chord names, dynamics, mark line) belongs
     * to: the next staff below it, or the staff above for dynamics.
     */
    private static PartPlan partNear(Ctx ctx, List<Ctx> order, Map<Ctx, PartPlan> partByStaff, List<PartPlan> parts) {
        if (ctx.isStaff() && partByStaff.containsKey(ctx)) {
            return partByStaff.get(ctx);
        }
        int at = order.indexOf(ctx);
        if (at < 0) {
            return parts.get(0);
        }
        boolean below = ctx.kind != CtxKind.DYNAMICS || ctx.type.contains("Mark") || ctx.type.equals("Engraver_group");
        if (ctx.kind == CtxKind.DYNAMICS && ctx.type.equals("Dynamics")) {
            below = false;
        }
        // The staff below it, if it belongs there; else the nearest staff above, else the nearest below.
        PartPlan found = below ? nearestPart(order, partByStaff, at + 1, 1) : null;
        found = found != null ? found : nearestPart(order, partByStaff, at - 1, -1);
        found = found != null ? found : nearestPart(order, partByStaff, at + 1, 1);
        return found != null ? found : parts.get(0);
    }

    /** The part of the first staff found from {@code from} on, stepping by {@code step}; null when none. */
    private static PartPlan nearestPart(List<Ctx> order, Map<Ctx, PartPlan> partByStaff, int from, int step) {
        for (int i = from; i >= 0 && i < order.size(); i += step) {
            PartPlan plan = partByStaff.get(order.get(i));
            if (plan != null) {
                return plan;
            }
        }
        return null;
    }

    /** Merges the event into a chord, or appends it to the first lane that is free; false when none fits. */
    private static boolean placeInLane(List<List<Ev>> lanes, Ev ev) {
        for (List<Ev> lane : lanes) {
            Ev last = lane.get(lane.size() - 1);
            if (last.start.equals(ev.start) && last.length.equals(ev.length) && last.isNote() && ev.isNote()) {
                last.absorb(ev, false);
                return true;
            }
            if (last.end().compareTo(ev.start) <= 0) {
                lane.add(ev);
                return true;
            }
        }
        return false;
    }

    private static void addPartGroups(Ctx root, List<PartPlan> parts, Map<Ctx, PartPlan> partByStaff,
                                      Score.Builder score) {
        List<Ctx> order = new ArrayList<>();
        dfs(root, order);
        int number = 0;
        for (Ctx ctx : order) {
            boolean braced = ctx.kind == CtxKind.PIANO_STAFF && isInstrumentGroup(ctx);
            int[] range = ctx.kind == CtxKind.GROUP || braced ? partRange(ctx, parts, partByStaff) : null;
            if (range != null) {
                GroupSymbol symbol = braced ? GroupSymbol.BRACE : groupSymbol(ctx.delimiter);
                boolean choir = ctx.type.contains("Choir");
                score.addPartGroup(new PartGroup(++number, range[0], range[1], symbol, !choir,
                        ctx.instrumentName, ctx.shortInstrumentName));
            }
        }
    }

    /** The first and last part below a group context, or null when it holds none. */
    private static int[] partRange(Ctx group, List<PartPlan> parts, Map<Ctx, PartPlan> partByStaff) {
        int first = Integer.MAX_VALUE;
        int last = -1;
        List<Ctx> below = new ArrayList<>();
        dfs(group, below);
        for (Ctx c : below) {
            PartPlan p = partByStaff.get(c);
            if (p != null) {
                int i = parts.indexOf(p);
                first = Math.min(first, i);
                last = Math.max(last, i);
            }
        }
        return last < 0 ? null : new int[]{first, last};
    }

    private static GroupSymbol groupSymbol(String delimiter) {
        return switch (delimiter == null ? "" : delimiter) {
            case "square" -> GroupSymbol.SQUARE;
            case "brace" -> GroupSymbol.BRACE;
            case "line" -> GroupSymbol.LINE;
            case "none" -> GroupSymbol.NONE;
            default -> GroupSymbol.BRACKET;
        };
    }

    // ----- bar grid ------------------------------------------------------------------------------

    private static List<Fraction[]> cadenzaSpans(Global g) {
        List<Fraction[]> spans = new ArrayList<>();
        Fraction start = null;
        for (Map.Entry<Fraction, Boolean> e : g.cadenza.entrySet()) {
            if (Boolean.TRUE.equals(e.getValue()) && start == null) {
                start = e.getKey();
            } else if (Boolean.FALSE.equals(e.getValue()) && start != null) {
                if (e.getKey().compareTo(start) > 0) {
                    spans.add(new Fraction[]{start, e.getKey()});
                }
                start = null;
            }
        }
        if (start != null) {
            spans.add(new Fraction[]{start, Fraction.max(g.end, start)});
        }
        return spans;
    }

    private boolean inCadenza(Fraction t) {
        for (Fraction[] span : cadenzas) {
            if (t.compareTo(span[0]) >= 0 && t.compareTo(span[1]) < 0) {
                return true;
            }
        }
        return false;
    }

    private TimeSignature timeAt(Fraction t) {
        Map.Entry<Fraction, TimeSignature> e = global.times.floorEntry(t);
        return e == null ? null : e.getValue();
    }

    /** LilyPond prints 4/4 as C and 2/2 as cut C, unless numeric time signatures are asked for. */
    private TimeSignature printed(TimeSignature time) {
        if (!global.numericTime && time.beats() == 4 && time.beatType() == 4) {
            return new TimeSignature(4, 4, TimeSignature.Symbol.COMMON);
        }
        if (!global.numericTime && time.beats() == 2 && time.beatType() == 2) {
            return new TimeSignature(2, 2, TimeSignature.Symbol.CUT);
        }
        return time;
    }

    private static Fraction measureLength(TimeSignature ts) {
        return ts == null ? FOUR_FOUR : Fraction.of(4L * ts.beats(), ts.beatType());
    }

    private List<Fraction> barGrid() {
        List<Fraction> out = new ArrayList<>();
        out.add(Fraction.ZERO);
        Fraction end = global.end;
        if (!end.isPositive()) {
            out.add(measureLength(timeAt(Fraction.ZERO)));
            return out;
        }
        List<Fraction> explicit = new ArrayList<>();
        for (Map.Entry<Fraction, String> e : global.bars.entrySet()) {
            if (!e.getValue().isEmpty() && e.getKey().isPositive() && e.getKey().compareTo(end) < 0) {
                explicit.add(e.getKey());
            }
        }
        Fraction t = Fraction.ZERO;
        Fraction carry = null;
        int guard = 0;
        while (t.compareTo(end) < 0 && guard++ < 100_000) {
            Fraction length = carry != null ? carry : measureLength(timeAt(t));
            Fraction partial = global.partials.get(t);
            if (carry == null && partial != null && partial.isPositive()) {
                length = partial;
            }
            BarEnd bar = nextBarEnd(t, length, end, explicit);
            out.addAll(bar.extra());
            out.add(bar.end());
            carry = bar.carry();
            t = bar.end();
        }
        return out;
    }

    /**
     * Where the bar starting at {@code t} ends.
     *
     * @param end      the end of the music
     * @param explicit the positions of the bar lines written in the music
     */
    private BarEnd nextBarEnd(Fraction t, Fraction length, Fraction end, List<Fraction> explicit) {
        Fraction remaining = length;
        Fraction cursor = t;
        Fraction next = null;
        Fraction carry = null;
        List<Fraction> extra = new ArrayList<>();
        for (int i = 0; i < 1000 && next == null; i++) {
            Fraction candidate = cursor.plus(remaining);
            Fraction[] cad = cadenzaFrom(cursor, candidate);
            if (cad == null) {
                next = firstChangeBefore(t, candidate);
                explicit.stream().filter(b -> b.compareTo(t) > 0 && b.compareTo(candidate) < 0).forEach(extra::add);
                continue;
            }
            // Within a cadenza the music is unmetered: the bar ends at a written bar line or after the cadenza.
            Fraction a = Fraction.max(cad[0], cursor);
            remaining = remaining.minus(a.minus(cursor));
            Fraction cut = firstBetween(explicit, Fraction.max(t, a), cad[1], t);
            if (cut != null) {
                next = cut;
                carry = remaining.isPositive() ? remaining : null;
            } else if (cad[1].compareTo(end) >= 0) {
                next = end;
            } else {
                cursor = cad[1];
            }
        }
        if (next == null || next.compareTo(t) <= 0) {
            next = t.plus(measureLength(timeAt(t)));
        }
        Fraction barEnd = next.compareTo(end) > 0 ? end : next;
        return new BarEnd(barEnd, carry, extra.stream().filter(b -> b.compareTo(barEnd) < 0).toList());
    }

    /** The bar's end: its full length, or earlier where the time signature changes. */
    private Fraction firstChangeBefore(Fraction t, Fraction candidate) {
        Fraction next = candidate;
        for (Fraction change : global.times.keySet()) {
            if (change.compareTo(t) > 0 && change.compareTo(next) < 0) {
                next = change;
            }
        }
        return next;
    }

    /** The end of a bar, the part of a bar a cadenza carries over, and bar lines written before the end. */
    private record BarEnd(Fraction end, Fraction carry, List<Fraction> extra) {
    }

    /** The first cadenza that starts in (or is running at) {@code [from, to)}. */
    private Fraction[] cadenzaFrom(Fraction from, Fraction to) {
        for (Fraction[] span : cadenzas) {
            boolean running = span[0].compareTo(from) <= 0 && span[1].compareTo(from) > 0;
            boolean starts = span[0].compareTo(from) >= 0 && span[0].compareTo(to) < 0;
            if (running || starts) {
                return span;
            }
        }
        return null;
    }

    private static Fraction firstBetween(List<Fraction> times, Fraction fromInclusive, Fraction toExclusive,
                                         Fraction after) {
        for (Fraction b : times) {
            if (b.compareTo(after) > 0 && b.compareTo(fromInclusive) >= 0 && b.compareTo(toExclusive) < 0) {
                return b;
            }
        }
        return null;
    }

    private int measureIndexAt(Fraction t) {
        int lo = 0;
        int hi = bars.size() - 2;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (bars.get(mid).compareTo(t) <= 0) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return Math.max(0, lo);
    }

    // ----- parts ---------------------------------------------------------------------------------

    /** One displayed element (or piece of a split event) before it becomes a model object. */
    private static final class Piece {
        Ev ev;
        Fraction start;
        Fraction length;
        NoteType type;
        int dots;
        boolean first;
        boolean last;
        boolean measureRest;
        boolean invisible;
        Accidental[] accidentals;
        List<Beam> beams = List.of();

        Fraction end() {
            return start.plus(length);
        }

        boolean isNote() {
            return ev != null && ev.kind == Ev.Kind.NOTE;
        }
    }

    private Part buildPart(PartPlan plan, String id, Map<Ctx, List<Ev>> eventsByStaff,
                           List<Timed<MusicElement>> markings) {
        int measureCount = bars.size() - 1;
        // pieces[staff][lane][measure]
        List<List<List<List<Piece>>>> pieces = piecesByStaff(plan, eventsByStaff, measureCount);
        for (int s = 0; s < plan.staves.size(); s++) {
            for (int m = 0; m < measureCount; m++) {
                assignAccidentals(plan.staves.get(s), pieces.get(s), m);
                for (List<List<Piece>> lane : pieces.get(s)) {
                    assignBeams(lane.get(m), m);
                }
            }
        }
        List<List<Timed<MusicElement>>> markingsByMeasure = markingsByMeasure(markings, pieces, measureCount);

        Part.Builder part = Part.builder(id);
        nameOf(plan, part);
        int firstNumber = global.firstBarNumber != null ? global.firstBarNumber : 1;
        if (global.partials.containsKey(Fraction.ZERO)) {
            firstNumber--;
        }
        PreviousSignatures previous = new PreviousSignatures();
        for (int m = 0; m < measureCount; m++) {
            part.addMeasure(buildMeasure(plan, pieces, markingsByMeasure, m, firstNumber + m, previous));
        }
        return part.build();
    }

    /** The pieces of every staff: per lane (voice), per measure, the notes and rests in it. */
    private List<List<List<List<Piece>>>> piecesByStaff(PartPlan plan, Map<Ctx, List<Ev>> eventsByStaff,
                                                        int measureCount) {
        List<List<List<List<Piece>>>> pieces = new ArrayList<>();
        for (Ctx staff : plan.staves) {
            List<List<Ev>> lanes = lanes(eventsByStaff.getOrDefault(staff, List.of()));
            if (lanes.isEmpty()) {
                lanes.add(new ArrayList<>());
            }
            List<List<List<Piece>>> staffPieces = new ArrayList<>();
            for (int lane = 0; lane < lanes.size(); lane++) {
                staffPieces.add(lanePieces(lanes.get(lane), measureCount, lane == 0));
            }
            pieces.add(staffPieces);
        }
        return pieces;
    }

    /** One lane's pieces per measure, gaps filled. */
    private List<List<Piece>> lanePieces(List<Ev> lane, int measureCount, boolean first) {
        List<List<Piece>> byMeasure = new ArrayList<>();
        for (int m = 0; m < measureCount; m++) {
            byMeasure.add(new ArrayList<>());
        }
        for (Ev ev : lane) {
            for (Piece p : piecesOf(ev)) {
                byMeasure.get(measureIndexAt(p.start)).add(p);
            }
        }
        for (int m = 0; m < measureCount; m++) {
            fillGaps(byMeasure.get(m), m, first);
        }
        return byMeasure;
    }

    /** The marks of each measure: the part's own, plus the directions written on its notes. */
    private List<List<Timed<MusicElement>>> markingsByMeasure(List<Timed<MusicElement>> markings,
            List<List<List<List<Piece>>>> pieces, int measureCount) {
        List<List<Timed<MusicElement>>> byMeasure = new ArrayList<>();
        for (int m = 0; m < measureCount; m++) {
            byMeasure.add(new ArrayList<>());
        }
        for (Timed<MusicElement> t : markings) {
            byMeasure.get(measureIndexAt(t.time())).add(t);
        }
        pieces.stream().flatMap(List::stream).flatMap(List::stream).flatMap(List::stream)
                .filter(p -> p.first && p.ev != null)
                .forEach(p -> p.ev.directions.forEach(d -> byMeasure.get(measureIndexAt(p.start))
                        .add(new Timed<>(p.start, d))));
        return byMeasure;
    }

    private void nameOf(PartPlan plan, Part.Builder part) {
        String name = plan.owner.instrumentName;
        String abbreviation = plan.owner.shortInstrumentName;
        if (name == null && plan.staves.size() == 1) {
            name = plan.staves.get(0).instrumentName;
            abbreviation = plan.staves.get(0).shortInstrumentName;
        }
        if (name == null) {
            // e.g. an instrument name that is an incipit score: show the short name.
            name = abbreviation;
        }
        if (name != null) {
            part.name(name);
        }
        if (abbreviation != null) {
            part.abbreviation(abbreviation);
        }
    }

    /** The key, time signature and clefs of the measure before, to tell what changed. */
    private static final class PreviousSignatures {
        KeySignature key;
        TimeSignature time;
        List<Clef> clefs;
    }

    private Measure buildMeasure(PartPlan plan, List<List<List<List<Piece>>>> pieces,
                                 List<List<Timed<MusicElement>>> markingsByMeasure, int m, int number,
                                 PreviousSignatures previous) {
        Fraction start = bars.get(m);
        Fraction end = bars.get(m + 1);
        Measure.Builder mb = Measure.builder(number);
        KeySignature key = keyAt(plan.staves.get(0), start);
        // Unmetered music (chant, cadenza from the start) shows no time signature.
        boolean unmetered = global.timeSignaturesHidden
                || (global.times.isEmpty() && Boolean.TRUE.equals(global.cadenza.get(Fraction.ZERO)));
        TimeSignature time = timeAt(start);
        TimeSignature effectiveTime = time == null ? TimeSignature.fourFour() : time;
        TimeSignature shownTime = unmetered ? null : printed(effectiveTime);
        List<Clef> clefs = new ArrayList<>();
        plan.staves.forEach(staff -> clefs.add(clefAt(staff, start)));
        Attributes attributes = attributes(m, key, shownTime, clefs, plan.staves.size(), previous);
        if (attributes != null) {
            mb.attributes(attributes);
        }
        previous.key = key;
        previous.time = shownTime;
        previous.clefs = clefs;

        mb.elements(measureElements(pieces, markingsByMeasure.get(m), m));
        Barline closing = closingBarline(end);
        if (closing != null) {
            mb.barline(closing);
        }
        if (opensRepeat(start)) {
            mb.leadingRepeatStart(true);
        }
        String ending = endingAt(start);
        if (ending != null) {
            mb.ending(ending);
        }
        if (m > 0 && global.breaks.contains(start)) {
            mb.forceSystemBreak(true);
        }
        return mb.build();
    }

    /** The attributes of measure {@code m}: everything in the first, only the changes after it (or null). */
    private Attributes attributes(int m, KeySignature key, TimeSignature shownTime, List<Clef> clefs,
                                  int staffCount, PreviousSignatures previous) {
        Attributes.Builder ab = Attributes.builder();
        if (m == 0) {
            ab.divisions(divisions).keySignature(key).timeSignature(shownTime).clefs(clefs);
            if (staffCount > 1) {
                ab.staves(staffCount);
            }
            return ab.build();
        }
        boolean keyChanged = !key.equals(previous.key);
        boolean timeChanged = shownTime != null && !shownTime.equals(previous.time);
        boolean clefsChanged = !clefs.equals(previous.clefs);
        if (!keyChanged && !timeChanged && !clefsChanged) {
            return null;
        }
        if (keyChanged) {
            ab.keySignature(key);
        }
        if (timeChanged) {
            ab.timeSignature(shownTime);
        }
        if (clefsChanged) {
            ab.clefs(clefs);
        }
        return ab.build();
    }

    /** The elements of a measure, staff by staff and voice by voice; the marks go with the first voice. */
    private List<MusicElement> measureElements(List<List<List<List<Piece>>>> pieces,
                                               List<Timed<MusicElement>> measureMarkings, int m) {
        List<MusicElement> elements = new ArrayList<>();
        for (int s = 0; s < pieces.size(); s++) {
            List<List<List<Piece>>> lanes = pieces.get(s);
            for (int lane = 0; lane < lanes.size(); lane++) {
                List<Timed<MusicElement>> laneMarkings = s == 0 && lane == 0
                        ? sortedMarkings(measureMarkings) : List.of();
                addLane(elements, lanes.get(lane).get(m), laneMarkings, s + 1, lane + 1);
            }
        }
        return elements;
    }

    /** The lane's elements, each preceded by the marks that fall at or before it; the rest follow the last. */
    private void addLane(List<MusicElement> elements, List<Piece> measurePieces,
                         List<Timed<MusicElement>> markings, int staff, int voice) {
        if (measurePieces.isEmpty()) {
            return;
        }
        int next = 0;
        for (Piece p : measurePieces) {
            while (next < markings.size() && markings.get(next).time().compareTo(p.start) <= 0) {
                elements.add(markings.get(next++).value());
            }
            elements.add(toElement(p, staff, voice));
        }
        while (next < markings.size()) {
            elements.add(markings.get(next++).value());
        }
    }

    private static List<Timed<MusicElement>> sortedMarkings(List<Timed<MusicElement>> markings) {
        List<Timed<MusicElement>> sorted = new ArrayList<>(markings);
        sorted.sort((a, b) -> a.time().compareTo(b.time()));
        return sorted;
    }

    /**
     * A staff's events split into lanes: one per voice, plus extra lanes for
     * events that overlap within a voice (simultaneous music in one voice).
     * Same-time, same-length notes in a voice merge into a chord.
     */
    private static List<List<Ev>> lanes(List<Ev> events) {
        Map<Ctx, List<Ev>> byVoice = new LinkedHashMap<>();
        for (Ev ev : events) {
            byVoice.computeIfAbsent(ev.voice, k -> new ArrayList<>()).add(ev);
        }
        List<List<Ev>> lanes = new ArrayList<>();
        for (List<Ev> voiceEvents : byVoice.values()) {
            List<Ev> sorted = new ArrayList<>(voiceEvents);
            sorted.sort((a, b) -> a.start.compareTo(b.start));
            List<List<Ev>> voiceLanes = new ArrayList<>();
            for (Ev ev : sorted) {
                if (!placeInLane(voiceLanes, ev)) {
                    List<Ev> lane = new ArrayList<>();
                    lane.add(ev);
                    voiceLanes.add(lane);
                }
            }
            lanes.addAll(voiceLanes);
        }
        return lanes;
    }

    /** Cut an event at bar lines, and each cut into notatable values. */
    private List<Piece> piecesOf(Ev ev) {
        List<Piece> out = new ArrayList<>();
        Fraction start = ev.start;
        Fraction end = ev.end();
        if (!end.isPositive() || !ev.length.isPositive()) {
            return out;
        }
        int m = measureIndexAt(start);
        while (start.compareTo(end) < 0 && m < bars.size() - 1) {
            Fraction segEnd = Fraction.min(end, bars.get(m + 1));
            if (segEnd.minus(start).isPositive()) {
                out.addAll(segmentPieces(ev, start, segEnd, m));
            }
            start = segEnd;
            m++;
        }
        if (!out.isEmpty()) {
            out.get(0).first = true;
            out.get(out.size() - 1).last = true;
        }
        return out;
    }

    /** The pieces of the part of an event inside measure {@code m}, from {@code start} to {@code segEnd}. */
    private List<Piece> segmentPieces(Ev ev, Fraction start, Fraction segEnd, int m) {
        Fraction segLength = segEnd.minus(start);
        Fraction measureStart = bars.get(m);
        boolean wholeEvent = start.equals(ev.start) && segEnd.equals(ev.end());
        if (ev.kind == Ev.Kind.HIDDEN) {
            return List.of(piece(ev, start, segLength, NoteType.fromQuarterValue(segLength.toDouble()), 0, true));
        }
        if (ev.kind == Ev.Kind.MEASURE_REST && start.equals(measureStart) && segEnd.equals(bars.get(m + 1))) {
            Piece p = piece(ev, start, segLength, NoteType.WHOLE, 0, false);
            p.measureRest = true;
            return List.of(p);
        }
        if (wholeEvent && !ev.retype && ev.kind != Ev.Kind.MEASURE_REST) {
            return List.of(piece(ev, start, segLength, ev.type, ev.dots, false));
        }
        // Undo the tuplet scaling to find written values, then scale each back.
        List<Piece> pieces = new ArrayList<>();
        Fraction written = segLength.times(Fraction.of(ev.actualNotes, ev.normalNotes));
        Fraction cursor = start;
        for (WrittenValue value : decompose(written)) {
            Fraction len = value.length().times(Fraction.of(ev.normalNotes, ev.actualNotes));
            pieces.add(piece(ev, cursor, len, value.type(), value.dots(), false));
            cursor = cursor.plus(len);
        }
        return pieces;
    }

    private static Piece piece(Ev ev, Fraction start, Fraction length, NoteType type, int dots, boolean invisible) {
        Piece p = new Piece();
        p.ev = ev;
        p.start = start;
        p.length = length;
        p.type = type;
        p.dots = dots;
        p.invisible = invisible;
        return p;
    }

    /** A notatable written value: a note type with up to two dots. */
    private record WrittenValue(Fraction length, NoteType type, int dots) {
    }

    /** Greedy split of a written length into note values with up to two dots. */
    private static List<WrittenValue> decompose(Fraction length) {
        List<WrittenValue> out = new ArrayList<>();
        Fraction remaining = length;
        while (remaining.isPositive() && out.size() < 16) {
            WrittenValue best = null;
            for (NoteType type : NoteType.values()) {
                for (int dots = 0; dots <= 2; dots++) {
                    Fraction len = type.quarters(dots);
                    if (len.compareTo(remaining) <= 0 && (best == null || len.compareTo(best.length()) > 0)) {
                        best = new WrittenValue(len, type, dots);
                    }
                }
            }
            if (best == null) {
                out.add(new WrittenValue(remaining, NoteType.HUNDRED_TWENTY_EIGHTH, 0));
                break;
            }
            out.add(best);
            remaining = remaining.minus(best.length());
        }
        return out;
    }

    /** Fill a voice's gaps in a measure with invisible rests. */
    private void fillGaps(List<Piece> measurePieces, int m, boolean firstLane) {
        Fraction start = bars.get(m);
        Fraction end = bars.get(m + 1);
        if (measurePieces.isEmpty()) {
            if (firstLane) {
                measurePieces.add(gap(start, end.minus(start)));
            }
            return;
        }
        measurePieces.sort((a, b) -> a.start.compareTo(b.start));
        List<Piece> filled = new ArrayList<>();
        Fraction cursor = start;
        for (Piece p : measurePieces) {
            if (p.start.compareTo(cursor) > 0) {
                filled.add(gap(cursor, p.start.minus(cursor)));
            }
            filled.add(p);
            cursor = Fraction.max(cursor, p.end());
        }
        if (cursor.compareTo(end) < 0) {
            filled.add(gap(cursor, end.minus(cursor)));
        }
        measurePieces.clear();
        measurePieces.addAll(filled);
    }

    private static Piece gap(Fraction start, Fraction length) {
        Piece p = new Piece();
        p.start = start;
        p.length = length;
        p.type = NoteType.fromQuarterValue(length.toDouble());
        p.invisible = true;
        p.first = true;
        p.last = true;
        return p;
    }

    // ----- accidentals and beams -----------------------------------------------------------------

    /**
     * LilyPond's default accidental rule: an accidental is shown when a
     * note's alteration differs from what the key signature, or an earlier
     * note on the same staff line in this measure, implies.
     */
    private void assignAccidentals(Ctx staff, List<List<List<Piece>>> lanes, int m) {
        List<Piece> notes = new ArrayList<>();
        for (List<List<Piece>> lane : lanes) {
            for (Piece p : lane.get(m)) {
                if (p.isNote() && !p.invisible) {
                    notes.add(p);
                }
            }
        }
        notes.sort((a, b) -> a.start.compareTo(b.start));
        KeySignature key = keyAt(staff, bars.get(m));
        Map<Integer, Integer> state = new HashMap<>();
        for (Piece p : notes) {
            assignPieceAccidentals(p, key, state);
        }
    }

    /** Shows an accidental on each pitch that differs from the key or an earlier note on its line. */
    private static void assignPieceAccidentals(Piece p, KeySignature key, Map<Integer, Integer> state) {
        Ev ev = p.ev;
        p.accidentals = new Accidental[ev.pitches.size()];
        for (int i = 0; i < ev.pitches.size(); i++) {
            Pitch pitch = ev.pitches.get(i);
            boolean continuation = !p.first || (i < ev.tieStop.length && ev.tieStop[i]);
            if (continuation) {
                continue;
            }
            int line = pitch.diatonicStepNumber();
            int expected = state.getOrDefault(line, key.alter(pitch.step()));
            boolean forced = i < ev.forcedAccidental.size() && ev.forcedAccidental.get(i);
            if (pitch.alter() != expected || forced) {
                p.accidentals[i] = Accidental.fromAlter(pitch.alter());
                state.put(line, pitch.alter());
            }
        }
    }

    private static boolean beamable(Piece p) {
        return p.isNote() && !p.invisible && !p.measureRest
                && p.type.ordinal() >= NoteType.EIGHTH.ordinal();
    }

    /** Beam one voice's pieces in one measure: explicit [ ] first, then automatic by beat. */
    private void assignBeams(List<Piece> measurePieces, int m) {
        BeamGrouping grouping = new BeamGrouping();
        for (Piece p : measurePieces) {
            groupPiece(p, m, grouping);
        }
        closeGroup(grouping.auto, grouping.groups);
        if (grouping.manual != null) {
            closeGroup(grouping.manual, grouping.groups);
        }
        mergeEighthGroups(grouping.groups, m);
        for (List<Piece> group : grouping.groups) {
            applyBeams(group);
        }
    }

    /** The beam groups found so far in a measure: the one an explicit [ is open on, and the automatic one. */
    private static final class BeamGrouping {
        final List<List<Piece>> groups = new ArrayList<>();
        final List<Piece> auto = new ArrayList<>();
        List<Piece> manual;
        int autoWindow = Integer.MIN_VALUE;
    }

    private void groupPiece(Piece p, int m, BeamGrouping g) {
        Ev ev = p.ev;
        if (g.manual == null && p.first && ev != null && ev.beamStart && beamable(p)) {
            closeGroup(g.auto, g.groups);
            g.manual = new ArrayList<>();
        }
        if (g.manual != null) {
            if (beamable(p)) {
                g.manual.add(p);
            }
            if (ev != null && p.last && ev.beamEnd) {
                closeGroup(g.manual, g.groups);
                g.manual = null;
            }
            return;
        }
        boolean autoOk = beamable(p) && ev.autoBeam && !inCadenza(p.start);
        int window = autoOk ? beatWindow(p.start, m) : Integer.MIN_VALUE;
        if (!autoOk || window != g.autoWindow) {
            closeGroup(g.auto, g.groups);
            g.autoWindow = window;
        }
        if (autoOk) {
            g.auto.add(p);
        }
    }

    private static void closeGroup(List<Piece> group, List<List<Piece>> groups) {
        if (group.size() >= 2) {
            groups.add(new ArrayList<>(group));
        }
        group.clear();
    }

    /** The beat-group index of a moment within its measure, for automatic beaming. */
    private int beatWindow(Fraction t, int m) {
        Fraction offset = metricOffset(t, m);
        TimeSignature ts = timeAt(bars.get(m));
        Fraction[] structure = beatStructure(ts);
        Fraction cursor = Fraction.ZERO;
        int index = 0;
        while (index < 512) {
            Fraction len = structure[index % structure.length];
            cursor = cursor.plus(len);
            if (offset.compareTo(cursor) < 0) {
                return index;
            }
            index++;
        }
        return index;
    }

    /** Position within the (metric) measure: a pickup measure starts part-way through. */
    private Fraction metricOffset(Fraction t, int m) {
        Fraction start = bars.get(m);
        Fraction end = bars.get(m + 1);
        Fraction full = measureLength(timeAt(start));
        Fraction actual = end.minus(start);
        Fraction offset = t.minus(start);
        if (m == 0 && actual.compareTo(full) < 0 && global.partials.containsKey(Fraction.ZERO)) {
            offset = offset.plus(full.minus(actual));
        }
        return offset;
    }

    /** Beat lengths (in quarters) used to group beams, following LilyPond's defaults. */
    private static Fraction[] beatStructure(TimeSignature ts) {
        int beats = ts == null ? 4 : ts.beats();
        int beatType = ts == null ? 4 : ts.beatType();
        Fraction unit = Fraction.of(4, beatType);
        if (beatType >= 8 && beats % 3 == 0 && beats > 3) {
            return new Fraction[]{unit.times(3)};
        }
        if (beatType >= 8 && beats == 5) {
            return new Fraction[]{unit.times(3), unit.times(2)};
        }
        if (beatType >= 8 && beats == 7) {
            return new Fraction[]{unit.times(2), unit.times(2), unit.times(3)};
        }
        if (beatType >= 8) {
            return new Fraction[]{unit.times(beats <= 3 ? beats : 2)};
        }
        return new Fraction[]{unit};
    }

    /**
     * LilyPond beams plain eighths across beats: in 4/4 and 2/2 by half bar,
     * in 3/4 and 2/4 by whole bar. Adjacent beat groups of only eighths merge.
     */
    private void mergeEighthGroups(List<List<Piece>> groups, int m) {
        TimeSignature ts = timeAt(bars.get(m));
        int beats = ts == null ? 4 : ts.beats();
        int beatType = ts == null ? 4 : ts.beatType();
        Fraction span;
        if ((beats == 4 && beatType == 4) || (beats == 2 && beatType == 2)) {
            span = Fraction.of(2);
        } else if ((beats == 3 || beats == 2) && beatType == 4) {
            span = Fraction.of(beats);
        } else {
            return;
        }
        int i = 0;
        while (i + 1 < groups.size()) {
            if (mergesWithNext(groups.get(i), groups.get(i + 1), span, m)) {
                groups.get(i).addAll(groups.remove(i + 1));
            } else {
                i++;
            }
        }
    }

    /** Whether two adjacent groups are contiguous plain eighths within one span. */
    private boolean mergesWithNext(List<Piece> a, List<Piece> b, Fraction span, int m) {
        boolean contiguous = a.get(a.size() - 1).end().equals(b.get(0).start);
        if (!contiguous || !allPlainEighths(a) || !allPlainEighths(b)) {
            return false;
        }
        Fraction startA = metricOffset(a.get(0).start, m);
        Fraction endB = metricOffset(b.get(b.size() - 1).end(), m);
        return floorDiv(startA, span) == floorDiv(endB.minus(Fraction.of(1, 1000)), span);
    }

    private static long floorDiv(Fraction value, Fraction unit) {
        return Math.floorDiv(value.numerator() * unit.denominator(), value.denominator() * unit.numerator());
    }

    private static boolean allPlainEighths(List<Piece> group) {
        for (Piece p : group) {
            if (p.type != NoteType.EIGHTH || p.dots != 0 || p.ev.actualNotes != p.ev.normalNotes) {
                return false;
            }
        }
        return true;
    }

    private static void applyBeams(List<Piece> group) {
        int[] levels = group.stream().mapToInt(p -> p.type.ordinal() - NoteType.EIGHTH.ordinal() + 1).toArray();
        List<List<Beam>> beams = BeamRuns.of(levels);
        for (int i = 0; i < group.size(); i++) {
            group.get(i).beams = beams.get(i);
        }
    }

    // ----- model elements ------------------------------------------------------------------------

    private Duration duration(Fraction quarters) {
        long value = Math.round((double) quarters.numerator() * divisions / quarters.denominator());
        return new Duration((int) Math.max(1, value), divisions);
    }

    private MusicElement toElement(Piece p, int staff, int voice) {
        Ev ev = p.ev;
        if (ev == null || p.invisible || ev.kind != Ev.Kind.NOTE) {
            return restOf(p, staff, voice);
        }
        List<Note> notes = new ArrayList<>();
        for (int i = 0; i < ev.pitches.size(); i++) {
            notes.add(noteOf(p, i, staff, voice));
        }
        return notes.size() == 1 ? notes.get(0) : new Chord(notes);
    }

    private Rest restOf(Piece p, int staff, int voice) {
        Ev ev = p.ev;
        Rest.Builder rb = Rest.builder()
                .duration(duration(p.length))
                .type(p.type)
                .dots(p.dots)
                .staff(staff)
                .voice(voice)
                .visible(!p.invisible && ev != null);
        if (ev != null && ev.actualNotes != ev.normalNotes && !p.invisible) {
            rb.timeModification(new TimeModification(ev.actualNotes, ev.normalNotes));
            tupletMarks(p).forEach(rb::addTuplet);
        }
        return rb.build();
    }

    /** The tuplet starts on the first piece of an event and the stops on its last. */
    private static List<Tuplet> tupletMarks(Piece p) {
        List<Tuplet> marks = new ArrayList<>();
        if (p.first) {
            p.ev.tuplets.stream().filter(t -> t.type() == Tuplet.Type.START).forEach(marks::add);
        }
        if (p.last) {
            p.ev.tuplets.stream().filter(t -> t.type() == Tuplet.Type.STOP).forEach(marks::add);
        }
        return marks;
    }

    /** Note {@code i} of the piece's chord; the first note carries what belongs to the chord as a whole. */
    private Note noteOf(Piece p, int i, int staff, int voice) {
        Ev ev = p.ev;
        Note.Builder nb = Note.builder()
                .pitch(ev.pitches.get(i))
                .duration(duration(p.length))
                .type(p.type)
                .dots(p.dots)
                .staff(staff)
                .voice(voice)
                .tieStart(!p.last || (i < ev.tieStart.length && ev.tieStart[i]))
                .tieStop(!p.first || (i < ev.tieStop.length && ev.tieStop[i]));
        if (p.accidentals != null && i < p.accidentals.length && p.accidentals[i] != null) {
            nb.displayedAccidental(p.accidentals[i]);
        }
        if (ev.stemUp != null) {
            nb.stemUp(ev.stemUp);
        }
        if (i == 0) {
            addChordWideMarks(nb, p);
        }
        return nb.build();
    }

    /** Beams, tuplet marks, lyrics, articulations, grace notes and slurs, written on a chord's first note. */
    private void addChordWideMarks(Note.Builder nb, Piece p) {
        Ev ev = p.ev;
        nb.beams(p.beams);
        if (ev.actualNotes != ev.normalNotes) {
            nb.timeModification(new TimeModification(ev.actualNotes, ev.normalNotes));
            tupletMarks(p).forEach(nb::addTuplet);
        }
        if (p.first) {
            nb.lyrics(ev.lyrics);
            nb.articulations(ev.articulations);
            nb.graceNotes(ev.grace);
            for (int k = 0; k < ev.slurStarts; k++) {
                nb.addSlur(new Slur(1, Slur.Type.START, Placement.DEFAULT));
            }
        }
        if (p.last) {
            for (int k = 0; k < ev.slurStops; k++) {
                nb.addSlur(new Slur(1, Slur.Type.STOP, Placement.DEFAULT));
            }
        }
    }

    // ----- attributes and bar lines --------------------------------------------------------------

    private KeySignature keyAt(Ctx staff, Fraction t) {
        Map.Entry<Fraction, KeySignature> e = staff.keys.floorEntry(t);
        if (e != null) {
            return e.getValue();
        }
        e = global.keys.floorEntry(t);
        return e == null ? KeySignature.cMajor() : e.getValue();
    }

    private static Clef clefAt(Ctx staff, Fraction t) {
        Map.Entry<Fraction, String> e = staff.clefs.floorEntry(t);
        return e == null ? Clef.treble() : clefFromName(e.getValue());
    }

    /** Map a LilyPond clef name (e.g. {@code "treble"}, {@code "bass_8"}) to a {@link Clef}. */
    static Clef clefFromName(String name) {
        if (name == null) {
            return Clef.treble();
        }
        String full = name.trim().toLowerCase(Locale.ROOT);
        java.util.regex.Matcher octave = java.util.regex.Pattern.compile("([_^])\\(?(8|15)\\)?$").matcher(full);
        int octaveChange = 0;
        if (octave.find()) {
            octaveChange = (octave.group(2).equals("15") ? 2 : 1) * (octave.group(1).equals("_") ? -1 : 1);
        }
        String lc = octave.replaceAll("");
        Clef named = switch (lc) {
            case "treble", "violin", "g", "g2", "gg" -> Clef.treble();
            case "french" -> new Clef(ClefSign.G, 1);
            case "soprano" -> new Clef(ClefSign.C, 1);
            case "mezzosoprano" -> new Clef(ClefSign.C, 2);
            case ALTO, "c" -> new Clef(ClefSign.C, 3);
            case "tenor" -> new Clef(ClefSign.C, 4);
            case "baritone" -> new Clef(ClefSign.C, 5);
            case "varbaritone" -> new Clef(ClefSign.F, 3);
            case "bass", "f" -> Clef.bass();
            case "subbass" -> new Clef(ClefSign.F, 5);
            case PERCUSSION -> new Clef(ClefSign.PERCUSSION, 3);
            case "tab", "moderntab" -> new Clef(ClefSign.TAB, 3);
            default -> null;
        };
        if (named != null) {
            return octaveChange == 0 ? named : new Clef(named.sign(), named.line(), octaveChange);
        }
        // Ancient clefs: "vaticana-do3", "mensural-c2", "petrucci-f3", ...
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(do|fa|sol|c|f|g)(\\d)").matcher(lc);
        if (matcher.find()) {
            int line = Integer.parseInt(matcher.group(2));
            ClefSign sign = switch (matcher.group(1)) {
                case "do", "c" -> ClefSign.C;
                case "fa", "f" -> ClefSign.F;
                default -> ClefSign.G;
            };
            return new Clef(sign, Math.clamp(line, 1, 5));
        }
        return Clef.treble();
    }

    private Barline closingBarline(Fraction end) {
        Barline.Style style = null;
        Barline.Repeat repeat = Barline.Repeat.NONE;
        String bar = global.bars.get(end);
        if (bar != null) {
            switch (bar) {
                case "||" -> style = Barline.Style.DOUBLE;
                case "|.", "|.|" -> style = Barline.Style.FINAL;
                case ".|" -> style = Barline.Style.HEAVY_LIGHT;
                case ":|.", ":|", ":|]", ":.|", ":|.|", ":||", ":..:", ":|.|:", ":|.:", ":|][|:", "::", ":.|.:" -> {
                    style = Barline.Style.FINAL;
                    repeat = Barline.Repeat.BACKWARD;
                }
                default -> {
                    // Other values need no handling.
                }
            }
        }
        for (RepeatSpan r : global.repeats) {
            if (r.alternatives().isEmpty() ? r.end().equals(end) : endsNonFinalAlternative(r, end)) {
                style = Barline.Style.FINAL;
                repeat = Barline.Repeat.BACKWARD;
            }
        }
        return style == null ? null : new Barline(style, repeat);
    }

    private static boolean endsNonFinalAlternative(RepeatSpan r, Fraction end) {
        List<Fraction[]> alts = r.alternatives();
        for (int i = 0; i < alts.size() - 1; i++) {
            if (alts.get(i)[1].equals(end)) {
                return true;
            }
        }
        return false;
    }

    private boolean opensRepeat(Fraction start) {
        String bar = global.bars.get(start);
        if (bar != null && (bar.endsWith("|:") || bar.equals(".|:") || bar.equals(":..:") || bar.equals("::")
                || bar.equals(":|.:") || bar.equals(":.|.:") || bar.equals("|:."))) {
            return true;
        }
        for (RepeatSpan r : global.repeats) {
            if (r.start().equals(start) && start.isPositive()) {
                return true;
            }
        }
        return false;
    }

    private String endingAt(Fraction start) {
        for (RepeatSpan r : global.repeats) {
            List<Fraction[]> alts = r.alternatives();
            for (int i = 0; i < alts.size(); i++) {
                Fraction[] span = alts.get(i);
                if (start.compareTo(span[0]) >= 0 && start.compareTo(span[1]) < 0) {
                    return endingLabel(i, Math.max(0, r.count() - alts.size()));
                }
            }
        }
        return null;
    }

    /** "1, 2." for the first alternative that covers several repeats, else the number of the alternative. */
    private static String endingLabel(int alternative, int extra) {
        if (alternative != 0 || extra <= 0) {
            return (alternative + 1 + extra) + ".";
        }
        StringBuilder label = new StringBuilder();
        for (int k = 1; k <= extra + 1; k++) {
            label.append(k).append(k <= extra ? ", " : ".");
        }
        return label.toString();
    }

    private static long lcm(long a, long b) {
        if (a == 0 || b == 0) {
            return Math.max(a, b);
        }
        long g = gcd(a, b);
        long result = a / g * b;
        return result > MAX_DIVISIONS ? a : result;
    }

    private static long gcd(long a, long b) {
        while (b != 0) {
            long t = a % b;
            a = b;
            b = t;
        }
        return Math.abs(a);
    }
}
