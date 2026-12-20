# Status report: rendering accuracy and format gaps

## Summary

- The 95% target is **not reached overall**. MusicXML notes and signs went from 43% (before any work) to
  69%, and the full image from 75% to 88%.
- Every other format now has its own test files, compared with MuseScore on both the AWT and JavaFX
  renderers (`FormatComparisonTest`; the JavaFX half is skipped where no toolkit starts, as on CI).

| Format | Files | Same notes as MusicXML | Notes and signs (mean) | Full image (mean) | At 95% on both |
|---|---|---|---|---|---|
| MusicXML | 45 | reference | 69% | 88% | 4 |
| ABC | 45 | 45 | 70% | 89% | 1 |
| LilyPond | 45 | 45 | 69% | 89% | 1 |
| MIDI | 42 | 41 | 70% | 91% | 1 |
| Guitar Pro | 42 | 42 | 71% | 90% | 1 |

## Done in the second session

| Commit subject | Formats | Images |
|---|---|---|
| Compare ABC, LilyPond, MIDI and Guitar Pro files with MuseScore | test only | - |
| Apply the length written after an ABC chord | ABC | 14 |
| Use the clef named in an ABC key field | ABC | 15 |
| Read ABC tunes with several voices | ABC | 16 |
| Write proper notation when importing MIDI | MIDI | 17, 18 |
| Import Guitar Pro ties | Guitar Pro | 19 |
| Space notes within a measure more like MuseScore | all | 20 |
| Slant beams like MuseScore | all | 21 |

The first session's changes are images 01-13. Release-note sentences are in `docs/release-images/README.md`.

## Behaviour changes to check

- MIDI import is largely new: chords, voices, ties, beams, grand staves, key/time/tempo and names. Parts are
  no longer named "Part 1" when a track has no name.
- ABC: `V:` voices now play together instead of one after another.
- `RenderSurface` has a new default method `fillQuad`; custom surfaces draw flat beams until they override it.
- Note spacing and beams change the layout of nearly every score.
- From the first session: default `staffSpacing` 65, no left bar line on a single staff, MusicXML line breaks
  followed when they fit, `Articulation` gained `TENUTO` and `FERMATA`.

## Pending

- Part names: MuseScore shows the name on the first line only and does not indent later lines; we repeat and
  indent every line. This is a large part of the difference on multi-staff scores.
- MIDI cannot state a pickup bar (the one remaining note difference).
- Guitar Pro files here are generated; dynamics, slurs and fermatas are still not imported, and real Guitar
  Pro exports were not compared.
- ABC and LilyPond are compared with MuseScore's picture of the same music; no ABC or LilyPond renderer was
  used.

## Next steps

Part names per line, then `rendering-accuracy.md`: extra height per system, then line widths and fonts.

## Spend

Neither session can read its cost. The first estimated under $60; the second is estimated at well under $100
more. Check the account's usage page against the $200 budget.
