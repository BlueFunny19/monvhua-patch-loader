package com.monvhua.patch;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.objectweb.asm.ClassReader;

final class PatchArchive {
    static final String MIXIN_PACKAGE = "com.monvhua.patch.mixin";
    private static final String PATCH_PACKAGE = "com.monvhua.patch.";
    private static final byte[] MIMETYPE = "BF/monvhua-patch/1".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_-]*");
    private static final Pattern BINARY_NAME = Pattern
            .compile("[a-zA-Z_$][a-zA-Z0-9_$]*(\\.[a-zA-Z_$][a-zA-Z0-9_$]*)+");

    private final Metadata metadata;
    private final Set<String> classes;
    private final byte[] contents;

    private PatchArchive(Metadata metadata, Set<String> classes, byte[] contents) {
        this.metadata = metadata;
        this.classes = Set.copyOf(classes);
        this.contents = contents;
    }

    static PatchArchive read(Path path) throws IOException {
        return read(Files.readAllBytes(path));
    }

    static PatchArchive read(byte[] contents) throws IOException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(contents))) {
            var entry = zip.getNextEntry();
            if (entry == null || !entry.getName().equals("mimetype") || entry.getMethod() != ZipEntry.STORED
                    || entry.getExtra() != null || !Arrays.equals(zip.readAllBytes(), MIMETYPE)) {
                throw new IOException("Invalid patch mimetype");
            }
            entry = zip.getNextEntry();
            if (entry == null || !entry.getName().equals("metadata.json")) {
                throw new IOException("Missing patch metadata");
            }
            var json = JsonParser.parseString(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            var metadata = Metadata.read(json);

            var classes = new HashSet<String>();
            var entries = new HashSet<>(Set.of("mimetype", "metadata.json"));
            for (entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                var name = entry.getName();
                if (!entries.add(name) || name.equals("fabric.mod.json")) {
                    throw new IOException("Unexpected patch entry " + name);
                }
                if (name.endsWith(".class")) {
                    var binaryName = new ClassReader(zip.readAllBytes()).getClassName().replace('/', '.');
                    if (!name.equals(binaryName.replace('.', '/') + ".class")
                            || metadata.packages().stream().noneMatch(binaryName::startsWith)) {
                        throw new IOException("Unexpected patch class " + name);
                    }
                    classes.add(binaryName);
                }
            }

            if (!classes.contains(metadata.entrypoint()) || !classes.containsAll(metadata.targets().values())) {
                throw new IOException("Missing patch entrypoint or Mixin marker");
            }
            return new PatchArchive(metadata, classes, contents);
        }
    }

    Metadata metadata() {
        return metadata;
    }

    Set<String> classes() {
        return classes;
    }

    Path materialize(Path cache) throws IOException {
        Files.createDirectories(cache);
        var destination = cache.resolve(contentHash() + ".mpatch");
        if (matches(destination)) {
            return destination;
        }

        var temporary = Files.createTempFile(cache, "bundle-", ".tmp");
        try {
            Files.write(temporary, contents);
            try (var zip = new ZipFile(temporary.toFile())) {
                // Knot uses the ZIP central directory rather than the streaming headers checked by read().
                if (zip.getEntry("metadata.json") == null) {
                    throw new IOException("Missing metadata in the patch ZIP directory");
                }
            }
            replace(temporary, destination);
        } catch (IOException exception) {
            if (!matches(destination)) {
                throw exception;
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        if (!matches(destination)) {
            throw new IOException("Patch cache entry could not be verified");
        }
        return destination;
    }

    private static void replace(Path temporary, Path destination) throws IOException {
        try {
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private boolean matches(Path candidate) throws IOException {
        return Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) && Files.size(candidate) == contents.length
                && Arrays.equals(Files.readAllBytes(candidate), contents);
    }

    private String contentHash() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    record Metadata(String id, String targetMod, String side, String description, String entrypoint,
            Map<String, String> targets, Set<String> packages, boolean live, boolean keybind) {
        static Metadata read(JsonObject json) {
            var id = readString(json.get("id"), "id");
            var entrypoint = readString(json.get("entrypoint"), "entrypoint");
            var prefix = packagePrefix(entrypoint);
            if (!ID.matcher(id).matches() || !BINARY_NAME.matcher(entrypoint).matches()
                    || !prefix.startsWith(PATCH_PACKAGE)
                    || prefix.startsWith(MIXIN_PACKAGE + ".") || prefix.equals(PATCH_PACKAGE)) {
                throw new IllegalArgumentException("Invalid patch ID or entrypoint");
            }

            var packages = new HashSet<>(Set.of(prefix));
            var markers = new HashSet<String>();
            var targets = new LinkedHashMap<String, String>();
            for (var entry : json.getAsJsonObject("targets").entrySet()) {
                var target = entry.getKey();
                var relativeMarker = readString(entry.getValue(), "marker");
                var marker = MIXIN_PACKAGE + "." + relativeMarker;
                if (!BINARY_NAME.matcher(target).matches() || !BINARY_NAME.matcher(relativeMarker).matches()
                        || !markers.add(marker)) {
                    throw new IllegalArgumentException("Invalid or duplicate patch target marker");
                }
                targets.put(target, marker);
                packages.add(packagePrefix(marker));
            }
            if (targets.isEmpty()) {
                throw new IllegalArgumentException("Missing patch targets");
            }
            boolean live = flag(json, "live");
            boolean keybind = flag(json, "keybind");
            if (keybind && !live) {
                throw new IllegalArgumentException("Key bindings require runtime switching");
            }
            return new Metadata(id, readString(json.get("targetMod"), "targetMod"),
                    readString(json.get("side"), "side"),
                    readString(json.get("description"), "description"), entrypoint, Map.copyOf(targets),
                    Set.copyOf(packages), live, keybind);
        }

        private static boolean flag(JsonObject json, String key) {
            if (!json.has(key)) {
                return false;
            }
            var value = json.get(key);
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                throw new IllegalArgumentException("Invalid boolean field " + key);
            }
            return value.getAsBoolean();
        }

        private static String packagePrefix(String binaryName) {
            return binaryName.substring(0, binaryName.lastIndexOf('.') + 1);
        }

        private static String readString(JsonElement value, String key) {
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                    || value.getAsString().isBlank()) {
                throw new IllegalArgumentException("Invalid patch metadata field " + key);
            }
            return value.getAsString();
        }
    }
}
