package com.monvhua.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.monvhua.patch.PatchSwitches.Status;

class PatchSwitchesTest {
    @TempDir
    Path directory;

    private static PatchArchive.Metadata metadata(String id, boolean live) {
        return new PatchArchive.Metadata(id, "target", "client", "example", "example.Entry",
                Map.of("one", "first", "two", "second"), Set.of("example"), live, live);
    }

    @Test
    void distinguishesReadinessPartialApplicationAndLiveState() throws IOException {
        var switches = new PatchSwitches(directory.resolve("settings.json"));
        var patch = switches.register(metadata("live", true), true);
        patch.ready(Set.of("one", "two"));
        assertEquals(Status.READY, patch.status());
        patch.record("one", true);
        assertEquals(Status.PARTIAL, patch.status());
        patch.record("two", true);
        assertEquals(Status.APPLIED, patch.status());
        assertTrue(switches.set("live", false));
        assertFalse(switches.set("live", false));
        assertEquals(Status.DISABLED, patch.status());
        assertFalse(patch.restart());
        switches.reset();
        assertEquals(Status.APPLIED, patch.status());
    }

    @Test
    void disabledLivePatchesRemainSwitchableAcrossRestarts() throws IOException {
        var file = directory.resolve("settings.json");
        Files.writeString(file, "{\"live\":false,\"removed\":false}");
        var switches = new PatchSwitches(file);
        var patch = switches.register(metadata("live", true), true);
        patch.ready(Set.of("one", "two"));
        patch.record("one", true);
        patch.record("two", true);
        assertEquals(Status.DISABLED, patch.status());
        assertEquals(1, switches.changes());
        switches.reset();
        assertEquals(Status.APPLIED, patch.status());
        assertEquals(JsonParser.parseString("{\"removed\":false}"), JsonParser.parseString(Files.readString(file)));
    }

    @Test
    void restartTracksDifferenceFromStartupNotTheLastCommand() throws IOException {
        var file = directory.resolve("settings.json");
        var switches = new PatchSwitches(file);
        var patch = switches.register(metadata("startup", false), true);
        patch.ready(Set.of("one", "two"));
        switches.set("startup", false);
        assertTrue(patch.restart());
        assertEquals(Status.READY, patch.status());
        switches.reset();
        assertFalse(patch.restart());
        switches.set("startup", false);

        var reloaded = new PatchSwitches(file);
        var disabled = reloaded.register(metadata("startup", false), true);
        assertEquals(Status.DISABLED, disabled.status());
        assertFalse(disabled.restart());
        reloaded.reset();
        assertTrue(disabled.restart());
        assertEquals(Status.DISABLED, disabled.status());
        assertTrue(new PatchSwitches(file).register(metadata("startup", false), true).startEnabled());
    }

    @Test
    void missingUnknownSkippedAndFailedPatchesAreNotReportedAsActive() {
        var switches = new PatchSwitches(directory.resolve("settings.json"));
        var missing = switches.register(metadata("missing", true), false);
        assertEquals(Status.MISSING, missing.status());
        assertThrows(IllegalArgumentException.class, () -> switches.set("missing", false));
        assertThrows(IllegalArgumentException.class, () -> switches.set("unknown", false));
        var other = switches.register(metadata("other", true), true);
        other.ready(Set.of("one"));
        other.record("one", false);
        assertEquals(Status.SKIPPED, other.status());
        other.failed();
        assertEquals(Status.FAILED, other.status());
    }

    @Test
    void malformedConfigAndFailedWritesPreserveTheLastState() throws IOException {
        var file = directory.resolve("settings.json");
        Files.writeString(file, "{\"live\":\"not a boolean\"}");
        var switches = new PatchSwitches(file);
        var patch = switches.register(metadata("live", true), true);
        assertTrue(switches.invalid());
        assertThrows(IOException.class, () -> switches.set("live", false));
        assertTrue(patch.selected());
        assertEquals("{\"live\":\"not a boolean\"}", Files.readString(file));

        var blocked = new PatchSwitches(directory.resolve("blocked/settings.json"));
        var second = blocked.register(metadata("live", true), true);
        Files.createFile(directory.resolve("blocked"));
        assertThrows(IOException.class, () -> blocked.set("live", false));
        assertTrue(second.selected());
    }

    @Test
    void keybindRequiresExplicitLiveSupport() {
        var json = JsonParser.parseString("""
                {"id":"example","targetMod":"example","side":"client","description":"example",
                 "entrypoint":"com.monvhua.patch.example.Entry","targets":{"example.Client":"example.Marker"}}
                """).getAsJsonObject();
        assertFalse(PatchArchive.Metadata.read(json).live());
        json.addProperty("keybind", true);
        assertThrows(IllegalArgumentException.class, () -> PatchArchive.Metadata.read(json));
        json.addProperty("live", "true");
        assertThrows(IllegalArgumentException.class, () -> PatchArchive.Metadata.read(json));
        json.addProperty("live", true);
        assertTrue(PatchArchive.Metadata.read(json).keybind());
    }
}
