package com.monvhua.patch;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

import org.slf4j.LoggerFactory;

/** Shared by the early Mixin plugin, patched methods and the client controls. */
public final class PatchSwitches {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile PatchSwitches current = new PatchSwitches();
    private final Map<String, Entry> entries = new TreeMap<>();
    private final Path file;
    private volatile Set<String> disabled = Set.of();
    private boolean invalid;

    PatchSwitches() {
        file = null;
    }

    PatchSwitches(Path file) {
        this.file = file;
        if (Files.notExists(file)) {
            return;
        }
        try (var reader = Files.newBufferedReader(file)) {
            var values = JsonParser.parseReader(reader).getAsJsonObject();
            var off = new HashSet<String>();
            for (var setting : values.entrySet()) {
                var value = setting.getValue();
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                    throw new IllegalArgumentException("Expected a boolean for " + setting.getKey());
                }
                if (!value.getAsBoolean()) {
                    off.add(setting.getKey());
                }
            }
            disabled = Set.copyOf(off);
        } catch (IOException | RuntimeException exception) {
            invalid = true;
            LoggerFactory.getLogger("Monvhua Patch Loader")
                    .warn("Cannot read {}, using defaults without overwriting it", file, exception);
        }
    }

    static void initialize(Path file) {
        current = new PatchSwitches(file);
    }

    static PatchSwitches current() {
        return current;
    }

    /** Called only from patches that explicitly support live changes. */
    public static boolean enabled(String id) {
        return !current.disabled.contains(id);
    }

    Entry register(PatchArchive.Metadata metadata, boolean installed) {
        var entry = new Entry(metadata, installed, !disabled.contains(metadata.id()));
        entries.put(metadata.id(), entry);
        return entry;
    }

    Entry entry(String id) {
        return entries.get(id);
    }

    Collection<Entry> entries() {
        return Collections.unmodifiableCollection(entries.values());
    }

    int changes() {
        return (int) disabled.stream().filter(entries::containsKey).count();
    }

    boolean invalid() {
        return invalid;
    }

    synchronized boolean set(String id, boolean on) throws IOException {
        var entry = entry(id);
        if (entry == null || !entry.installed()) {
            throw new IllegalArgumentException("Unavailable patch " + id);
        }
        if (entry.selected() == on) {
            return false;
        }
        var next = new HashSet<>(disabled);
        if (on) {
            next.remove(id);
        } else {
            next.add(id);
        }
        save(next);
        return true;
    }

    synchronized void reset() throws IOException {
        if (invalid) {
            throw new IOException("Cannot reset malformed configuration");
        }
        var next = new HashSet<>(disabled);
        if (next.removeAll(entries.keySet())) {
            save(next);
        }
    }

    // Publish only after the replacement succeeds. Preserve overrides for temporarily removed bundles.
    private void save(Set<String> next) throws IOException {
        if (invalid || file == null) {
            throw new IOException("No writable configuration");
        }
        var values = new TreeMap<String, Boolean>();
        next.forEach(id -> values.put(id, false));
        Files.createDirectories(file.getParent());
        var temporary = Files.createTempFile(file.getParent(), "monvhua-patch-loader-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(values) + "\n");
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            disabled = Set.copyOf(next);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    enum Status {
        MISSING, DISABLED, SKIPPED, READY, PARTIAL, APPLIED, FAILED
    }

    final class Entry {
        private final PatchArchive.Metadata metadata;
        private final boolean installed;
        private final boolean startEnabled;
        private final Set<String> pending = new HashSet<>();
        private final Set<String> applied = new HashSet<>();
        private boolean failure;

        Entry(PatchArchive.Metadata metadata, boolean installed, boolean startEnabled) {
            this.metadata = metadata;
            this.installed = installed;
            this.startEnabled = startEnabled;
        }

        PatchArchive.Metadata metadata() {
            return metadata;
        }

        String id() {
            return metadata.id();
        }

        boolean installed() {
            return installed;
        }

        boolean startEnabled() {
            return startEnabled;
        }

        boolean selected() {
            return !disabled.contains(id());
        }

        boolean restart() {
            return installed && !metadata.live() && selected() != startEnabled;
        }

        synchronized void ready(Set<String> targets) {
            pending.addAll(targets);
        }

        synchronized void record(String target, boolean changed) {
            pending.remove(target);
            if (changed) {
                applied.add(target);
            }
        }

        synchronized void failed() {
            failure = true;
        }

        synchronized Status status() {
            if (!installed) {
                return Status.MISSING;
            }
            if (failure) {
                return Status.FAILED;
            }
            if (!(metadata.live() ? selected() : startEnabled)) {
                return Status.DISABLED;
            }
            if (!applied.isEmpty()) {
                return applied.size() == metadata.targets().size() ? Status.APPLIED : Status.PARTIAL;
            }
            return pending.isEmpty() ? Status.SKIPPED : Status.READY;
        }
    }
}
