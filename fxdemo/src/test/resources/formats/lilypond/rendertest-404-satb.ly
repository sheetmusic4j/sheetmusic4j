\version "2.24.0"
\new StaffGroup <<
\new Staff \with { instrumentName = "Soprano" } { \clef treble \key c \major \numericTimeSignature \time 4/4
    e''4 f''4 g''2 | 
    f''4 e''4 d''2 | 
    e''1 \bar "|."
  }
\new Staff \with { instrumentName = "Alto" } { \clef treble \key c \major \numericTimeSignature \time 4/4
    c''4 c''4 b'2 | 
    c''4 c''4 b'2 | 
    c''1 \bar "|."
  }
\new Staff \with { instrumentName = "Tenor" } { \clef bass \key c \major \numericTimeSignature \time 4/4
    g4 a4 d'2 | 
    a4 g4 g2 | 
    g1 \bar "|."
  }
\new Staff \with { instrumentName = "Bass" } { \clef bass \key c \major \numericTimeSignature \time 4/4
    c4 f4 g2 | 
    f4 c4 g,2 | 
    c1 \bar "|."
  }
>>
