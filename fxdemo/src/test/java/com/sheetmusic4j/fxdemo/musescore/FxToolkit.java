package com.sheetmusic4j.fxdemo.musescore;

import javafx.application.Platform;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Starts JavaFX once for the comparison tests. Without a display (CI) the start fails, and a second attempt in the
 * same JVM can look as if the toolkit already runs, so availability means that its thread really runs a task.
 */
final class FxToolkit {

    private static Boolean available;

    private FxToolkit() {
    }

    static synchronized boolean available() {
        if (available == null) {
            available = start();
        }
        return available;
    }

    private static boolean start() {
        try {
            try {
                Platform.startup(() -> {
                });
            } catch (IllegalStateException alreadyRunning) {
                // checked below
            }
            CountDownLatch ran = new CountDownLatch(1);
            Platform.runLater(ran::countDown);
            return ran.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
