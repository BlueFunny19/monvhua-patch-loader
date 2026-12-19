package com.monvhua.patch;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;

class PatchArchiveTest {
    @Test
    void remappingPreservesBundleBytesAndUsesIntermediaryClientNames() throws IOException {
        try (var dev = new ZipFile(System.getProperty("monvhua.patch.jar"));
                var release = new ZipFile(System.getProperty("monvhua.patch.release"))) {
            assertEquals(dev.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName).sorted().toList(),
                    release.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName).sorted().toList());
            try (var stream = release.getInputStream(release.getEntry("fabric.mod.json"))) {
                var mod = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                assertEquals("Monvhua Patch", mod.get("name").getAsString());
                assertEquals("monvhua_patch_loader", mod.get("id").getAsString());
                assertEquals("monvhua-patch-" + mod.get("version").getAsString() + ".jar",
                        Path.of(release.getName()).getFileName().toString());
                assertEquals("*", mod.get("environment").getAsString());
                assertEquals(Set.of("client"), mod.getAsJsonObject("entrypoints").keySet());
            }
            for (var entry : dev.stream().filter(item -> item.getName().endsWith(".mpatch")).toList()) {
                var shipped = release.getEntry(entry.getName());
                try (var original = dev.getInputStream(entry); var actual = release.getInputStream(shipped)) {
                    assertArrayEquals(original.readAllBytes(), actual.readAllBytes(), entry.getName());
                }
            }
            try (var stream = release.getInputStream(release.getEntry("com/monvhua/patch/PatchCommands.class"))) {
                var constants = new String(stream.readAllBytes(), StandardCharsets.ISO_8859_1);
                assertTrue(constants.contains("net/minecraft/class_304"));
                assertFalse(constants.contains("net/minecraft/client/KeyMapping"));
            }
        }
    }

    @Test
    void developmentJarContainsIsolatedPatchArchives() throws IOException {
        var releaseJar = Path.of(System.getProperty("monvhua.patch.jar"));
        var layoutFile = Path.of(System.getProperty("monvhua.patch.layout"));
        var layout = JsonParser.parseString(Files.readString(layoutFile)).getAsJsonObject();
        var mainFiles = outputFiles(layout.getAsJsonArray("main"));
        var expected = new HashSet<>(mainFiles.keySet());
        assertTrue(expected.contains("fabric.mod.json"));
        expected.add("META-INF/MANIFEST.MF");

        try (var jar = new ZipFile(releaseJar.toFile())) {
            var patchClasses = new HashSet<String>();
            for (var source : layout.getAsJsonArray("patches")) {
                var patch = source.getAsJsonObject();
                var manifestPath = Path.of(patch.get("metadata").getAsString());
                var directory = manifestPath.getParent();
                var metadata = Files.readAllBytes(manifestPath);
                var modId = directory.getParent().getFileName().toString();
                var bundle = "patch/" + modId + "/" + directory.getFileName() + ".mpatch";
                assertTrue(expected.add(bundle), "Duplicate patch archive " + bundle);
                var jarEntry = jar.getEntry(bundle);
                assertNotNull(jarEntry, "Missing patch archive " + bundle);

                var contents = jar.getInputStream(jarEntry).readAllBytes();
                var parsed = PatchArchive.read(contents);
                assertEquals(modId, parsed.metadata().targetMod(), bundle);
                assertTrue(Set.of("client", "server", "both").contains(parsed.metadata().side()), bundle);
                try (var zip = new ZipInputStream(new ByteArrayInputStream(contents))) {
                    assertPatch(zip, metadata, directory.resolve("BUG.md"),
                            outputFiles(patch.getAsJsonArray("output")), patchClasses);
                }
            }

            assertEquals(expected.stream().sorted().toList(), jar.stream().filter(entry -> !entry.isDirectory())
                    .map(ZipEntry::getName).sorted().toList());
            for (var file : mainFiles.entrySet()) {
                try (var stream = jar.getInputStream(jar.getEntry(file.getKey()))) {
                    assertArrayEquals(Files.readAllBytes(file.getValue()), stream.readAllBytes(), file.getKey());
                }
            }
            for (var patchClass : patchClasses) {
                assertNull(jar.getEntry(patchClass), "Patch class leaked into the release JAR " + patchClass);
            }
        }
    }

    @Test
    void rejectsDuplicateMarkersAndInvalidTargetNames() {
        var metadata = JsonParser.parseString("""
                {"id":"example","targetMod":"example","side":"client","description":"example",
                 "entrypoint":"com.monvhua.patch.example.Entry",
                 "targets":{"example.First":"example.FirstMarker","example.Second":"example.SecondMarker"}}
                """).getAsJsonObject();
        PatchArchive.Metadata.read(metadata);

        var duplicate = metadata.deepCopy();
        duplicate.getAsJsonObject("targets").addProperty("example.Second", "example.FirstMarker");
        assertThrows(IllegalArgumentException.class, () -> PatchArchive.Metadata.read(duplicate));

        var invalid = metadata.deepCopy();
        var targets = new JsonObject();
        targets.addProperty("invalid-target", "example.FirstMarker");
        invalid.add("targets", targets);
        assertThrows(IllegalArgumentException.class, () -> PatchArchive.Metadata.read(invalid));
    }

    private static void assertPatch(ZipInputStream zip, byte[] metadata, Path report,
            Map<String, Path> expected, Set<String> patchClasses) throws IOException {
        var mimetype = zip.getNextEntry();
        assertNotNull(mimetype);
        assertEquals("mimetype", mimetype.getName());
        assertEquals(ZipEntry.STORED, mimetype.getMethod());
        assertNull(mimetype.getExtra());
        assertArrayEquals("BF/monvhua-patch/1".getBytes(StandardCharsets.US_ASCII), zip.readAllBytes());

        var metadataEntry = zip.getNextEntry();
        assertNotNull(metadataEntry);
        assertEquals("metadata.json", metadataEntry.getName());
        assertArrayEquals(metadata, zip.readAllBytes());
        assertReport(zip, report);

        var entries = new HashSet<String>();
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            var name = entry.getName();
            assertTrue(entries.add(name), "Duplicate patch entry " + name);
            var original = expected.get(name);
            assertNotNull(original, "Unexpected patch entry " + name);
            var content = zip.readAllBytes();
            assertArrayEquals(Files.readAllBytes(original), content, name);
            if (name.endsWith(".class")) {
                assertEquals(new ClassReader(content).getClassName() + ".class", name);
                assertTrue(patchClasses.add(name), "Class appears in multiple patches " + name);
            }
        }
        assertEquals(expected.keySet(), entries);
    }

    private static void assertReport(ZipInputStream zip, Path report) throws IOException {
        var entry = zip.getNextEntry();
        assertNotNull(entry, report.toString());
        assertEquals("BUG.md", entry.getName());
        var source = Files.readString(report, StandardCharsets.UTF_8);
        assertArrayEquals(source.getBytes(StandardCharsets.UTF_8), zip.readAllBytes(), report.toString());

        var lines = source.lines().toList();
        assertFalse(lines.isEmpty(), report.toString());
        assertTrue(lines.getFirst().matches("# \\S.*"), report.toString());
        var sections = lines.stream().filter(line -> line.startsWith("**")).toList();
        var labels = List.of("适用范围", "复现步骤", "根因定位", "修复方法", "验证结果");
        assertEquals(labels.size(), sections.size(), report.toString());
        for (int i = 0; i < labels.size(); i++) {
            assertTrue(sections.get(i).matches("\\*\\*" + labels.get(i) + "\\*\\* [^\\s:：].*"),
                    report + " must have a description for " + labels.get(i));
        }
    }

    private static Map<String, Path> outputFiles(JsonArray directories) throws IOException {
        var paths = new HashMap<String, Path>();
        for (var directory : directories) {
            var root = Path.of(directory.getAsString());
            if (Files.isDirectory(root)) {
                try (var files = Files.walk(root)) {
                    for (var file : files.filter(Files::isRegularFile).toList()) {
                        var name = root.relativize(file).toString().replace('\\', '/');
                        assertNull(paths.putIfAbsent(name, file), "Duplicate output file " + name);
                    }
                }
            }
        }
        return paths;
    }
}
