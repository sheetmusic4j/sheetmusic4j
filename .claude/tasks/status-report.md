# Status report: rendering accuracy and format gaps

## Summary

- The 95% target is **not reached overall**. MusicXML notes and signs went from 43% (before any work) to
  71%, and the full image from 75% to 89%.
- Every other format now has its own test files, compared with MuseScore on both the AWT and JavaFX
  renderers (`FormatComparisonTest`; the JavaFX half is skipped where no toolkit starts, as on CI).

| Format | Files | Same notes as MusicXML | Notes and signs (mean) | Full image (mean) | At 95% on both |
|---|---|---|---|---|---|
| MusicXML | 45 | reference | 71% | 89% | 5 |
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

## 2026-12-20: regression coverage and real music

**Done**

- Every sample score now takes part in a test: the layout snapshots include `.gp` files and the inputs behind the
  release images (`fxdemo/src/test/resources/regression/`).
- New `RealMusicComparisonTest`: 58 real-music files of all formats drawn with AWT and JavaFX and compared with
  MuseScore references, with a floor per file, like the Lottie4J comparison test.
- Staccatissimo and marcato are drawn (images 22).
- Hidden part names are not printed (images 23).

**Limits**

- Real-music scores are far from MuseScore: mostly under 50% on the symbols measure. Row breaks differ, and one
  different break shifts everything after it. The floors only guard against getting worse.
- ABC and LilyPond references are made from our own MusicXML export, so they check drawing, not reading.
- `lilypond/cary.ly` and `stockhausen-klavierstueckII.ly` have no reference: MuseScore rejects our MusicXML.
- CI runs the JavaFX comparisons headless (`-Pheadless-tests`, JavaFX 26, test runs only). Without the profile
  and without a display they are skipped. The real-music JavaFX tolerance is wider (0.04) for Linux.
- CI cancels a run when a newer push arrives on the same branch, and stops one after 15 minutes.
- `MozartPianoSonata` scores a little lower on symbols (28% to 24%) now that its part name is hidden.

**Next**

1. Row breaking and vertical spacing on multi-line scores.
2. Exports and conversions: `.claude/tasks/export-conversion-accuracy.md` (requested, not started).


## 2026-12-20 (later): companion pictures and further drawing fixes

**Done**, one commit each, images 24-31:

- A file's own system breaks are kept; only a system that does not fit is split further.
- ABC: a new system per source line; a first or second ending closes at its bar line.
- Common and cut time are printed as symbols.
- Key and time changes in the middle of a system are printed (they were invisible).
- MusicXML export writes system breaks.
- Guitar Pro: system layout, octave clefs for guitar and bass, tempo marks and section names.
- `CompanionLayoutTest`: bars per system against the pictures next to the samples. 26 of 37 matched when written;
  the rest are listed in `companion-layout.csv`, mostly dense LilyPond scores and two Guitar Pro files.

**Seen in the pictures, not done:** two-verse ABC lyrics overlap; grace-note runs are drawn wrongly; Guitar Pro tab
staves and chord names are not drawn.

## 2026-12-20 (evening): export accuracy and words

**Done**, one commit each:

- `RoundTripTest` records, per sample and export format, which aspects are lost
  (`core/src/test/resources/roundtrip/losses.csv`). A new loss fails the build.

| Export | Losses before | After | Main gains |
|---|---|---|---|
| MusicXML | most files | 2 kinds on a few files | bar lines, repeats, endings, octave clefs, tuplets |
| ABC | 703 | about 320 | bar lines, breaks, words, markings, titles |
| LilyPond | 689 | about 240 | parts, staves, voices, names, clefs, keys, words |
| MIDI | 1029 | about 700 | title, signatures, tempo, a track per staff, ties held |

- Reader fixes found this way: MusicXML clef octaves and unnumbered clef changes, ABC `:|[2`.
- ABC words follow the ABC rules, and every verse is drawn in all formats (image 33).
- LilyPond 4/4 and 2/2 print as C and cut C (image 32).
- Grace notes: level double beam, flag on a single one, slur below (image 34).

**Behaviour changes to check**

- All lyric verses now take space under the staff; before, only the first was drawn.
- MIDI export writes an extra first track and one track per staff.

**Limits**

- "Losses" count file and aspect pairs as read back by our own readers. No `lilypond`, `abc2midi` or other outside
  program checked the exports, except MuseScore for MusicXML.
- MuseScore calls two MusicXML exports corrupt (`cary.ly`, `stockhausen-klavierstueckII.ly`).

**Next**

1. Guitar Pro tab staves and chord names.
2. Words-only directions and part groups in the ABC and LilyPond writers.
3. Row breaking on multi-line real-music scores.

## 2026-12-20 (night): Guitar Pro

- Chord names are imported and printed (image 35).
- Guitars and basses get a tablature staff with fret numbers (image 36); `MarkingCategory.TABLATURE` hides it.
  `Note.tabPosition` and `Part.tabStrings` are new, as is `StaffLayout.lines`. Tablature is not written to
  MusicXML yet; let-ring, slides and hammer-ons are not imported.

- ABC export is one tune with `V:` voices and `%%score` (losses 311 to about 190); the reader shows `"^text"`
  annotations (image 37).
- LilyPond export writes part groups and bold or italic text (losses 242 to about 225).
- Row breaking: a lone last bar is avoided by squeezing bars to 85% (image 38). Three LilyPond samples now match or
  come closer to their pictures. Squeezing every score more was tried and rejected: it matched MuseScore more often
  but moved away from the LilyPond and Guitar Pro pictures and dropped the four-line fixtures. Multi-line scores such
  as Telemann still break earlier than MuseScore.
