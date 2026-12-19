package com.lantern.onlineplayertageditor.scoreboard;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;

// Minimal bytecode fixture, never packaged in the patch.
public final class MonvhuaHistoryService {
    private static final Gson GSON = new Gson();
    private static Path HISTORY_PATH;
    private static final HistoryData HISTORY = new HistoryData();

    public static synchronized List<String> historyFor(UUID id, long day) {
        var data = HISTORY;
        var key = id.toString();
        var entries = MonvhuaHistory.window(data.players.getOrDefault(key, List.of()), day);
        data.players.put(key, entries);
        save(data);
        return List.copyOf(entries);
    }

    private static HistoryData data() {
        return HISTORY;
    }

    public static synchronized boolean recordScoreChange(UUID id, int oldScore, int score, long day) {
        updateObservedScore(id, score);
        if (!MonvhuaHistory.shouldRecordChange(oldScore, score)) {
            return false;
        }
        recordScore(id, score, day);
        return true;
    }

    public static synchronized void recordScore(UUID id, int score, long day) {
        if (id == null) {
            return;
        }
        var data = data();
        var key = id.toString();
        data.observedScores.put(key, score);
        data.players.put(key, List.of(Long.toString(day)));
        save(data);
    }

    public static synchronized void updateObservedScore(UUID id, int score) {
        if (id == null) {
            return;
        }
        var data = data();
        data.observedScores.put(id.toString(), score);
        save(data);
    }

    private static void save(HistoryData data) {
        try (var writer = Files.newBufferedWriter(HISTORY_PATH, StandardCharsets.UTF_8)) {
            GSON.toJson(data, writer);
        } catch (IOException ignored) {
        }
    }

    private static void upstreamSave(HistoryData data) {
        try {
            var temp = Files.createTempFile(HISTORY_PATH.getParent(), "fixture-", ".tmp");
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
            Files.move(temp, HISTORY_PATH, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {
        }
    }

    private static class HistoryData {
        private final Map<String, Integer> observedScores = new HashMap<>();
        private final Map<String, List<String>> players = new HashMap<>();
    }
}

class MonvhuaHistory {
    static boolean shouldRecordChange(int oldScore, int score) {
        return Math.abs(oldScore - score) > 2;
    }

    static List<String> window(List<String> entries, long day) {
        return entries;
    }
}
