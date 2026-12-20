\version "2.24.0"
\new Staff { \clef treble \key c \major \numericTimeSignature \time 4/4
    \bar ".|:" c''4 d''4 e''4 c''4 | 
    e''4 f''4 g''2 | 
    g''8[ a''8] g''8[ f''8] e''4 c''4 | 
    \set Score.repeatCommands = #'((volta "1.")) c''4 g'4 c''2 \bar ":|." | 
    \set Score.repeatCommands = #'((volta "2.")) d''4 g'4 d''2 \set Score.repeatCommands = #'((volta #f)) \bar "|."
  }
