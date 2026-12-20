\version "2.24.0"
\new PianoStaff \with { instrumentName = "Piano" } <<
  \new Staff { \clef treble \key c \major \numericTimeSignature \time 4/4
    << { e''4(\mf f''4 g''4 a''4) | 
    b''2\< a''4 g''4\! | 
    f''4.\f e''8 d''4 c''4 | 
    b'2~ b'4 r4 \bar "|." } \\ { c''2 e''2 | 
    d''2 c''2 | 
    a'2 f'2 | 
    g'2~ g'4 r4 \bar "|." } >>
  }
  \new Staff { \clef bass \key c \major \numericTimeSignature \time 4/4
    c8[ g8] e8[ g8] c8[ g8] e8[ g8] | 
    b,8[ g8] d8[ g8] c8[ a8] e8[ a8] | 
    <f, c>2 <d a>2 | 
    <g, d>2 g4 r4 \bar "|."
  }
>>
