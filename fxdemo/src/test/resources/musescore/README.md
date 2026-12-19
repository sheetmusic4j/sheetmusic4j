# Rendering test scores - not music to play

Every `rendertest-*` file here is synthetic test material for `MuseScoreComparisonTest`. Do not edit
them by hand: change `fxdemo/tools/generate_musescore_fixtures.py` and run it again (needs MuseScore 4).

| Prefix | Content |
|---|---|
| `rendertest-1xx` | one measure, one notation feature |
| `rendertest-2xx` | one full line |
| `rendertest-3xx` | several lines |
| `rendertest-4xx` | several staves / parts |
| `rendertest-5xx` | complex pages |

Per case: `.mscz` (MuseScore source), `.musicxml` (input for Sheetmusic4J), `.png` (reference used by
the test), `.pdf` (same page, for reading).
