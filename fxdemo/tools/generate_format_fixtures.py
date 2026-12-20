#!/usr/bin/env python3
"""Writes the MuseScore comparison cases in the other supported formats.

The cases come from generate_musescore_fixtures.py, so each file written here has the same music as
the MusicXML fixture of the same name, whose MuseScore rendering is the expected picture. A case a
format cannot express is skipped for that format.

Usage:  python3 fxdemo/tools/generate_format_fixtures.py
"""
import io
import shutil
import struct
import zipfile
from pathlib import Path
from xml.sax.saxutils import escape

from generate_musescore_fixtures import CASES, assign_beams, parse

OUT = Path(__file__).resolve().parent.parent / "src/test/resources/formats"
SEMITONE = dict(C=0, D=2, E=4, F=5, G=7, A=9, B=11)
KEY_NAMES = {-3: ("Eb", "ees"), -2: ("Bb", "bes"), -1: ("F", "f"), 0: ("C", "c"),
             1: ("G", "g"), 2: ("D", "d"), 3: ("A", "a")}


class Unsupported(Exception):
    pass


def pitch(text):
    """'F#4' -> ('F', 1, 4). A token carries the sounding pitch."""
    acc = {"#": 1, "b": -1}.get(text[1:-1], 0)
    return text[0], acc, int(text[-1])


def midi_number(text):
    step, alter, octave = pitch(text)
    return (octave + 1) * 12 + SEMITONE[step] + alter


def bar_length(case):
    beats, beat_type = case["time"]
    return beats * 96 // beat_type


def bars(case, part, staff, voice):
    """Events of one voice, one list per measure, with beams assigned."""
    beats, beat_type = case["time"]
    beat = 36 if beat_type == 8 and beats % 3 == 0 else 96 // beat_type
    out = []
    for staves in part["measures"]:
        voices = staves[staff]
        voices = [voices] if isinstance(voices, str) else voices
        events = parse(voices[voice]) if voice < len(voices) else []
        for e in events:
            if e.get("measure_rest"):
                e["len"] = bar_length(case)
        assign_beams(events, beat)
        out.append(events)
    return out


def voice_count(part, staff):
    return max(1 if isinstance(m[staff], str) else len(m[staff]) for m in part["measures"])


def staves_of(case):
    for part in case["parts"]:
        for staff, clef in enumerate(part.get("clefs", ["treble"])):
            yield part, staff, clef


def barline(case, measure, side):
    return case.get("barlines", {}).get(measure, {}).get(side, "")


# --- ABC -----------------------------------------------------------------------------------

def abc_key_alters(fifths):
    order = "FCGDAEB" if fifths > 0 else "BEADGCF"
    return {s: (1 if fifths > 0 else -1) for s in order[:abs(fifths)]}


def abc_pitch(text, alters):
    step, alter, octave = pitch(text)
    mark = ""
    if alters.get((step, octave), alters.get(step, 0)) != alter:
        mark = {1: "^", -1: "_", 0: "="}[alter]
        alters[(step, octave)] = alter
    if octave >= 5:
        return mark + step.lower() + "'" * (octave - 5)
    return mark + step + "," * (4 - octave)


def abc_length(e):
    units = (e["len"] * 3 // 2 if e["tuplet"] else e["len"]) // 6
    return str(units) if units != 1 else ""


def abc_voice(case, measures):
    breaks = case.get("breaks", ())
    text, tuplet_left, words = "", 0, []
    for i, events in enumerate(measures):
        alters = abc_key_alters(case["key"])
        left = barline(case, i, "left")
        if 'direction="forward"' in left:
            text = text.rstrip("| ") + " |: "
        if '<ending number="1"' in left:
            text += "[1 "
        if '<ending number="2"' in left:
            text += "[2 "
        for e in events:
            if "dynamic" in e:
                text += f"!{e['dynamic']}!"
                continue
            if "wedge" in e:
                if e["wedge"] == "stop":
                    # closes whichever hairpin is open
                    text = text.rstrip() + "!" + open_wedge + ")!" + " "
                else:
                    open_wedge = "<" if e["wedge"] == "crescendo" else ">"
                    text += f"!{open_wedge}(!"
                continue
            token = ""
            if e["tuplet"] and e.get("tuplet_start"):
                token += "(3"
            if e["grace"]:
                text += "{/" + "".join(abc_pitch(p, alters) for p in e["pitches"]) + "2}"
                continue
            flags = e["flags"]
            token += "(" * flags.count("(")
            if "'" in flags:
                token += "."
            if ">" in flags:
                token += "!>!"
            if "-" in flags:
                token += "!tenuto!"
            if "^" in flags:
                token += "!fermata!"
            if not e["pitches"]:
                token += "z"
            elif len(e["pitches"]) == 1:
                token += abc_pitch(e["pitches"][0], alters)
            else:
                token += "[" + "".join(abc_pitch(p, alters) for p in e["pitches"]) + "]"
            token += abc_length(e)
            if "~" in flags:
                token += "-"
            token += ")" * flags.count(")")
            beam = e.get("beams", [None])[0]
            text += token + ("" if beam in ("begin", "continue") else " ")
            if e["pitches"]:
                words.append(e["lyric"])
        right = barline(case, i, "right")
        if 'direction="backward"' in right:
            text += ":|"
        elif i == len(measures) - 1:
            text += "|]"
        else:
            text += "|"
        text += "\n" if i + 1 in breaks else " "
    return text.strip(), words


def abc(case):
    staves = list(staves_of(case))
    voices = []
    for part, staff, clef in staves:
        for v in range(voice_count(part, staff)):
            voices.append((part, staff, clef, v))
    head = ["X:1"]
    if case.get("title"):
        head.append(f"T:{case['title']}")
    if case.get("composer"):
        head.append(f"C:{case['composer']}")
    head.append("M:%d/%d" % case["time"])
    head.append("L:1/16")
    if case.get("tempo"):
        head.append(f"Q:1/4={case['tempo']}")
    key = KEY_NAMES[case["key"]][0]
    if len(voices) == 1:
        part, staff, clef, _ = voices[0]
        head.append(f"K:{key}" + ("" if clef == "treble" else f" clef={clef}"))
        body, words = abc_voice(case, bars(case, part, staff, 0))
        lines = [body]
        if any(words):
            lines.append("w: " + " ".join(w or "*" for w in words))
    else:
        groups = []
        for i, (part, staff, clef, v) in enumerate(voices, 1):
            if v == 0:
                groups.append([])
            groups[-1].append(f"V{i}")
        inner = " ".join("(" + " ".join(g) + ")" if len(g) > 1 else g[0] for g in groups)
        if case.get("bracket"):
            inner = f"[{inner}]"
        elif len(case["parts"]) == 1 and len(staves) > 1:
            inner = "{" + inner + "}"
        head.append(f"%%score {inner}")
        for i, (part, staff, clef, v) in enumerate(voices, 1):
            name = f' name="{part["name"]}"' if part.get("name") and v == 0 and staff == 0 else ""
            head.append(f"V:V{i} clef={clef}{name}")
        head.append(f"K:{key}")
        lines = []
        for i, (part, staff, clef, v) in enumerate(voices, 1):
            lines.append(f"V:V{i}")
            lines.append(abc_voice(case, bars(case, part, staff, v))[0])
    return "\n".join(head + lines) + "\n"


# --- LilyPond ------------------------------------------------------------------------------

def ly_pitch(text):
    step, alter, octave = pitch(text)
    name = step.lower() + {1: "is", -1: "es", 0: ""}[alter]
    return name + ("'" * (octave - 3) if octave >= 3 else "," * (3 - octave))


def ly_duration(e):
    base = {"whole": "1", "half": "2", "quarter": "4", "eighth": "8", "16th": "16"}[e["type"]]
    return base + ("." if e["dot"] else "")


def ly_voice(case, measures):
    breaks = case.get("breaks", ())
    out, inside_ending, full = [], False, bar_length(case)
    for i, events in enumerate(measures):
        left = barline(case, i, "left")
        right = barline(case, i, "right")
        if 'direction="forward"' in left:
            out.append('\\bar ".|:"')
        if "<ending" in left:
            number = 1 if 'number="1"' in left else 2
            flag = "##t" if number == 1 else "##f"
            out.append(f'\\set Score.repeatCommands = #\'((volta "{number}."))')
        pending = ""
        for e in events:
            if "dynamic" in e:
                pending += "\\" + e["dynamic"]
                continue
            if "wedge" in e:
                if e["wedge"] == "stop":
                    out[-1] += "\\!"
                else:
                    pending += "\\<" if e["wedge"] == "crescendo" else "\\>"
                continue
            if e["grace"]:
                out.append("\\slashedGrace " + ly_pitch(e["pitches"][0]) + ly_duration(e))
                continue
            if e["tuplet"] and e.get("tuplet_start"):
                out.append("\\tuplet 3/2 {")
            flags = e["flags"]
            if e["measure_rest"]:
                token = "R1" if full == 96 else f"R4*{full // 24}"
            elif not e["pitches"]:
                token = "r" + ly_duration(e)
            elif len(e["pitches"]) == 1:
                token = ly_pitch(e["pitches"][0]) + ly_duration(e)
            else:
                token = "<" + " ".join(ly_pitch(p) for p in e["pitches"]) + ">" + ly_duration(e)
            token += "~" if "~" in flags else ""
            token += ")" * flags.count(")") + "(" * flags.count("(")
            token += "-." if "'" in flags else ""
            token += "->" if ">" in flags else ""
            token += "--" if "-" in flags else ""
            token += "\\fermata" if "^" in flags else ""
            token += pending
            pending = ""
            beam = e.get("beams", [None])[0]
            token += "[" if beam == "begin" else "]" if beam == "end" else ""
            out.append(token)
            if e["tuplet"] and e.get("tuplet_stop"):
                out.append("}")
        if 'direction="backward"' in right:
            out.append('\\bar ":|."')
        elif "<ending" in right:
            out.append('\\set Score.repeatCommands = #\'((volta #f))')
        if i == len(measures) - 1:
            out.append('\\bar "|."')
        else:
            out.append("|")
        if i + 1 in breaks:
            out.append("\\break")
        out.append("\n   ")
    return " ".join(out).rstrip()


def ly_staff(case, part, staff, clef):
    beats, beat_type = case["time"]
    head = [f"\\clef {clef}", f"\\key {KEY_NAMES[case['key']][1]} \\major", f"\\numericTimeSignature \\time {beats}/{beat_type}"]
    if case.get("tempo"):
        head.append(f"\\tempo 4 = {case['tempo']}")
    if case.get("pickup"):
        head.append("\\partial 4")
    count = voice_count(part, staff)
    if count == 1:
        body = ly_voice(case, bars(case, part, staff, 0))
    else:
        body = "<< " + " \\\\ ".join(
            "{ " + ly_voice(case, bars(case, part, staff, v)) + " }" for v in range(count)) + " >>"
    return " ".join(head) + "\n    " + body


def lilypond(case):
    out = ['\\version "2.24.0"']
    if case.get("title") or case.get("composer"):
        fields = "".join(f'  {k} = "{case[k]}"\n' for k in ("title", "composer") if case.get(k))
        out.append("\\header {\n" + fields + "}")
    blocks = []
    for part in case["parts"]:
        clefs = part.get("clefs", ["treble"])
        name = f' \\with {{ instrumentName = "{part["name"]}" }}' if part.get("name") else ""
        staves = []
        for staff, clef in enumerate(clefs):
            lyrics = [e["lyric"] for events in bars(case, part, staff, 0) for e in events if e.get("lyric")]
            text = (f"\\new Staff{name if len(clefs) == 1 else ''} {{ " + ly_staff(case, part, staff, clef) + "\n  }")
            if lyrics:
                text += "\n  \\addlyrics { " + " ".join(
                    w[:-1] + " --" if w.endswith("-") else w for w in lyrics) + " }"
            staves.append(text)
        if len(clefs) > 1:
            blocks.append(f"\\new PianoStaff{name} <<\n  " + "\n  ".join(staves) + "\n>>")
        else:
            blocks += staves
    if len(blocks) == 1:
        out.append(blocks[0])
    else:
        group = "\\new StaffGroup " if case.get("bracket") else ""
        out.append(group + "<<\n" + "\n".join(blocks) + "\n>>")
    return "\n".join(out) + "\n"


# --- MIDI ----------------------------------------------------------------------------------

def var_length(value):
    out = [value & 0x7F]
    while value > 0x7F:
        value >>= 7
        out.insert(0, value & 0x7F | 0x80)
    return bytes(out)


def track(events):
    """events: (tick, order, bytes)."""
    data, now = b"", 0
    for tick, _, message in sorted(events, key=lambda e: (e[0], e[1])):
        data += var_length(tick - now) + message
        now = tick
    data += b"\x00\xff\x2f\x00"
    return b"MTrk" + struct.pack(">I", len(data)) + data


def meta(kind, payload):
    return bytes([0xFF, kind]) + var_length(len(payload)) + payload


def midi(case):
    if case.get("barlines"):
        raise Unsupported("repeats")
    ppq = 480
    beats, beat_type = case["time"]
    tempo = 60_000_000 // case.get("tempo", 120)
    conductor = [(0, 0, meta(0x58, bytes([beats, beat_type.bit_length() - 1, 24, 8]))),
                 (0, 0, meta(0x59, struct.pack(">bB", case["key"], 0))),
                 (0, 0, meta(0x51, tempo.to_bytes(3, "big")))]
    if case.get("title"):
        conductor.append((0, 0, meta(0x03, case["title"].encode())))
    tracks = [track(conductor)]
    for channel, part in enumerate(case["parts"]):
        # One track per staff, both named after the instrument, as notation programs export it.
        for staff, _ in enumerate(part.get("clefs", ["treble"])):
            events = [(0, 0, meta(0x03, part.get("name", "").encode()))]
            for v in range(voice_count(part, staff)):
                start, tied = 0, {}
                for i, measure in enumerate(bars(case, part, staff, v)):
                    at = start
                    for e in measure:
                        if "len" not in e:
                            continue
                        if e["grace"]:
                            raise Unsupported("grace notes")
                        end = at + e["len"] * ppq // 24
                        for p in e["pitches"]:
                            number = midi_number(p)
                            begin = tied.pop(number, at)
                            if "~" in e["flags"]:
                                tied[number] = begin
                            else:
                                events.append((begin, 2, bytes([0x90 | channel, number, 80])))
                                events.append((end, 1, bytes([0x80 | channel, number, 0])))
                        at = end
                    full = bar_length(case) * ppq // 24
                    start += at - start if case.get("pickup") and i == 0 else full
            tracks.append(track(events))
    return b"MThd" + struct.pack(">IHHH", 6, 1, len(tracks), ppq) + b"".join(tracks)


# --- Guitar Pro ----------------------------------------------------------------------------

NOTE_VALUES = {"whole": "Whole", "half": "Half", "quarter": "Quarter", "eighth": "Eighth", "16th": "16th"}


def guitarpro(case):
    if case.get("pickup"):
        raise Unsupported("pickup")
    staves = list(staves_of(case))
    for part, staff, _ in staves:
        for events in (e for v in range(voice_count(part, staff)) for e in bars(case, part, staff, v)):
            if any(e.get("grace") for e in events):
                raise Unsupported("grace notes")
    notes, rhythms, beats, voices, gp_bars, masters = [], {}, [], [], [], []
    tied = [set() for _ in staves]
    per_staff = [[bars(case, part, staff, v) for v in range(voice_count(part, staff))]
                 for part, staff, _ in staves]
    for i in range(len(case["parts"][0]["measures"])):
        bar_ids = []
        for s, (part, staff, clef) in enumerate(staves):
            voice_ids = []
            for measures in per_staff[s]:
                if not measures[i]:
                    voice_ids.append(-1)
                    continue
                beat_ids = []
                for e in measures[i]:
                    if "len" not in e:
                        continue
                    name = NOTE_VALUES["whole" if e["measure_rest"] else e["type"]]
                    key = (name, e["dot"], e["tuplet"])
                    rhythm = rhythms.setdefault(key, len(rhythms))
                    note_ids = []
                    for p in e["pitches"]:
                        note_ids.append(len(notes))
                        start, stop = "~" in e["flags"], p in tied[s]
                        tied[s].add(p) if start else tied[s].discard(p)
                        tie = (f'<Tie origin="{str(start).lower()}" destination="{str(stop).lower()}"/>'
                               if start or stop else "")
                        notes.append(f'<Note id="{len(notes)}">{tie}<Properties><Property name="Midi">'
                                     f"<Number>{midi_number(p)}</Number></Property></Properties></Note>")
                    ref = f"<Notes>{' '.join(map(str, note_ids))}</Notes>" if note_ids else ""
                    beat_ids.append(len(beats))
                    beats.append(f'<Beat id="{len(beats)}"><Rhythm ref="{rhythm}"/>{ref}</Beat>')
                voice_ids.append(len(voices))
                voices.append(f'<Voice id="{len(voices)}"><Beats>{" ".join(map(str, beat_ids))}</Beats></Voice>')
            voice_ids += [-1] * (4 - len(voice_ids))
            bar_ids.append(len(gp_bars))
            symbol = {"treble": "G2", "bass": "F4", "alto": "C3"}[clef]
            gp_bars.append(f'<Bar id="{len(gp_bars)}"><Clef>{symbol}</Clef>'
                           f'<Voices>{" ".join(map(str, voice_ids))}</Voices></Bar>')
        extra = ""
        left, right = barline(case, i, "left"), barline(case, i, "right")
        start, end = 'direction="forward"' in left, 'direction="backward"' in right
        if start or end:
            extra += f'<Repeat start="{str(start).lower()}" end="{str(end).lower()}" count="2"/>'
        if "<ending" in left:
            extra += f"<AlternateEndings>{1 if 'number=\"1\"' in left else 2}</AlternateEndings>"
        masters.append(f"<MasterBar><Key><AccidentalCount>{case['key']}</AccidentalCount></Key>"
                       f"<Time>{case['time'][0]}/{case['time'][1]}</Time>"
                       f"<Bars>{' '.join(map(str, bar_ids))}</Bars>{extra}</MasterBar>")
    rhythm_xml = []
    for (name, dot, tuplet), number in rhythms.items():
        inner = f"<NoteValue>{name}</NoteValue>"
        if dot:
            inner += '<AugmentationDot count="1"/>'
        if tuplet:
            inner += '<PrimaryTuplet num="3" den="2"/>'
        rhythm_xml.append(f'<Rhythm id="{number}">{inner}</Rhythm>')
    tracks = "".join(
        f'<Track id="{n}"><Name>{escape(part.get("name", ""))}</Name><Staves>'
        + "<Staff/>" * len(part.get("clefs", ["treble"])) + "</Staves></Track>"
        for n, part in enumerate(case["parts"]))
    gpif = ('<?xml version="1.0" encoding="utf-8"?><GPIF>'
            f"<Score><Title>{escape(case.get('title', ''))}</Title><Music>{escape(case.get('composer', ''))}</Music></Score>"
            f"<Tracks>{tracks}</Tracks><MasterBars>{''.join(masters)}</MasterBars>"
            f"<Bars>{''.join(gp_bars)}</Bars><Voices>{''.join(voices)}</Voices><Beats>{''.join(beats)}</Beats>"
            f"<Notes>{''.join(notes)}</Notes><Rhythms>{''.join(rhythm_xml)}</Rhythms></GPIF>")
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        info = zipfile.ZipInfo("Content/score.gpif", (2020, 1, 1, 0, 0, 0))  # reproducible bytes
        info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, gpif)
    return out.getvalue()


FORMATS = {"abc": ("abc", abc), "lilypond": ("ly", lilypond), "midi": ("mid", midi),
           "guitarpro": ("gp", guitarpro)}


def main():
    for folder, (extension, emit) in FORMATS.items():
        target = OUT / folder
        shutil.rmtree(target, ignore_errors=True)
        target.mkdir(parents=True)
        written = 0
        for case in CASES:
            try:
                data = emit(case)
            except Unsupported:
                continue
            path = target / f"{case['name']}.{extension}"
            path.write_bytes(data) if isinstance(data, bytes) else path.write_text(data)
            written += 1
        print(f"{folder}: {written} of {len(CASES)}")


if __name__ == "__main__":
    main()
