package com.sheetmusic4j.engraving.page;

import com.sheetmusic4j.core.model.Note;
import com.sheetmusic4j.engraving.glyph.MarkingCategory;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.MeasureLayout;
import com.sheetmusic4j.engraving.layout.NoteAnchor;
import com.sheetmusic4j.engraving.layout.StaffLayout;
import com.sheetmusic4j.engraving.placement.TextPlacement;

import java.util.List;

/**
 * The tablature staff under a fretted part: one line per string, the bar lines of the staff above, and each
 * note's fret number at the x of its notehead.
 */
final class TablatureLayout {

    /** Distance between two strings, in staff line gaps. */
    private static final double LINE_GAP_GAPS = 1.4;
    private static final double FONT_SIZE_GAPS = 1.25;
    private static final double CLEF_X_GAPS = 1.3;

    private TablatureLayout() {
    }

    static StaffLayout layout(StaffLayout above, int strings, double y, LayoutOptions options,
                              List<NoteAnchor> anchors, List<TextPlacement> texts) {
        double gap = options.staffLineGap();
        double lineGap = gap * LINE_GAP_GAPS;
        double fontSize = gap * FONT_SIZE_GAPS;
        // Endings are bracketed over the staff above only.
        List<MeasureLayout> measures = above.measures().stream()
                .map(m -> new MeasureLayout(m.number(), m.x(), m.width(), m.startQuarters(), m.endQuarters(),
                        m.barline(), m.leadingBarline(), m.leadingBarlineX(), null))
                .toList();
        StaffLayout staff = new StaffLayout(above.x(), y, above.width(), lineGap, measures, List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), strings);

        // The clef is the word TAB, one letter under the other, centred on the staff.
        double letterHeight = (strings - 1) * lineGap / 3.0;
        for (int i = 0; i < 3; i++) {
            texts.add(new TextPlacement("TAB".substring(i, i + 1), above.x() + gap * CLEF_X_GAPS,
                    y + letterHeight * (i + 0.5) + fontSize * 0.35, fontSize, TextPlacement.Align.CENTER,
                    MarkingCategory.TABLATURE));
        }
        for (NoteAnchor anchor : anchors) {
            if (anchor.elementRef() instanceof Note note && !note.tieStop()) {
                note.tabPosition()
                        .filter(position -> position.string() <= strings)
                        .ifPresent(position -> texts.add(new TextPlacement(Integer.toString(position.fret()),
                                anchor.x(), staff.lineY(position.string() - 1) + fontSize * 0.35, fontSize,
                                TextPlacement.Align.CENTER, MarkingCategory.TABLATURE)));
            }
        }
        return staff;
    }
}
