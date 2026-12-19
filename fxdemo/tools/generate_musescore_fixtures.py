#!/usr/bin/env python3
"""Generates the MuseScore reference fixtures used by MuseScoreComparisonTest.

For every case below a MusicXML source is written to a temporary directory and MuseScore
converts it to <name>.mscz (with the fixed style below). From that .mscz it then exports
<name>.musicxml (what Sheetmusic4J reads), <name>.pdf and <name>.png (the reference).

Usage:  python3 fxdemo/tools/generate_musescore_fixtures.py [name-substring ...]
        MSCORE=/path/to/mscore overrides the MuseScore binary.
"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

MSCORE = os.environ.get("MSCORE", "/Applications/MuseScore 4.app/Contents/MacOS/mscore")
OUT = Path(__file__).resolve().parent.parent / "src/test/resources/musescore"

# Geometry mirrors LayoutOptions.defaults() at width 1000: one staff space (1.75 mm) = 10 px,
# page 1000 px wide, 40 px left and 20 px right margin.
SPATIUM_MM = 1.75
DPI = 10 * 25.4 / SPATIUM_MM


def inch(px):
    return round(px / DPI, 5)


STYLE = {
    "pageWidth": inch(1000), "pageHeight": 11.69,
    "pagePrintableWidth": inch(940),
    "pageEvenLeftMargin": inch(40), "pageOddLeftMargin": inch(40),
    "pageEvenTopMargin": inch(40), "pageOddTopMargin": inch(40),
    "pageEvenBottomMargin": inch(40), "pageOddBottomMargin": inch(40),
    "spatium": SPATIUM_MM,
    "musicalSymbolFont": "Bravura",   # same music font as Sheetmusic4J
    "musicalTextFont": "Bravura Text",
    "showMeasureNumber": 0,
    "showFooter": 0, "showHeader": 0,
    "lastSystemFillLimit": 0,          # always justify, also the last system
    "enableIndentationOnFirstSystem": 0,
    # constant system distance, not stretched to fill the page
    "enableVerticalSpread": 0, "minSystemDistance": 8.5, "maxSystemDistance": 8.5,
}

DIV = 24
DURATIONS = {"w": (96, "whole"), "h": (48, "half"), "q": (24, "quarter"),
             "e": (12, "eighth"), "s": (6, "16th")}
CLEFS = {"treble": ("G", 2), "bass": ("F", 4), "alto": ("C", 3)}
ARTICULATIONS = {">": "accent", "'": "staccato", "-": "tenuto"}

TOKEN = re.compile(r"^(?P<grace>g:)?(?P<body><[^>]+>|[A-G](?:#|b|n)?\d|r|R)"
                   r"(?P<dur>[whqes])(?P<dot>\.)?(?P<flags>[~()>'\-^]*)(?:@(?P<lyric>\S+))?$")


def parse(voice):
    """Turns a voice string into a list of events."""
    events, tuplet, inside = [], None, []
    for tok in voice.split():
        if tok == "{3":
            tuplet, inside = 3, []
            continue
        if tok == "}":
            inside[0]["tuplet_start"] = True
            inside[-1]["tuplet_stop"] = True
            tuplet = None
            continue
        if tok.startswith("!"):
            events.append({"dynamic": tok[1:]})
            continue
        if tok in ("cresc[", "dim[", "]"):
            events.append({"wedge": {"cresc[": "crescendo", "dim[": "diminuendo", "]": "stop"}[tok]})
            continue
        m = TOKEN.match(tok)
        if not m:
            raise ValueError(f"bad token {tok!r} in {voice!r}")
        length, type_name = DURATIONS[m["dur"]]
        if m["dot"]:
            length += length // 2
        if tuplet:
            length = length * 2 // 3
        body = m["body"]
        e = {"pitches": [] if body in ("r", "R") else body.strip("<>").split(","),
             "measure_rest": body == "R", "grace": bool(m["grace"]),
             "len": 0 if m["grace"] else length, "type": type_name, "dot": bool(m["dot"]),
             "flags": m["flags"], "lyric": m["lyric"], "tuplet": tuplet}
        events.append(e)
        if tuplet:
            inside.append(e)
    return events


def assign_beams(events, beat):
    """Explicit beams: neighbouring flagged notes within one beat are joined."""
    pos, groups, group, current = 0, [], [], None
    for e in events:
        if "len" not in e or e["grace"]:
            continue
        beamable = e["type"] in ("eighth", "16th") and e["pitches"]
        key = pos // beat
        if group and (not beamable or key != current):
            groups.append(group)
            group = []
        if beamable:
            group.append(e)
            current = key
        pos += e["len"]
    groups.append(group)
    for g in groups:
        if len(g) < 2:
            continue
        for i, e in enumerate(g):
            e["beams"] = ["begin" if i == 0 else "end" if i == len(g) - 1 else "continue"]
            if e["type"] == "16th":
                prev = i > 0 and g[i - 1]["type"] == "16th"
                nxt = i < len(g) - 1 and g[i + 1]["type"] == "16th"
                e["beams"].append("continue" if prev and nxt else "begin" if nxt
                                  else "end" if prev else "backward hook" if i else "forward hook")


def note_xml(e, voice, staff, state):
    out = []
    for i, p in enumerate(e["pitches"] or [None]):
        x = ["<note>"]
        if e["grace"]:
            x.append('<grace slash="yes"/>')
        if i:
            x.append("<chord/>")
        tie_stop = p is not None and p in state["ties"]
        tie_start = p is not None and "~" in e["flags"]
        if p is None:
            x.append('<rest measure="yes"/>' if e["measure_rest"] else "<rest/>")
        else:
            step, acc, octave = re.match(r"([A-G])(#|b|n)?(\d)", p).groups()
            alter = {"#": "<alter>1</alter>", "b": "<alter>-1</alter>"}.get(acc, "")
            x.append(f"<pitch><step>{step}</step>{alter}<octave>{octave}</octave></pitch>")
        if not e["grace"]:
            x.append(f"<duration>{e['len']}</duration>")
        if tie_stop:
            x.append('<tie type="stop"/>')
        if tie_start:
            x.append('<tie type="start"/>')
        x.append(f"<voice>{voice}</voice>")
        if not e["measure_rest"]:
            x.append(f"<type>{e['type']}</type>")
        if e["dot"]:
            x.append("<dot/>")
        if e["tuplet"]:
            x.append("<time-modification><actual-notes>3</actual-notes>"
                     "<normal-notes>2</normal-notes></time-modification>")
        if staff:
            x.append(f"<staff>{staff}</staff>")
        if i == 0:
            x += [f'<beam number="{n + 1}">{v}</beam>' for n, v in enumerate(e.get("beams", []))]
        notations = []
        if tie_stop:
            notations.append('<tied type="stop"/>')
            state["ties"].discard(p)
        if tie_start:
            notations.append('<tied type="start"/>')
            state["ties"].add(p)
        if i == 0:
            if ")" in e["flags"]:
                notations.append('<slur type="stop" number="1"/>')
            if "(" in e["flags"]:
                notations.append('<slur type="start" number="1"/>')
            if e.get("tuplet_start"):
                notations.append('<tuplet type="start"/>')
            if e.get("tuplet_stop"):
                notations.append('<tuplet type="stop"/>')
            marks = "".join(f"<{ARTICULATIONS[f]}/>" for f in e["flags"] if f in ARTICULATIONS)
            if marks:
                notations.append(f"<articulations>{marks}</articulations>")
            if "^" in e["flags"]:
                notations.append("<fermata/>")
        if notations:
            x.append(f"<notations>{''.join(notations)}</notations>")
        if e["lyric"] and i == 0:
            x.append(f"<lyric><syllabic>single</syllabic><text>{e['lyric']}</text></lyric>")
        x.append("</note>")
        out.append("".join(x))
    return "".join(out)


def direction(inner, staff, placement="below"):
    st = f"<staff>{staff}</staff>" if staff else ""
    return f'<direction placement="{placement}"><direction-type>{inner}</direction-type>{st}</direction>'


def musicxml(case):
    """case["parts"] is a list of {name, clefs, measures}; a measure is a list (per staff)
    of voice strings or lists of voice strings."""
    beats, beat_type = case["time"]
    bar_len = beats * DIV * 4 // beat_type
    beat = DIV * 3 // 2 if beat_type == 8 and beats % 3 == 0 else DIV * 4 // beat_type
    plist, parts = [], []
    for pi, part in enumerate(case["parts"], 1):
        pid = f"P{pi}"
        plist.append(f'<score-part id="{pid}"><part-name>{part.get("name", "")}</part-name></score-part>')
        clefs = part.get("clefs", ["treble"])
        multi = len(clefs) > 1
        state = {"ties": set()}
        measures = []
        for mi, staves in enumerate(part["measures"]):
            x = [f'<measure number="{mi + 1}">']
            if mi and mi in case.get("breaks", ()):
                x.append('<print new-system="yes"/>')
            if mi == 0:
                x.append(f"<attributes><divisions>{DIV}</divisions><key><fifths>{case['key']}</fifths></key>"
                         f"<time><beats>{beats}</beats><beat-type>{beat_type}</beat-type></time>")
                if multi:
                    x.append(f"<staves>{len(clefs)}</staves>")
                for ci, c in enumerate(clefs, 1):
                    sign, line = CLEFS[c]
                    number = f' number="{ci}"' if multi else ""
                    x.append(f"<clef{number}><sign>{sign}</sign><line>{line}</line></clef>")
                x.append("</attributes>")
                if case.get("tempo") and pi == 1:
                    x.append(f'<direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit>'
                             f'<per-minute>{case["tempo"]}</per-minute></metronome></direction-type>'
                             f'<sound tempo="{case["tempo"]}"/></direction>')
            bar = case.get("barlines", {}).get(mi, {})
            if "left" in bar:
                x.append(f'<barline location="left">{bar["left"]}</barline>')
            written = 0
            for si, voices in enumerate(staves, 1):
                voices = [voices] if isinstance(voices, str) else voices
                for vi, text in enumerate(voices):
                    if written:
                        x.append(f"<backup><duration>{written}</duration></backup>")
                    events = parse(text)
                    assign_beams(events, beat)
                    voice = (si - 1) * 4 + vi + 1
                    staff = si if multi else None
                    written = 0
                    for e in events:
                        if "dynamic" in e:
                            x.append(direction(f"<dynamics><{e['dynamic']}/></dynamics>", staff))
                        elif "wedge" in e:
                            x.append(direction(f'<wedge type="{e["wedge"]}"/>', staff))
                        else:
                            if e["measure_rest"]:
                                e["len"] = bar_len
                            x.append(note_xml(e, voice, staff, state))
                            written += e["len"]
                    pickup = mi == 0 and case.get("pickup")
                    if written != bar_len and not pickup:
                        raise ValueError(f"{case['name']} measure {mi + 1}: {written} != {bar_len}: {text!r}")
            if "right" in bar:
                x.append(f'<barline location="right">{bar["right"]}</barline>')
            elif mi == len(part["measures"]) - 1:
                x.append('<barline location="right"><bar-style>light-heavy</bar-style></barline>')
            x.append("</measure>")
            if mi == 0 and case.get("pickup"):
                x[0] = '<measure number="0" implicit="yes">'
            measures.append("".join(x))
        parts.append(f'<part id="{pid}">{"".join(measures)}</part>')
    title = f"<work><work-title>{case['title']}</work-title></work>" if case.get("title") else ""
    composer = (f'<identification><creator type="composer">{case["composer"]}</creator></identification>'
                if case.get("composer") else "")
    group_start = group_stop = ""
    if case.get("bracket"):
        group_start = '<part-group number="1" type="start"><group-symbol>bracket</group-symbol></part-group>'
        group_stop = '<part-group number="1" type="stop"/>'
    return ('<?xml version="1.0" encoding="UTF-8"?><score-partwise version="4.0">'
            f"{title}{composer}<part-list>{group_start}{''.join(plist)}{group_stop}</part-list>"
            f"{''.join(parts)}</score-partwise>")


# --- cases ---------------------------------------------------------------------------------

CASES = []
PREFIX = "rendertest-"  # marks the files as test material, not music to play


def case(name, parts, key=0, time=(4, 4), **extra):
    CASES.append(dict(name=PREFIX + name, parts=parts, key=key, time=time, **extra))


def solo(name, *measures, clef="treble", **extra):
    case(name, [{"clefs": [clef], "measures": [[m] for m in measures]}], **extra)


def piano(measures):
    return [{"name": "Piano", "clefs": ["treble", "bass"], "measures": measures}]


# 1xx: one measure, one thing at a time
solo("101-one-whole-note", "B4w")
solo("102-four-quarters", "C4q D4q E4q F4q")
solo("103-half-notes", "G4h A4h")
solo("104-beamed-eighths", "C5e D5e E5e F5e G5e F5e E5e D5e")
solo("105-sixteenths", "C4s D4s E4s F4s G4s A4s B4s C5s D5s C5s B4s A4s G4s F4s E4s D4s")
solo("106-rests", "C5q rq re D5e rs rs re")
solo("107-accidentals", "F#4q Bb4q C#5q Ab4q")
solo("108-ledger-lines", "A3q C4q A5q C6q")
solo("109-chords", "<C4,E4,G4>q <D4,F4,A4>q <E4,G4,C5>h")
solo("110-dotted", "C5q. D5e E5q. F5e")
solo("111-bass-clef", "C3q E3q G3q C4q", clef="bass")
solo("112-alto-clef", "C4q E4q G4q C5q", clef="alto")
solo("113-d-major-3-4", "D4q F4q A4q", key=2, time=(3, 4))
solo("114-eb-major-6-8", "E4e G4e B4e E5q.", key=-3, time=(6, 8))
solo("115-seconds-in-chords", "<C5,D5>q <F4,G4,A4>q <E5,F5>h")
solo("116-flags", "C5e rq. G4s rs re rq")

# 2xx: one full line
solo("201-scale-line", "C4q D4q E4q F4q", "G4q A4q B4q C5q", "C5q B4q A4q G4q", "F4q E4q D4q C4q")
solo("202-mixed-rhythm-line", "C5h D5q E5q", "F5e E5e D5e C5e B4q rq", "A4q. B4e C5q D5q", "C5w")
solo("203-sixteenth-line", "C4s D4s E4s F4s G4q G4s A4s B4s C5s D5q",
     "E5e F5s G5s A5e G5e F5q E5q", "D5s C5s B4e A4e B4s C5s D5h", "C5w")
solo("204-accidentals-line", "C5q C#5q D5q D#5q", "E5q Eb5q D5q Db5q", "C5q Bn4q Bb4q A4q", "G#4h A4h")
solo("205-key-signature-line", "D4q F4q A4q D5q", "C5q B4q A4q G4q", "F4e G4e A4e B4e C5q A4q", "D5w", key=2)
solo("206-ties-and-slurs", "C5q( D5q E5q F5q)", "G5h~ G5q F5q", "E5q( D5q) C5h~", "C5w")
solo("207-articulations", "C5q' D5q' E5q> F5q>", "G5q- F5q- E5h^", "D5e' E5e' F5e' G5e' A5q> rq", "C5w^")
solo("208-dynamics-hairpins", "!p C5q D5q E5q F5q", "cresc[ G5q A5q B5q C6q ]", "!f C6h dim[ G5h ]", "!pp C5w")
solo("209-triplets", "{3 C5e D5e E5e } F5q {3 G5e F5e E5e } D5q", "{3 C5q D5q E5q } F5h",
     "G5q {3 A5e G5e F5e } E5h", "C5w")
solo("210-chord-line", "<C4,E4,G4>q <F4,A4,C5>q <G4,B4,D5>q <C5,E5,G5>q", "<A4,C5,E5>h <D4,F4,A4>h",
     "<E4,G4,B4>e <E4,G4,B4>e <F4,A4,C5>q <G4,B4,D5>h", "<C4,E4,G4,C5>w")
solo("211-two-voices", ["E5q F5q G5q A5q", "C5h E5h"], ["G5h F5h", "B4q C5q D5q B4q"],
     ["E5e F5e G5e E5e D5h", "C5q G4q B4h"], ["C5w", "E4w"])
solo("212-lyrics", "C4q@Twin- D4q@kle E4q@twin- F4q@kle", "G4q@lit- A4q@tle G4h@star",
     "F4q@how F4q@I E4q@won- E4q@der", "D4q@what D4q@you C4h@are")
solo("213-pickup-3-4", "G4q", "C5q E5q D5q", "C5h G4q", "A4q C5q B4q", "C5h.", time=(3, 4), pickup=True)
solo("214-grace-notes", "g:D5e C5q E5q g:F5e E5q G5q", "g:A5e G5h E5h", "D5q g:E5e D5q C5h", "C5w")
solo("215-bass-line", "C3q G3q E3q G3q", "F3e G3e A3e Bb3e C4q A3q", "G3h G2h", "C3w", clef="bass", key=-1)
solo("216-whole-rests", "C5w", "R" + "w", "G4h rh", "Rw", tempo=120)

# 3xx: several lines
LINE_A = ["C4q D4q E4q F4q", "G4e A4e G4e F4e E4q C4q", "D4q. E4e F4q D4q", "E4h G4h"]
LINE_B = ["A4q B4q C5q A4q", "G4e F4e E4e D4e C4h", "F4q A4q G4q B4q", "C5h rh"]
solo("301-two-lines", *(LINE_A + LINE_B), breaks=(4,))
solo("302-four-lines", *(LINE_A + LINE_B + LINE_A + LINE_B), breaks=(4, 8, 12))
solo("303-four-lines-g-major", *(LINE_B + LINE_A + LINE_B + LINE_A), key=1, breaks=(4, 8, 12))
solo("304-auto-line-breaks", *(LINE_A + LINE_B + LINE_A))

# 4xx: multiple staves and parts
case("401-piano-one-measure", piano([["C5q E5q G5q C6q", "<C3,G3>h <E3,G3>h"]]))
case("402-piano-line", piano([
    ["C5q D5q E5q F5q", "C3h G3h"], ["G5e F5e E5e D5e C5q E5q", "E3q G3q C4h"],
    ["D5h B4h", "G2q B2q D3q G3q"], ["C5w", "<C3,E3,G3>w"]]))
case("403-duet-line", [
    {"name": "Flute", "measures": [["G5q E5q C5q E5q"], ["F5h D5h"], ["E5e F5e G5e A5e G5h"], ["C5w"]]},
    {"name": "Cello", "clefs": ["bass"],
     "measures": [["C3h E3h"], ["D3q F3q G3h"], ["C3q E3q G3q E3q"], ["C3w"]]}], bracket=True)
case("404-satb", [
    {"name": n, "clefs": [c], "measures": [[m] for m in ms]} for n, c, ms in [
        ("Soprano", "treble", ["E5q F5q G5h", "F5q E5q D5h", "E5w"]),
        ("Alto", "treble", ["C5q C5q B4h", "C5q C5q B4h", "C5w"]),
        ("Tenor", "bass", ["G3q A3q D4h", "A3q G3q G3h", "G3w"]),
        ("Bass", "bass", ["C3q F3q G3h", "F3q C3q G2h", "C3w"])]], bracket=True)
PIANO_A = [["E5e E5e F5e G5e G5e F5e E5e D5e", "<C3,E3>h <B2,D3>h"],
           ["C5q D5q E5q. D5e", "C3q G2q C3h"],
           ["D5q D5e E5e C5q D5q", "G2h <E3,G3>h"],
           ["E5h D5h", "C3q E3q G3h"]]
case("405-piano-three-lines", piano(PIANO_A * 3), breaks=(4, 8))

# 5xx: complex pages
case("501-piano-voices-and-expression", piano([
    [["!mf E5q( F5q G5q A5q)", "C5h E5h"], "C3e G3e E3e G3e C3e G3e E3e G3e"],
    [["cresc[ B5h A5q G5q ]", "D5h C5h"], "B2e G3e D3e G3e C3e A3e E3e A3e"],
    [["!f F5q. E5e D5q C5q", "A4h F4h"], "<F2,C3>h <D3,A3>h"],
    [["B4h~ B4q rq", "G4h~ G4q rq"], "<G2,D3>h G3q rq"]]))
case("502-piano-titled", piano(PIANO_A * 2), breaks=(4,), title="RENDER TEST 502 - not real music",
     composer="Sheetmusic4J", tempo=96)
case("503-repeats-and-voltas", [{"measures": [[m] for m in [
    "C5q D5q E5q C5q", "E5q F5q G5h", "G5e A5e G5e F5e E5q C5q", "C5q G4q C5h", "D5q G4q D5h"]]}],
    barlines={0: {"left": '<bar-style>heavy-light</bar-style><repeat direction="forward"/>'},
              3: {"left": '<ending number="1" type="start"/>',
                  "right": '<bar-style>light-heavy</bar-style><ending number="1" type="stop"/>'
                           '<repeat direction="backward"/>'},
              4: {"left": '<ending number="2" type="start"/>',
                  "right": '<bar-style>light-heavy</bar-style><ending number="2" type="discontinue"/>'}})
DENSE = [["!p C5s( E5s G5s C6s) B5e' G5e' {3 A5e F5e D5e } E5q>", "<C3,G3,E4>h <D3,G3,F4>h"],
         ["D5q. E5s F5s G5q g:A5e G5q", "B2e D3e G3e D3e C3e E3e G3e E3e"],
         ["cresc[ F#5s G5s A5s B5s C6e Bb5e An5q G#5q ]", "D3q F#3q <Bb2,F3>q <E3,B3>q"],
         ["!f C6h^ rh", "<C2,C3>h^ rh"]]
case("504-piano-dense", piano(DENSE * 3), breaks=(4, 8), title="RENDER TEST 504 - not real music", composer="Sheetmusic4J")


def main():
    wanted = sys.argv[1:]
    cases = [c for c in CASES if not wanted or any(w in c["name"] for w in wanted)]
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        style = tmp / "fixtures.mss"
        style.write_text('<?xml version="1.0" encoding="UTF-8"?><museScore version="4.60"><Style>'
                         + "".join(f"<{k}>{v}</{k}>" for k, v in STYLE.items())
                         + "</Style></museScore>")
        first, second = [], []
        for c in cases:
            name = c["name"]
            src = tmp / f"{name}.musicxml"
            src.write_text(musicxml(c))
            first.append({"in": str(src), "out": str(tmp / f"{name}.mscz")})
            second.append({"in": str(tmp / f"{name}.mscz"),
                           "out": [str(tmp / f"{name}.{ext}") for ext in ("pdf", "png")]
                                  + [str(tmp / "export" / f"{name}.musicxml")]})
        (tmp / "export").mkdir()

        def run(jobs, *args):
            job = tmp / "job.json"
            job.write_text(json.dumps(jobs))
            done = subprocess.run([MSCORE, *args, "-j", str(job)], capture_output=True, text=True, timeout=600)
            if done.returncode:
                sys.exit(f"MuseScore failed ({done.returncode}):\n{done.stderr[-3000:]}")

        run(first, "-S", str(style))
        run(second, "-r", f"{DPI:.2f}")

        for c in cases:
            name = c["name"]
            pages = sorted(tmp.glob(f"{name}-*.png"), key=lambda p: int(p.stem.rsplit("-", 1)[1]))
            if len(pages) != 1:
                sys.exit(f"{name}: expected exactly one page, got {len(pages)}")
            for ext in ("mscz", "pdf"):
                shutil.copy(tmp / f"{name}.{ext}", OUT / f"{name}.{ext}")
            shutil.copy(pages[0], OUT / f"{name}.png")
            shutil.copy(tmp / "export" / f"{name}.musicxml", OUT / f"{name}.musicxml")
    print(f"wrote {len(cases)} fixtures to {OUT}")


if __name__ == "__main__":
    main()
