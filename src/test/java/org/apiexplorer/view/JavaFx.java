package org.apiexplorer.view;

import javafx.application.Platform;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;

/**
 * The thread of JavaFX, without a window.
 */
final class JavaFx {

    private static final Duration PATIENCE = Duration.ofSeconds(20);

    private JavaFx() {
    }

    /**
     * Starts JavaFX, unless another test has already done it.
     */
    static void start() {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException ignored) {
            // It can be started only once
        }
    }

    static <T> T call(Callable<T> work) throws InterruptedException, ExecutionException {
        final var task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get();
    }

    static void run(Runnable work) throws InterruptedException, ExecutionException {
        call(() -> {
            work.run();
            return null;
        });
    }

    /**
     * Waits for something which is done in the background.
     */
    static void waitFor(BooleanSupplier condition) throws InterruptedException, ExecutionException {
        final var end = Instant.now().plus(PATIENCE);
        while (!call(condition::getAsBoolean)) {
            if (Instant.now().isAfter(end)) {
                throw new AssertionError("It did not happen in " + PATIENCE.toSeconds() + " seconds");
            }
            Thread.sleep(20);
        }
    }

}
