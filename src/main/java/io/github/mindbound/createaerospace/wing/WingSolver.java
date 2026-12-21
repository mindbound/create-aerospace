package io.github.mindbound.createaerospace.wing;

import io.github.mindbound.createaerospace.CreateAerospace;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Builds lifting systems off the game threads: one low-priority daemon thread shared by everything that asks. A
 * {@link Slot} holds the newest result of its own jobs; a job that is no longer the newest when its turn comes is
 * skipped, so a queue of edits costs one build.
 */
public final class WingSolver {

    private WingSolver() {}

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "Aerospace wing solver");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    /** A job's result: its value, or what it threw. */
    public record Result<T>(long generation, @Nullable T value, @Nullable Throwable error) {}

    /** One asker's jobs: the newest wins. */
    public static final class Slot<T> {
        private final AtomicLong generation = new AtomicLong();
        private volatile @Nullable Result<T> latest;

        public void submit(Supplier<T> job) {
            long g = generation.incrementAndGet();
            EXECUTOR.execute(() -> {
                if (generation.get() != g) {
                    return;
                }
                Result<T> result;
                try {
                    result = new Result<>(g, job.get(), null);
                } catch (Throwable t) {
                    CreateAerospace.LOGGER.error("Wing solver job failed", t);
                    result = new Result<>(g, null, t);
                }
                publish(result);
            });
        }

        private synchronized void publish(Result<T> result) {
            if (latest == null || latest.generation() < result.generation()) {
                latest = result;
            }
        }

        /** The newest finished result, or null before the first. */
        public @Nullable Result<T> latest() {
            return latest;
        }

        /** True while a newer job than the latest result is waiting or running. */
        public boolean busy() {
            Result<T> r = latest;
            return r == null ? generation.get() > 0 : r.generation() < generation.get();
        }
    }
}
