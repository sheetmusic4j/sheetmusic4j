# Task: exports and conversions keep all the information

Requested 2026-12-20. Start after the real-music comparison work (`RealMusicComparisonTest`).

Goal: saving a score, or converting it from one format to another, loses nothing the target format can
express. Writers: MusicXML, MIDI, ABC, LilyPond (Guitar Pro is import only).

## Plan

1. **Inventory** what each writer emits against the model (notes, voices, staves, ties, slurs, beams, tuplets,
   articulations, dynamics, wedges, lyrics, chord symbols, bar lines, repeats, endings, key/time/clef changes,
   tempo, titles, creators, part names and groups). Write it down as a table of what the format can express and
   what the writer does today.
2. **Round-trip tests**, per writer: load, save, load again, compare a canonical description of both scores.
   Use the `rendertest-*` fixtures and the real music files. Record known losses per file, so that a new loss
   fails the build and a fixed one is removed from the list.
3. **Conversion tests**: every reader to every writer, same comparison, ignoring only what the target format
   cannot express (listed in step 1).
4. **External validation**: MusicXML against the official XSD; open the MusicXML and MIDI exports in MuseScore.
   ABC and LilyPond have no validator installed.
5. Fix the losses, one commit each.

## Known failures to start from

MuseScore 4.7.8 rejects the MusicXML that Sheetmusic4J writes for
`fxdemo/src/test/resources/lilypond/cary.ly` and `stockhausen-klavierstueckII.ly`.

Seen while working on the drawing:

- The ABC and LilyPond writers write no articulations at all.
- The MusicXML writer writes no `<beam>` for a note that is flagged on purpose, so MuseScore beams it again
  when a whole score has no beams (`abcsamples/accidentals.abc`).

## Progress 2026-12-20

- Steps 1 and 2 are covered by `RoundTripTest` (core): every sample to MusicXML, MIDI, ABC and LilyPond, with the
  lost aspects per file in `core/src/test/resources/roundtrip/losses.csv`.
- MusicXML fixed: bar lines, repeats, endings, octave clefs (export and import), tuplet ratios, unnumbered clef
  changes, empty part names. Left: a `::` repeat comes back as two bar lines.
- ABC fixed: bar lines, repeats, endings, system breaks, beaming, directions, chord symbols, lyrics, articulations,
  grace notes, clefs, common/cut time (losses 703 to about 325 across all samples). Also a reader bug: `:|[2` lost the
  repeat. Left: free text, several voices per tune, partial slurs, ties in chords.

- LilyPond fixed: one score for all parts with staves, voices and names; clefs, keys, pickups, long bars, repeats,
  system breaks, beaming, grace notes, articulations, dynamics, lyrics per verse (losses 689 to about 265). No
  `lilypond` binary is installed here, so the output is only checked with our own reader.
- Known limit: MuseScore calls the MusicXML of `cary.ly` and `stockhausen-klavierstueckII.ly` corrupt (it opens them
  with `-f`): tuplets cross bar lines and a first voice starts 3/10 into its bar.
- MIDI fixed: title, time and key signatures, tempo, a named track per staff, tied notes held (losses 1029 to about
  700; the rest is mostly what MIDI cannot hold).
