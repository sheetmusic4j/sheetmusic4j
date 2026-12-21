package com.sheetmusic4j.core.musescore;

import static com.sheetmusic4j.core.musescore.MuseXml.blankToNull;
import static com.sheetmusic4j.core.musescore.MuseXml.child;
import static com.sheetmusic4j.core.musescore.MuseXml.children;
import static com.sheetmusic4j.core.musescore.MuseXml.plain;
import static com.sheetmusic4j.core.musescore.MuseXml.text;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.w3c.dom.Element;

import com.sheetmusic4j.core.model.Creator;
import com.sheetmusic4j.core.model.Score;

/** The title, subtitle and creators of a score, from its title frame or else its metadata tags. */
final class MuseMetadata {

    private static final String COMPOSER = "composer";
    private static final String LYRICIST = "lyricist";

    private final Map<String, String> frameTexts = new HashMap<>();
    private boolean hasFrame;

    private MuseMetadata() {
    }

    static void apply(Element score, Score.Builder result) {
        MuseMetadata frame = new MuseMetadata();
        frame.readFrames(score);
        // The metaTags hold MuseScore's placeholders ("Untitled score") whenever the frame text was edited, so
        // they are only a fallback for scores without a title frame.
        Map<String, String> meta = new HashMap<>();
        children(score, "metaTag").forEach(tag -> meta.put(tag.getAttribute("name"), tag.getTextContent().trim()));
        Map<String, String> source = frame.hasFrame ? frame.frameTexts : meta;
        String titleKey = frame.hasFrame ? "title" : "workTitle";
        result.workTitle(blankToNull(source.get(titleKey)));
        result.movementTitle(blankToNull(source.get("subtitle")));
        add(result, COMPOSER, source.get(COMPOSER));
        add(result, LYRICIST, source.get(LYRICIST));
        add(result, "arranger", meta.get("arranger"));
    }

    /** The first text of each style in the frames at the top of the score. */
    private void readFrames(Element score) {
        for (Element staff : children(score, "Staff")) {
            for (Element box : children(staff, null)) {
                if (box.getTagName().endsWith("Box")) {
                    hasFrame = true;
                    children(box, "Text").forEach(this::readText);
                }
            }
        }
    }

    private void readText(Element text) {
        String style = text(text, "style");
        String value = plain(child(text, "text"));
        if (style != null && !value.isBlank()) {
            frameTexts.putIfAbsent(style.toLowerCase(Locale.ROOT), value);
        }
    }

    private static void add(Score.Builder result, String role, String name) {
        Creator creator = Creator.of(role, blankToNull(name));
        if (creator != null) {
            result.addCreator(creator);
        }
    }
}
