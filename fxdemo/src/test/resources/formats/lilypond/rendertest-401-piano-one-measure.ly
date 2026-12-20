\version "2.24.0"
\new PianoStaff \with { instrumentName = "Piano" } <<
  \new Staff { \clef treble \key c \major \numericTimeSignature \time 4/4
    c''4 e''4 g''4 c'''4 \bar "|."
  }
  \new Staff { \clef bass \key c \major \numericTimeSignature \time 4/4
    <c g>2 <e g>2 \bar "|."
  }
>>
