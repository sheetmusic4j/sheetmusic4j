\version "2.24.0"
\new PianoStaff \with { instrumentName = "Piano" } <<
  \new Staff { \clef treble \key c \major \numericTimeSignature \time 4/4
    e''8[ e''8] f''8[ g''8] g''8[ f''8] e''8[ d''8] | 
    c''4 d''4 e''4. d''8 | 
    d''4 d''8[ e''8] c''4 d''4 | 
    e''2 d''2 | \break 
    e''8[ e''8] f''8[ g''8] g''8[ f''8] e''8[ d''8] | 
    c''4 d''4 e''4. d''8 | 
    d''4 d''8[ e''8] c''4 d''4 | 
    e''2 d''2 | \break 
    e''8[ e''8] f''8[ g''8] g''8[ f''8] e''8[ d''8] | 
    c''4 d''4 e''4. d''8 | 
    d''4 d''8[ e''8] c''4 d''4 | 
    e''2 d''2 \bar "|."
  }
  \new Staff { \clef bass \key c \major \numericTimeSignature \time 4/4
    <c e>2 <b, d>2 | 
    c4 g,4 c2 | 
    g,2 <e g>2 | 
    c4 e4 g2 | \break 
    <c e>2 <b, d>2 | 
    c4 g,4 c2 | 
    g,2 <e g>2 | 
    c4 e4 g2 | \break 
    <c e>2 <b, d>2 | 
    c4 g,4 c2 | 
    g,2 <e g>2 | 
    c4 e4 g2 \bar "|."
  }
>>
