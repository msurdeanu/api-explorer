package org.apiexplorer.view;

import javafx.concurrent.Task;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.domain.ApiException;

import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs what takes long outside the thread of JavaFX, and comes back on it with the result.
 */
@Slf4j
final class Background {

    private static final String OUT_OF_MEMORY = "There is not enough memory for this. Ask for less data, or start the application with more memory (-Xmx).";

    private Background() {
    }

    /**
     * Starts the work. After {@link Task#cancel()}, neither of the two consumers is called.
     */
    static <T> Task<T> run(Callable<T> work, Consumer<T> onResult, Consumer<String> onFailure) {
        final var task = new Task<T>() {

            @Override
            protected T call() throws Exception {
                return work.call();
            }

        };
        task.setOnSucceeded(_ -> onResult.accept(task.getValue()));
        task.setOnFailed(_ -> {
            final var error = task.getException();
            if (error instanceof ApiException) {
                onFailure.accept(error.getMessage());
            } else {
                log.error("Unexpected failure.", error);
                onFailure.accept(error instanceof OutOfMemoryError ? OUT_OF_MEMORY : error.toString());
            }
        });
        Thread.ofVirtual().start(task);
        return task;
    }

    /**
     * Does the work at once when it is small, so that nothing flickers, else outside the thread of JavaFX.
     *
     * @return what can be cancelled, or null when it is already done
     */
    static <T> Task<T> compute(boolean large, Supplier<T> work, Consumer<T> onResult, Consumer<String> onFailure) {
        if (large) {
            return run(work::get, onResult, onFailure);
        }
        onResult.accept(work.get());
        return null;
    }

    static void cancel(Task<?> task) {
        if (task != null) {
            task.cancel();
        }
    }

}
