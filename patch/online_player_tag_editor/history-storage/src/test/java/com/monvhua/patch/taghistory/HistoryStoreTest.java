package com.monvhua.patch.taghistory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonIOException;
import com.google.gson.JsonSerializer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HistoryStoreTest {
    @TempDir
    Path directory;

    private final AtomicLong clock = new AtomicLong();
    private final HistoryStore store = new HistoryStore(clock::get);
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    @Test
    void queryDoesNotCreateAnythingAndMutationsPreserveTheOriginalEncoding() throws IOException {
        var file = directory.resolve("config/history.json");
        var data = Map.of("players", List.of("测试", "<player>"));
        store.persist(data, file, gson, true);
        assertFalse(Files.exists(file.getParent()));
        store.persist(data, file, gson, false);
        assertEquals(gson.toJson(data), Files.readString(file));
        store.persist(Map.of(), file, gson, true);
        assertEquals(gson.toJson(data), Files.readString(file));
        store.persist(Map.of(), file, gson, false);
        assertEquals("{}", Files.readString(file));
    }

    @Test
    void gsonFailureKeepsOldBytesCleansUpAndRetriesOnlyLatestData() throws IOException {
        var file = Files.writeString(directory.resolve("history.json"), "old");
        var failure = new GsonBuilder().registerTypeAdapter(Integer.class,
                (JsonSerializer<Integer>) (value, type, context) -> {
                    throw new JsonIOException(new IOException("No space left on device"));
                }).create();
        store.persist(List.of("x".repeat(65536), 3), file, failure, false);
        assertEquals("old", Files.readString(file));
        assertOnly(file);
        store.persist("early", file, gson, true);
        assertEquals("old", Files.readString(file));
        clock.addAndGet(TimeUnit.SECONDS.toNanos(30));
        store.persist("latest", file, gson, true);
        assertEquals(gson.toJson("latest"), Files.readString(file));
        clock.addAndGet(TimeUnit.MINUTES.toNanos(1));
        store.persist("redundant", file, gson, true);
        assertEquals(gson.toJson("latest"), Files.readString(file));
        assertOnly(file);
    }

    @Test
    void unwritableParentDoesNotBlockTheNextRealSave() throws IOException {
        var parent = Files.writeString(directory.resolve("config"), "preserve");
        var file = parent.resolve("history.json");
        store.persist(1, file, gson, false);
        assertEquals("preserve", Files.readString(parent));
        Files.delete(parent);
        store.persist(2, file, gson, false);
        assertEquals("2", Files.readString(file));
    }

    @Test
    void failedRenameDoesNotReplaceDestinationOrLeakTempFiles() throws IOException {
        var destination = Files.createDirectory(directory.resolve("history.json"));
        var child = Files.writeString(destination.resolve("keep"), "old");
        store.persist(1, destination, gson, false);
        assertTrue(Files.isDirectory(destination));
        assertEquals("old", Files.readString(child));
        assertOnly(destination);
    }

    private void assertOnly(Path path) throws IOException {
        try (var files = Files.list(directory)) {
            assertEquals(List.of(path), files.toList());
        }
    }
}
