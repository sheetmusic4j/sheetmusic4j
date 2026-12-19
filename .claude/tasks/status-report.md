# Status report: rendering accuracy and format gaps

## Summary

- The 95% target is **not reached overall**. 4 of 45 test scores are at or above 95% on both measures.
- Mean similarity to MuseScore went from 43% to 68% on notes and signs, and from 75% to 88% including
  staff lines. ("Before" is the untouched renderer on the same fixtures.)
- `mvn -o verify` passed at `51b2e93` on macOS. See the CI note under Pending.

| Group | Scores | Notes and signs (mean) | Full image (mean) |
|---|---|---|---|
| 1xx one measure | 16 | 88% | 96% |
| 2xx one line | 16 | 67% | 90% |
| 3xx several lines | 4 | 52% | 87% |
| 4xx several staves | 5 | 55% | 85% |
| 5xx complex pages | 4 | 27% | 52% |

## Done

| Commit | Change | Formats | Images |
|---|---|---|---|
| `1456c73` | MuseScore comparison test and 45 `rendertest-*` fixtures | test only | - |
| `46806d1` | Bar lines, repeats, volta endings read | MusicXML | 01 |
| `039019c` | File's system breaks followed when they fit | MusicXML | 02 |
| `cfd7805` | No bar line left of a single staff | all | 03 |
| `863c8f0` | Repeats, endings, double and final bar lines | Guitar Pro | 04 |
| `aab69cd` | Final bar line | MIDI | 05 |
| `b930f74` | Fermata and tenuto | MusicXML, ABC, LilyPond | 06-08 |
| `1c361c9` | Hairpins ending at a bar line, hairpin height | all with hairpins | 09 |
| `6c638b3` | Volta brackets no longer overlap the title | all with endings | 10 |
| `0f01e5d` | Spacing of clef, key, time signature and first note | all | 11 |
| `f63f723` | Staff and system spacing | all | 12 |
| `2c32cf7` | Dynamics and hairpins | ABC | 13 |

The images and their release-note sentences are in `docs/release-images/`; each has its own commit.

## Behaviour changes to check

- Default `staffSpacing` is 65 (was 60) and systems stand a further two staff spaces apart, so default
  pages are a little taller.
- A single staff no longer has a left bar line (`SystemBarlineTest` updated).
- MusicXML line breaks are now followed, but only when every line fits the width.
- `Articulation` gained `TENUTO` and `FERMATA`: code with an exhaustive `switch` over it must handle them.
- Some comparison floors went down after a change; the commit message says which and why.

## Pending

- **Push**: this session did not push. The other session (sheetmusic-d9) pushes and watches CI;
  `origin/main` was at `3b473fa` when this was written, so later commits still need pushing.
- **CI**: the comparison floors were recorded on macOS. Linux text fonts differ, so titled or lyric fixtures
  may fail there.

## Next steps

See `rendering-accuracy.md`. First: the extra height reserved per system, then note spacing, then beams.

## Spend

Estimated, not measured (this session cannot read its cost): under $60 of the $200 budget, a deliberately
high figure. No subagents were used.
