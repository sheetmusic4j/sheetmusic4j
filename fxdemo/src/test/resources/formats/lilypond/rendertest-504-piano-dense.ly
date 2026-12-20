\version "2.24.0"
\header {
  title = "RENDER TEST 504 - not real music"
  composer = "Sheetmusic4J"
}
\new PianoStaff \with { instrumentName = "Piano" } <<
  \new Staff { \clef treble \key c \major \numericTimeSignature \time 4/4
    c''16(\p[ e''16 g''16 c'''16)] b''8-.[ g''8-.] \tuplet 3/2 { a''8[ f''8 d''8] } e''4-> | 
    d''4. e''16[ f''16] g''4 \slashedGrace a''8 g''4 | 
    fis''16\<[ g''16 a''16 b''16] c'''8[ bes''8] a''4 gis''4\! | 
    c'''2\fermata\f r2 | \break 
    c''16(\p[ e''16 g''16 c'''16)] b''8-.[ g''8-.] \tuplet 3/2 { a''8[ f''8 d''8] } e''4-> | 
    d''4. e''16[ f''16] g''4 \slashedGrace a''8 g''4 | 
    fis''16\<[ g''16 a''16 b''16] c'''8[ bes''8] a''4 gis''4\! | 
    c'''2\fermata\f r2 | \break 
    c''16(\p[ e''16 g''16 c'''16)] b''8-.[ g''8-.] \tuplet 3/2 { a''8[ f''8 d''8] } e''4-> | 
    d''4. e''16[ f''16] g''4 \slashedGrace a''8 g''4 | 
    fis''16\<[ g''16 a''16 b''16] c'''8[ bes''8] a''4 gis''4\! | 
    c'''2\fermata\f r2 \bar "|."
  }
  \new Staff { \clef bass \key c \major \numericTimeSignature \time 4/4
    <c g e'>2 <d g f'>2 | 
    b,8[ d8] g8[ d8] c8[ e8] g8[ e8] | 
    d4 fis4 <bes, f>4 <e b>4 | 
    <c, c>2\fermata r2 | \break 
    <c g e'>2 <d g f'>2 | 
    b,8[ d8] g8[ d8] c8[ e8] g8[ e8] | 
    d4 fis4 <bes, f>4 <e b>4 | 
    <c, c>2\fermata r2 | \break 
    <c g e'>2 <d g f'>2 | 
    b,8[ d8] g8[ d8] c8[ e8] g8[ e8] | 
    d4 fis4 <bes, f>4 <e b>4 | 
    <c, c>2\fermata r2 \bar "|."
  }
>>
