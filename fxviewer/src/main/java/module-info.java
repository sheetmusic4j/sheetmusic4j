/**
 * Sheetmusic4J JavaFX controls: {@code SheetView}, {@code StripSheetView}, {@code NodeSheetView} and
 * {@code FlyOverSheetView} (package {@code view}), drawing through the render module's {@code ScorePainter} onto
 * the JavaFX surfaces of package {@code surface}.
 */
module com.sheetmusic4j.fxviewer {
    requires transitive com.sheetmusic4j.render;
    requires transitive javafx.graphics;

    exports com.sheetmusic4j.fxviewer.view;
    exports com.sheetmusic4j.fxviewer.surface;
}
