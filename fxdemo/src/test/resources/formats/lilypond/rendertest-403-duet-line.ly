\version "2.24.0"
\new StaffGroup <<
\new Staff \with { instrumentName = "Flute" } { \clef treble \key c \major \numericTimeSignature \time 4/4
    g''4 e''4 c''4 e''4 | 
    f''2 d''2 | 
    e''8[ f''8] g''8[ a''8] g''2 | 
    c''1 \bar "|."
  }
\new Staff \with { instrumentName = "Cello" } { \clef bass \key c \major \numericTimeSignature \time 4/4
    c2 e2 | 
    d4 f4 g2 | 
    c4 e4 g4 e4 | 
    c1 \bar "|."
  }
>>
