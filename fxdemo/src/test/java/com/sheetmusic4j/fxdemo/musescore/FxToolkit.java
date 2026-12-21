package com.sheetmusic4j.fxdemo.musescore;

import javafx.application.Platform;
import javafx.stage.Screen;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Starts JavaFX once for the comparison tests. Without a display (CI) the start fails, and a second attempt in the
 * same JVM can look as if the toolkit already runs, so availability means that its thread really runs a task.
 */
final class FxToolkit {

    private static final int START_SECONDS = 20;
    private static Boolean available;

    private FxToolkit() {
    }

    static synchronized boolean available() {
        if (available == null) {
            available = start();
        }
        return available;
    }

    /**
     * Without a usable display the toolkit can hang while it starts, so it is started on a daemon thread that
     * is given up on after {@link #START_SECONDS}.
     */
    private static boolean start() {
        AtomicBoolean ok = new AtomicBoolean();
        CountDownLatch done = new CountDownLatch(1);
        Thread starter = new Thread(() -> {
            ok.set(startAndCheck());
            done.countDown();
        }, "fx-toolkit-starter");
        starter.setDaemon(true);
        starter.start();
        try {
            return done.await(START_SECONDS, TimeUnit.SECONDS) && ok.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean startAndCheck() {
        try {
            try {
                Platform.startup(() -> {
                });
            } catch (IllegalStateException alreadyRunning) {
                // checked below
            }
            // The toolkit can run its thread yet have no screen to draw on (a locked or remote session).
            CountDownLatch ran = new CountDownLatch(1);
            AtomicBoolean screen = new AtomicBoolean();
            Platform.runLater(() -> {
                screen.set(!Screen.getScreens().isEmpty());
                ran.countDown();
            });
            return ran.await(10, TimeUnit.SECONDS) && screen.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
