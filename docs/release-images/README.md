# Release images: rendering improvements

Each pair is the same score at the same size, rendered by the commit before the change and by the
change itself. Sources are in `sources/`; they are synthetic test scores, not real music.

| Pair | Format | What changed |
|---|---|---|
| `01-bar-lines-repeats` | MusicXML | Repeat signs, first and second endings and the final bar line are now drawn. |
| `02-system-breaks` | MusicXML | The line breaks chosen in the file are followed when every line fits the width. |
| `03-single-staff-bar-line` | All formats | A single staff no longer has a bar line at its left edge. |
| `04-guitarpro-repeats` | Guitar Pro | Repeats, alternate endings, double bars and the final bar line are imported. |
| `05-midi-final-bar` | MIDI | An imported MIDI file now ends with a final bar line. |
| `06-musicxml-fermata-tenuto` | MusicXML | Fermatas and tenuto marks are now drawn. |
| `07-abc-fermata-tenuto` | ABC | `H`, `!fermata!` and `!tenuto!` are now read and drawn. |
| `08-lilypond-fermata-tenuto` | LilyPond | `\fermata`, `\tenuto` and `--` are now read and drawn. |
| `09-hairpins` | MusicXML, LilyPond | Hairpins ending at a bar line are drawn at full length instead of as a stroke, and are less tall. |
| `10-volta-brackets` | All formats with endings | First and second ending brackets no longer overlap the title, and look like standard volta brackets. |
| `11-measure-start-spacing` | All formats | Clef, key signature, time signature and first note have the breathing room of standard engraving. |
| `12-system-spacing` | All formats | Lines of music are spaced like standard engraving, with more air between systems. |
| `13-abc-dynamics` | ABC | Dynamics (`!p!`, `!f!`, ...) and hairpins are now read and drawn. |
| `14-abc-chord-lengths` | ABC | A length written after a chord, such as `[CEG]4`, is now applied to its notes. |
| `15-abc-clef` | ABC | The clef named on the `K:` line (bass, alto, tenor) is now used. |
| `16-abc-voices` | ABC | Several `V:` voices now play together, on a grand staff or shared staff as `%%score` says, instead of following each other. |
| `17-midi-notation` | MIDI | Chords, voices, ties, beams and triplets are now written; tracks of one instrument form a grand staff with a bass clef. |
| `18-midi-key-time` | MIDI | Key and time signatures, tempo, title and track names are read from the file. |
| `19-guitarpro-ties` | Guitar Pro | Tied notes are now read and drawn. |
| `20-note-spacing` | All formats | Notes within a bar are spaced more like MuseScore. |
| `21-beam-slant` | All formats | Beams follow the line of their notes, as in engraved music, instead of always being flat. |
| `22-wedge-articulations` | MusicXML, ABC, LilyPond | Staccatissimo and marcato marks are drawn as their own wedges instead of being lost or shown as staccato and accent. |
| `23-hidden-part-names` | MusicXML | Part names that the file marks as not printed are no longer drawn. |
| `24-document-breaks` | MusicXML, LilyPond | The systems laid out in the file are kept when their measures fit with a little squeezing, instead of being dropped as soon as one row is too wide. |
| `25-abc-line-breaks` | ABC | Each line of the tune is a line of the score, as ABC intends; MusicXML export keeps these breaks. |
| `26-abc-endings` | ABC | A first or second ending stops at its bar line instead of running to the end of the tune. |
| `27-common-time` | ABC, MusicXML | Common and cut time are printed as the C symbols instead of 4/4 and 2/2. |
| `28-mid-row-changes` | All formats | A key or time change in the middle of a system is printed there; before it was invisible, or forced a new system in ABC. |
| `29-guitarpro-layout` | Guitar Pro | The bars per system stored in the file are kept. |
| `30-guitarpro-octave` | Guitar Pro | Guitar and bass tracks are written an octave above where they sound, as in Guitar Pro. |
| `31-guitarpro-marks` | Guitar Pro | Tempo marks and section names are shown. |
| `32-lilypond-common-time` | LilyPond | 4/4 is printed as C and 2/2 as cut C, as LilyPond does |
| `33-abc-lyrics` | ABC (all formats for verses) | Syllables follow the hyphens, holds and bar jumps of the words line, and every verse is drawn |
| `34-grace-notes` | All | Grace-note runs have a nearly level double beam, single ones a flag, and the slur runs below |
| `35-guitarpro-chords` | Guitar Pro | Chord names are imported and printed above the staff |
| `36-guitarpro-tablature` | Guitar Pro | Guitars and basses get a tablature staff with the fret of every note |
| `37-abc-annotations` | ABC | Text annotations such as Fine are shown, above any chord symbol |
| `38-last-bar-line` | All formats | Bars are squeezed a little instead of leaving a single bar on the last line |
