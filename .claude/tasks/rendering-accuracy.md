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

Seen in overlays of the first run; "not read" was checked by searching `MusicXmlReader`.

- [ ] **1. System breaks.** `<print new-system="yes">` is not read (the model and `RowPlan` already support
      `forceSystemBreak`). Affects 3xx, 405, 502, 504. Likely the biggest gain.
- [ ] **2. Bar lines, repeats, voltas.** `<barline>`, `<repeat>`, `<ending>` are not read; the final
      light-heavy bar line is missing everywhere. A single staff also gets a left bar line that MuseScore
      does not draw. (503, all fixtures)
- [ ] **3. Measure start spacing.** Clef, time signature and first note sit further left than in MuseScore
      (first note about 20 px), which shifts every following note. Compare `MeasureStart` with MuseScore's
      distances (102, all 1xx). Biggest lever on `symbols` for simple cases.
- [ ] **4. Note spacing within a measure.** After step 3, tune the weights in `spacing` (201-210).
- [ ] **5. Line widths and fonts.** Staff lines, stems, bar lines, beams, ledger lines: take the values from
      MuseScore's `<line-width>` defaults in any fixture `.musicxml`. Text uses a sans font; MuseScore uses
      a serif (Edwin) for titles, part names and lyrics (212, 502).
- [ ] **6. Beams.** Ours are horizontal where MuseScore slants them; stem lengths follow (104, 105).
- [ ] **7. Fermata and tenuto** are not drawn (207, 504).
- [ ] **8. Hairpins.** A diminuendo renders as a single vertical stroke; crescendo is too tall (208, 504).
- [ ] **9. Slurs and ties**: end points, height, thickness (206, 210). Tuplet number size (209).
- [ ] **10. Multi-staff layout**: staff and system distance, brace, brackets, part names (4xx, 5xx).
- [ ] **11. Re-measure** and add fixtures for what is not covered yet: clef/key/time changes mid-score,
      multi-page, cross-staff beams, pedal, octave lines, chord symbols, multi-measure rests, tab, percussion.

## Caveats

- 95% on `symbols` with a 2 px tolerance means near-identical layout. If a fixture stalls because of a
  deliberate difference from MuseScore, keep its floor in `baseline.csv` and note the reason here.
- Floors were measured on macOS. CI runs on Linux, where text fonts differ; titled and lyric fixtures may
  need attention on the first CI run.
- `CompareFxViewWithReferenceTest` compares whole images including white paper with a 0.05 floor, so it
  only catches collapse. Do not use it to judge accuracy.
