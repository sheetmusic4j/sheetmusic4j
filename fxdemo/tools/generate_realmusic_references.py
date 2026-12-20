#!/usr/bin/env python3
"""Renders the real music samples with MuseScore, as references for RealMusicComparisonTest.

MuseScore opens MusicXML, MIDI and Guitar Pro itself. ABC and LilyPond files are first converted to
MusicXML by Sheetmusic4J, so their references check the drawing, not the reading. Only the top of
long scores is kept (one page of PAGE_HEIGHT pixels). Needs `mvn install` first.

Usage:  python3 fxdemo/tools/generate_realmusic_references.py [name-substring ...]
"""
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from generate_musescore_fixtures import DPI, MSCORE, STYLE, inch

ROOT = Path(__file__).resolve().parents[2]
RESOURCES = ROOT / "fxdemo/src/test/resources"
OUT = RESOURCES / "realmusic"
PAGE_HEIGHT = 3000
# Folder -> extensions; where a score exists in several forms, one is enough.
SOURCES = {"xmlsamples": (".musicxml",), "melodymatrix": (".mxl", ".mid"), "guitarpro": (".gp",),
           "abcsamples": (".abc",), "lilypond": (".ly",)}
CONVERT = (".abc", ".ly")

EXPORT = """
import com.sheetmusic4j.core.io.ScoreFile;
public class Export {
    public static void main(String[] args) {
        ScoreFile.save(ScoreFile.load(java.nio.file.Path.of(args[0])), java.nio.file.Path.of(args[1]));
    }
}
"""


def classpath(tmp):
    listing = tmp / "cp.txt"
    subprocess.run(["mvn", "-o", "-q", "dependency:build-classpath", "-pl", "core",
                    f"-Dmdep.outputFile={listing}"], cwd=ROOT, check=True)
    return os.pathsep.join([str(ROOT / "core/target/classes"), listing.read_text().strip()])


def samples():
    for folder, extensions in SOURCES.items():
        for path in sorted((RESOURCES / folder).rglob("*")):
            if path.suffix in extensions:
                yield path


def reference_name(path):
    """The reference image of a sample, unique across folders and formats."""
    relative = path.relative_to(RESOURCES)
    return "-".join(relative.parts) + ".png"


def main():
    wanted = sys.argv[1:]
    OUT.mkdir(exist_ok=True)
    failed = []
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        style = tmp / "style.mss"
        entries = dict(STYLE, pageHeight=inch(PAGE_HEIGHT), pagePrintableHeight=inch(PAGE_HEIGHT - 80))
        style.write_text('<?xml version="1.0" encoding="UTF-8"?><museScore version="4.60"><Style>'
                         + "".join(f"<{k}>{v}</{k}>" for k, v in entries.items()) + "</Style></museScore>")
        export = tmp / "Export.java"
        export.write_text(EXPORT)
        java_path = classpath(tmp)
        for path in samples():
            if wanted and not any(w in str(path) for w in wanted):
                continue
            name = reference_name(path)
            source = path
            try:
                if path.suffix in CONVERT:
                    source = tmp / (path.stem + ".musicxml")
                    subprocess.run(["java", "-cp", java_path, str(export), str(path), str(source)],
                                   check=True, capture_output=True, timeout=120)
                scaled = tmp / "scaled.mscz"
                pages = tmp / "page.png"
                for old in tmp.glob("page*.png"):
                    old.unlink()
                # The style is applied while converting, then the styled score is rendered.
                subprocess.run([MSCORE, "-S", str(style), "-o", str(scaled), str(source)],
                               check=True, capture_output=True, timeout=300)
                subprocess.run([MSCORE, "-r", f"{DPI:.2f}", "-o", str(pages), str(scaled)],
                               check=True, capture_output=True, timeout=300)
                shutil.copy(tmp / "page-1.png", OUT / name)
                print("ok    ", name, flush=True)
            except (subprocess.SubprocessError, OSError) as e:
                failed.append(name)
                print("FAILED", name, type(e).__name__, flush=True)
    print(f"{len(failed)} failed")


if __name__ == "__main__":
    main()
