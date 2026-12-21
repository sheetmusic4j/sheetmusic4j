package com.sheetmusic4j.fxdemo.musescore;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import com.sheetmusic4j.core.model.Score;
import com.sheetmusic4j.engraving.Engraver;
import com.sheetmusic4j.engraving.layout.LayoutMode;
import com.sheetmusic4j.engraving.layout.LayoutOptions;
import com.sheetmusic4j.engraving.layout.LayoutResult;
import com.sheetmusic4j.fxviewer.view.FlyOverSheetView;
import com.sheetmusic4j.fxviewer.view.StripSheetView;
import com.sheetmusic4j.render.ScorePainter;
import com.sheetmusic4j.render.awt.AwtRenderSurface;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

/**
 * Pictures of the single-line strip, as the AWT painter, the JavaFX {@code StripSheetView} and the 3D
 * {@code FlyOverSheetView} (camera straight above the sheet) draw it: black ink on white, no cursor, light or
 * balls, at the staff size of the MuseScore references (10 px between staff lines), the score start at the left.
 */
final class ViewSnapshots {

    static final int WIDTH = 900;
    static final int HEIGHT = 300;
    /** The distance between staff lines the references and the default layout use. */
    private static final int STAFF_SPACE_PX = 10;

    private ViewSnapshots() {
    }

    /** The strip layout the views engrave: the defaults without the title texts. */
    static LayoutResult stripLayout(Score score) {
        return new Engraver().layout(score, LayoutOptions.defaults().toBuilder()
                .layoutMode(LayoutMode.STRIP).showTitleTexts(false).build());
    }

    /** The strip through the AWT painter, as {@code HeadlessScoreImage} draws pages. */
    static BufferedImage awtStrip(Score score) {
        LayoutResult layout = stripLayout(score);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        new ScorePainter().paint(new AwtRenderSurface(g), layout, WIDTH, HEIGHT);
        g.dispose();
        return image;
    }

    /** The 2D strip control, snapshotted. */
    static BufferedImage fxStrip(Score score) throws Exception {
        return onFxThread(() -> {
            StripSheetView view = new StripSheetView();
            view.setScore(score);
            view.pageColorProperty().set(Color.WHITE);
            view.inkColorProperty().set(Color.BLACK);
            view.setCursorVisible(false);
            return snapshot(view);
        });
    }

    /**
     * The 3D control with its camera straight above the sheet, at the staff size of the references; null when
     * this platform has no 3D. The picture scales with 1 / camera distance, so the distance is corrected after a
     * first picture until the staff lines are 10 px apart.
     */
    static BufferedImage fxFlyOverFromAbove(Score score) throws Exception {
        if (!FlyOverSheetView.is3DSupported()) {
            return null;
        }
        double distance = 2.0;
        BufferedImage image = flyOver(score, distance);
        for (int pass = 0; pass < 3 && Math.abs(staffSpace(image) - STAFF_SPACE_PX) > 0.03; pass++) {
            distance *= staffSpace(image) / STAFF_SPACE_PX;
            image = flyOver(score, distance);
        }
        return image;
    }

    private static BufferedImage flyOver(Score score, double distance) throws Exception {
        return onFxThread(() -> {
            FlyOverSheetView view = new FlyOverSheetView();
            view.setScore(score);
            view.cameraPitchProperty().set(0);
            view.cameraYawProperty().set(0);
            view.cameraDistanceProperty().set(distance);
            view.paperColorProperty().set(Color.WHITE);
            view.backgroundColorProperty().set(Color.WHITE);
            view.inkColorProperty().set(Color.BLACK);
            view.lightColorProperty().set(Color.TRANSPARENT);
            view.noteGlowProperty().set(0);
            // The note under the cursor is lit; a transparent colour leaves it as the plain ink.
            view.noteColors().setAll(Color.TRANSPARENT);
            view.ballSizeProperty().set(0);
            view.jumpHeightProperty().set(0);
            view.distanceFadeProperty().set(0);
            view.cursorVisibleProperty().set(false);
            return snapshot(view);
        });
    }

    private static BufferedImage snapshot(javafx.scene.layout.Region view) {
        new Scene(new StackPane(view), WIDTH, HEIGHT);
        view.resize(WIDTH, HEIGHT);
        view.applyCss();
        view.layout();
        return SwingFXUtils.fromFXImage(view.snapshot(new SnapshotParameters(), null), null);
    }

    /** A picture scaled so that its staff lines are 10 px apart (the reference PNGs have their own size). */
    static BufferedImage scaledToStaffSpace(BufferedImage image) {
        double scale = STAFF_SPACE_PX / staffSpace(image);
        int w = (int) Math.round(image.getWidth() * scale);
        int h = (int) Math.round(image.getHeight() * scale);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(image, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** The distance between the first two staff lines: the rows with a long dark run, in the order found. */
    static double staffSpace(BufferedImage source) {
        // MuseScore's PNGs have a transparent background.
        BufferedImage image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.drawImage(source, 0, 0, null);
        g.dispose();
        int minRun = image.getWidth() / 3;
        java.util.List<Integer> rows = new java.util.ArrayList<>();
        for (int y = 0; y < image.getHeight(); y++) {
            int run = 0;
            int best = 0;
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                double lum = 0.299 * ((rgb >> 16) & 0xFF) + 0.587 * ((rgb >> 8) & 0xFF) + 0.114 * (rgb & 0xFF);
                run = lum < 160 ? run + 1 : 0;
                best = Math.max(best, run);
            }
            if (best > minRun && (rows.isEmpty() || y - rows.get(rows.size() - 1) > 3)) {
                rows.add(y);
            }
        }
        // Staff lines are the rows that follow each other at one small, most common distance.
        java.util.Map<Integer, Integer> gaps = new java.util.HashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            int gap = rows.get(i) - rows.get(i - 1);
            if (gap < 30) {
                gaps.merge(gap, 1, Integer::sum);
            }
        }
        int common = gaps.entrySet().stream().max(java.util.Map.Entry.comparingByValue())
                .orElseThrow(() -> new IllegalStateException("no staff found in the picture")).getKey();
        // Average over the lines that really are one gap apart, for sub-pixel precision.
        double sum = 0;
        int count = 0;
        for (int i = 1; i < rows.size(); i++) {
            int gap = rows.get(i) - rows.get(i - 1);
            if (Math.abs(gap - common) <= 1) {
                sum += gap;
                count++;
            }
        }
        return sum / count;
    }

    private static <T> T onFxThread(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
