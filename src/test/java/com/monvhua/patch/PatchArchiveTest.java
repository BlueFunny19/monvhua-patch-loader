package com.monvhua.patch;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void releaseJarContainsIsolatedPatchArchives() throws IOException {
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
                var manifest = JsonParser.parseString(new String(metadata, StandardCharsets.UTF_8)).getAsJsonObject();
                var modId = directory.getParent().getFileName().toString();
                assertEquals(modId, manifest.get("targetMod").getAsString(), manifestPath.toString());
                var bundle = "patch/" + modId + "/" + directory.getFileName() + ".mpatch";
                assertTrue(expected.add(bundle), "Duplicate patch archive " + bundle);
                var jarEntry = jar.getEntry(bundle);
                assertNotNull(jarEntry, "Missing patch archive " + bundle);

                try (var zip = new ZipInputStream(jar.getInputStream(jarEntry))) {
                    assertPatch(zip, metadata, manifest, directory.resolve("BUG.md"),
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

    private static void assertPatch(ZipInputStream zip, byte[] metadata, JsonObject manifest, Path report,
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
        assertEquals("client", manifest.get("side").getAsString());
        assertFalse(manifest.get("targetMod").getAsString().isBlank());
        assertFalse(manifest.get("description").getAsString().isBlank());
        assertReport(zip, report);

        var classes = new HashSet<String>();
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
                classes.add(name);
            }
        }
        assertEquals(expected.keySet(), entries);
        assertTrue(classes.contains(classPath(manifest.get("entrypoint").getAsString())), "Missing entrypoint class");
        var targets = manifest.getAsJsonObject("targets");
        assertFalse(targets.isEmpty());
        for (var target : targets.entrySet()) {
            var marker = target.getValue().getAsString();
            assertTrue(classes.contains(classPath("com.monvhua.patch.mixin." + marker)),
                    "Missing Mixin marker " + marker);
        }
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

    private static String classPath(String binaryName) {
        return binaryName.replace('.', '/') + ".class";
    }
}
