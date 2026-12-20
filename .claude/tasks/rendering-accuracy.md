# Task: bring the engraving to >= 95% of MuseScore

Goal: every `rendertest-*` fixture scores **>= 95% on both metrics** in `MuseScoreComparisonTest`.
"Sheet rendering" here means `Engraver` + `ScorePainter`, which the JavaFX views and the headless test share.

## The harness

| What | Where (under `fxdemo/`) |
|---|---|
| Case definitions + MuseScore conversion | `tools/generate_musescore_fixtures.py` |
| Fixtures (`.mscz`, `.musicxml`, `.pdf`, `.png`) | `src/test/resources/musescore/` |
| Test and metric | `src/test/java/com/sheetmusic4j/fxdemo/musescore/` |
| Regression floors | `src/test/resources/musescore/baseline.csv` |
| Output: scores, renderings, overlays | `target/musescore-compare/` |

    mvn -pl fxdemo -am test -Dtest='MuseScoreComparisonTest,InkSimilarityTest' -Dsurefire.failIfNoSpecifiedTests=false
    # after an improvement, raise the floors
    ... -Dsheetmusic4j.musescore.update=true

Overlays: black = both, red = only Sheetmusic4J, blue = only MuseScore.

**Metrics** (ink only, so white paper does not count; 2 px = 0.2 staff space tolerance; aligned on the
first staff): `full` includes staff lines and mostly reflects system and staff placement; `symbols`
removes horizontal runs >= 40 px and reflects noteheads, stems, signs and text. `symbols` is the strict one.

## Loop for every step

1. Pick the next step, open the overlays of the listed fixtures.
2. Fix in `core` / `engraving` / `render` (see module rules in `CLAUDE.md`), with a unit test there.
3. Run the comparison. No fixture may drop below its floor; then update the floors.
4. `LayoutSnapshotTest` changes on any layout change: regenerate only when intended
   (`-Dsheetmusic4j.snapshots.update=true`). Run `mvn verify` before finishing.

A floor may be lowered only when a correct fix moves a score down; say why in the commit.

## Next steps (in this order)

Done: system breaks, bar lines/repeats/voltas, measure start spacing, fermata/tenuto, hairpin length,
staff and system spacing, note spacing (partly), beam slant. See `status-report.md` for commits and scores.

- [ ] **1. Extra height per system.** Dynamics and hairpins reserve room that MuseScore does not, which
      pushes later systems down (501, 504, the weakest fixtures). Reserve only what the content needs.
- [ ] **2. Note spacing within a measure** (201-216, 301-304).
- [ ] **3. Row breaking.** Our natural measure width is larger than MuseScore's, so we wrap earlier and then
      ignore the file's breaks on dense pages (503, 504). Follows from step 2.
- [x] **4. Beams** slant with their notes; beamed stems may be shorter.
- [ ] **5. Line widths and fonts.** Staff lines, stems, bar lines: take the values from MuseScore's
      `<line-width>` defaults in any fixture `.musicxml`. Titles, part names and lyrics use a sans font;
      MuseScore uses a serif (Edwin).
- [ ] **6. Slurs and ties**: end points, height, thickness (206, 210). Tuplet number size (209).
- [ ] **7. Multi-staff layout**: brace, brackets, part names, bar lines spanning a grand staff (4xx, 5xx).
- [ ] **8. Not yet modelled or read**: fermatas on rests; Guitar Pro dynamics, slurs and fermatas; MIDI key
      signature (always C major).
- [ ] **9. Add fixtures** for clef/key/time changes mid-score, multi-page, cross-staff beams, pedal, octave
      lines, chord symbols, multi-measure rests, tab, percussion.

MuseScore draws filled noteheads about 1.2x larger than Bravura's `noteheadBlack` (whole notes and clefs
match). This is left as it is: it would change the look of every score to imitate one program.

## Caveats

- 95% on `symbols` with a 2 px tolerance means near-identical layout. If a fixture stalls because of a
  deliberate difference from MuseScore, keep its floor in `baseline.csv` and note the reason here.
- Floors were measured on macOS. CI runs on Linux, where text fonts differ; titled and lyric fixtures may
  need attention on the first CI run.
- `CompareFxViewWithReferenceTest` compares whole images including white paper with a 0.05 floor, so it
  only catches collapse. Do not use it to judge accuracy.
