package com.monvhua.patch.taghistory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import com.google.gson.Gson;
import com.google.gson.JsonIOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class HistoryStore {
    private static final Logger LOG = LoggerFactory.getLogger("Monvhua Patch Loader");
    private static final HistoryStore INSTANCE = new HistoryStore(System::nanoTime);
    private static final long RETRY_DELAY = TimeUnit.SECONDS.toNanos(30);

    private final LongSupplier clock;
    private Path pending;
    private long retryAt;

    HistoryStore(LongSupplier clock) {
        this.clock = clock;
    }

    public static void save(Object history, Path path, Gson gson) {
        INSTANCE.persist(history, path, gson, false);
    }

    public static void saveObserved(Object previous, int score, Object history, Path path, Gson gson) {
        INSTANCE.persist(history, path, gson, Integer.valueOf(score).equals(previous));
    }

    public static void retry(Object history, Path path, Gson gson) {
        INSTANCE.persist(history, path, gson, true);
    }

    // The editor owns one synchronized history service. Retry its current data, never a stale snapshot.
    synchronized void persist(Object history, Path path, Gson gson, boolean read) {
        if (read && (!path.equals(pending) || clock.getAsLong() - retryAt < 0)) {
            return;
        }
        try {
            replace(history, path, gson);
            if (pending != null) {
                LOG.info("Tag editor history saved after a previous failure");
                pending = null;
            }
        } catch (IOException | JsonIOException | SecurityException | UnsupportedOperationException exception) {
            if (pending == null || clock.getAsLong() - retryAt >= 0) {
                LOG.warn("Cannot save tag editor history. Keeping the previous file and pending changes in memory",
                        exception);
                retryAt = clock.getAsLong() + RETRY_DELAY;
            }
            pending = path;
        }
    }

    private static void replace(Object history, Path path, Gson gson) throws IOException {
        var directory = path.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        var temporary = Files.createTempFile(directory, "tag-history-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                gson.toJson(history, writer);
            }
            // A non-atomic fallback could remove the last good file before the rename fails.
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException | SecurityException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
}
