\version "2.24.0"
\new PianoStaff \with { instrumentName = "Piano" } <<
  \new Staff { \clef treble \key c \major \numericTimeSignature \time 4/4
    c''4 d''4 e''4 f''4 | 
    g''8[ f''8] e''8[ d''8] c''4 e''4 | 
    d''2 b'2 | 
    c''1 \bar "|."
  }
  \new Staff { \clef bass \key c \major \numericTimeSignature \time 4/4
    c2 g2 | 
    e4 g4 c'2 | 
    g,4 b,4 d4 g4 | 
    <c e g>1 \bar "|."
  }
>>
