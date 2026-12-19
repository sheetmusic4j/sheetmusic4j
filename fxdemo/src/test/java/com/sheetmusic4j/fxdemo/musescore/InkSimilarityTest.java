package com.sheetmusic4j.fxdemo.musescore;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the metric itself: a lenient metric would make every comparison pass. */
class InkSimilarityTest {

    /** A staff with four "noteheads", the last three shifted right by {@code shift}. */
    private static BufferedImage staff(int shift, boolean notes) {
        BufferedImage image = new BufferedImage(400, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 400, 100);
        g.setColor(Color.BLACK);
        for (int i = 0; i < 5; i++) {
            g.fillRect(10, 30 + i * 10, 380, 1);
        }
        for (int i = 0; notes && i < 4; i++) {
            g.fillOval(30 + i * 80 + (i > 0 ? shift : 0), 45, 12, 10);
        }
        g.dispose();
        return image;
    }

    @Test
    void identicalImagesScoreOne() {
        InkSimilarity.Result r = InkSimilarity.compare(staff(0, true), staff(0, true));
        assertEquals(1.0, r.symbols(), 1e-9);
        assertEquals(1.0, r.full(), 1e-9);
    }

    @Test
    void blankPageScoresZero() {
        InkSimilarity.Result r = InkSimilarity.compare(
                new BufferedImage(400, 100, BufferedImage.TYPE_BYTE_BINARY) {
                    {
                        Graphics2D g = createGraphics();
                        g.setColor(Color.WHITE);
                        g.fillRect(0, 0, 400, 100);
                        g.dispose();
                    }
                }, staff(0, true));
        assertEquals(0.0, r.full(), 1e-9);
    }

    @Test
    void misplacedNotesAreNotHiddenByStaffLines() {
        InkSimilarity.Result r = InkSimilarity.compare(staff(20, true), staff(0, true));
        assertTrue(r.symbols() < 0.5, "symbols " + r.symbols());
    }
}
