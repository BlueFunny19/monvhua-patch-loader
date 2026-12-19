package com.monvhua.patch;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.google.gson.JsonObject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

class PatchRegistryTest {
    private static final String MIMETYPE = "BF/monvhua-patch/1";

    @TempDir
    Path directory;

    private final List<URLClassLoader> loaders = new ArrayList<>();
    private final List<String> mounted = new ArrayList<>();
    private final List<String> loadedClasses = new ArrayList<>();

    @AfterEach
    void closeLoaders() throws IOException {
        for (var loader : loaders) {
            loader.close();
        }
    }

    @Test
    void selectsMetadataAndMountsOnlyClientPatchesWithPresentTargets() throws IOException {
        writeBundle("renamed", "present", "installed", "client", "probe.Present", "probe.Absent");
        writeBundle("missing", "missing", "uninstalled", "client", "probe.Other");
        writeBundle("wrongside", "wrongside", "installed", "server", "probe.Server");
        Files.writeString(directory.resolve("installed/invalid.mpatch"), "invalid zip");

        var registry = load(Set.of("probe.Present", "probe.Other", "probe.Server"));
        assertEquals(List.of("present"), mounted);
        assertEquals(List.of(marker("renamed", 0)), registry.mixins());
        assertTrue(loadedClasses.isEmpty());
        assertEquals("patched", apply(registry, "probe.Present", marker("renamed", 0)).fields.getFirst().name);
        assertEquals(List.of(entrypoint("renamed")), loadedClasses);
    }

    @Test
    void selectsCommonPatchesOnBothSidesAndNeverResolvesClientTargetsOnTheServer() throws IOException {
        writeBundle("common", "common", "installed", "both", "probe.Common");
        writeBundle("local", "local", "installed", "client", "probe.Client");
        writeBundle("remote", "remote", "installed", "server", "probe.Server");
        writeBundle("typo", "typo", "installed", "invalid", "probe.Invalid");

        var server = new PatchSwitches();
        var checked = new ArrayList<String>();
        var registry = PatchRegistry.load(directory, mod -> true, checked::add, this::mount, server, "server");
        assertEquals(List.of("probe.Common", "probe.Server"), checked);
        assertEquals(List.of("common", "remote"), mounted);
        assertTrue(registry.matches("probe.Common", marker("common", 0)));
        assertEquals(List.of("common", "remote"), server.entries().stream().map(PatchSwitches.Entry::id).toList());

        mounted.clear();
        load(Set.of("probe.Common", "probe.Client", "probe.Server", "probe.Invalid"));
        assertEquals(List.of("common", "local"), mounted);
    }

    @Test
    void startupSwitchStaysOffUntilTheNextLoad() throws IOException {
        writeBundle("fixed", "fixed", "installed", "client", "probe.First");
        var file = directory.resolve("settings.json");
        Files.writeString(file, "{\"fixed\":false}");
        var controls = new PatchSwitches(file);
        var disabled = PatchRegistry.load(directory, mod -> true, target -> true, this::mount, controls, "client");
        assertTrue(mounted.isEmpty());
        controls.set("fixed", true);
        assertTrue(disabled.mixins().isEmpty());
        assertTrue(controls.entry("fixed").restart());
        var next = new PatchSwitches(file);
        var enabled = PatchRegistry.load(directory, mod -> true, target -> true, this::mount, next, "client");
        assertEquals(PatchSwitches.Status.READY, next.entry("fixed").status());
        apply(enabled, "probe.First", marker("fixed", 0));
        assertEquals(PatchSwitches.Status.APPLIED, next.entry("fixed").status());
    }

    @Test
    void loadsMultiplePatchesForOneModAndAllowsTheSameFileNameAcrossMods() throws IOException {
        writeBundle("shared", "first", "installed", "client", "probe.First");
        writeBundle("extra", "second", "installed", "client", "probe.Second");
        writeBundleAt("other/shared", "another", "third", "other", "client", MIMETYPE, "probe.Third");

        var registry = PatchRegistry.load(directory, mod -> true, target -> true, this::mount);
        assertEquals(List.of("second", "first", "third"), mounted);
        assertTrue(registry.matches("probe.First", marker("shared", 0)));
        assertTrue(registry.matches("probe.Second", marker("extra", 0)));
        assertTrue(registry.matches("probe.Third", marker("another", 0)));
    }

    @Test
    void ignoresMisplacedPatches() throws IOException {
        writeBundleAt("flat", "flat", "flat", "installed", "client", MIMETYPE, "probe.Flat");
        writeBundleAt("installed/nested.mpatch/deep", "deep", "deep", "installed", "client", MIMETYPE, "probe.Deep");
        writeBundleAt("other/mismatch", "mismatch", "mismatch", "installed", "client", MIMETYPE, "probe.Mismatch");
        writeBundle("valid", "valid", "installed", "client", "probe.Valid");

        var registry = PatchRegistry.load(directory, mod -> true, target -> true, this::mount);
        assertEquals(List.of("valid"), mounted);
        assertEquals(List.of(marker("valid", 0)), registry.mixins());
    }

    @Test
    void acceptsOnlyTheExactCurrentMimetype() throws IOException {
        var invalidMimetypes = List.of("application/vnd.monvhua.patch", "BF/monvhua-patch/2", MIMETYPE + "\n",
                "\uFEFF" + MIMETYPE);
        for (int i = 0; i < invalidMimetypes.size(); i++) {
            var name = "invalid" + i;
            writeBundleAt("installed/" + name, name, name, "installed", "client", invalidMimetypes.get(i),
                    "probe.Invalid" + i);
        }
        writeBundle("valid", "valid", "installed", "client", "probe.Valid");

        var registry = PatchRegistry.load(directory, mod -> true, target -> true, this::mount);
        assertEquals(List.of("valid"), mounted);
        assertEquals(List.of(marker("valid", 0)), registry.mixins());
    }

    @Test
    void conflictingTargetsAndDuplicateIdsLeaveOtherTargetsEnabled() throws IOException {
        writeBundle("first", "one", "installed", "client", "probe.Conflict", "probe.Selected");
        writeBundle("second", "two", "installed", "client", "probe.Conflict");
        writeBundle("third", "duplicate", "installed", "client", "probe.DuplicateFirst");
        writeBundle("fourth", "duplicate", "other", "client", "probe.DuplicateSecond");

        var registry = PatchRegistry.load(directory, mod -> true, target -> true, this::mount);
        assertEquals(List.of("one"), mounted);
        assertEquals(List.of(marker("first", 1)), registry.mixins());
        assertTrue(registry.matches("probe.Selected", marker("first", 1)));
        assertFalse(registry.matches("probe.Conflict", marker("first", 0)));
        assertEquals("patched", apply(registry, "probe.Selected", marker("first", 1)).fields.getFirst().name);
    }

    @Test
    void invalidMountAndFailedOrDeclinedTransformsLeaveOtherTargetsEligible() throws IOException {
        writeBundle("broken", "broken", "installed", "client", "probe.BadMount");
        writeBundle("multiple", "multiple", "installed", "client", "probe.Declined", "probe.Failed", "probe.Selected");

        var registry = PatchRegistry.load(directory, "installed"::equals, target -> true, archive -> {
            if (archive.metadata().id().equals("broken")) {
                throw new IOException("Simulated mount failure");
            }
            return mount(archive);
        });
        assertEquals(List.of("multiple"), mounted);
        assertTrue(apply(registry, "probe.Declined", marker("multiple", 0)).fields.isEmpty());
        assertTrue(apply(registry, "probe.Failed", marker("multiple", 1)).fields.isEmpty());
        assertTrue(apply(registry, "probe.Selected", marker("multiple", 1)).fields.isEmpty());
        assertEquals("patched", apply(registry, "probe.Selected", marker("multiple", 2)).fields.getFirst().name);
    }

    @Test
    void keepsDeferredMixinReferencesWhilePublishingEdits() throws IOException {
        writeBundle("example", "example", "installed", "client", "probe.Selected");
        var registry = load(Set.of("probe.Selected"));
        var node = new ClassNode();
        node.version = Opcodes.V21;
        node.name = "probe/Selected";
        node.superName = "java/lang/Object";
        var field = new FieldNode(Opcodes.ACC_PRIVATE, "existing", "I", null, null);
        node.fields.add(field);
        for (var name : List.of("edit", "deferred")) {
            var method = new MethodNode(Opcodes.ACC_PUBLIC, name, "()V", null, null);
            method.visitInsn(Opcodes.RETURN);
            method.visitMaxs(0, 1);
            node.methods.add(method);
        }
        var deferred = node.methods.getLast();
        var instruction = deferred.instructions.getFirst();
        registry.apply("probe.Selected", node, marker("example", 0));

        assertEquals(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, node.methods.getFirst().access);
        assertEquals("patched", node.fields.getLast().name);
        assertSame(field, node.fields.getFirst());
        assertSame(deferred, node.methods.getLast());
        assertSame(instruction, node.methods.getLast().instructions.getFirst());
    }

    @Test
    void materializedBundlesAreContentAddressedAndCheckedBeforeReuse() throws IOException {
        var first = writeBundle("original", "same", "installed", "client", "probe.One");
        var second = writeBundle("updated", "same", "installed", "client", "probe.Two");
        var archive = PatchArchive.read(first);
        var cache = directory.resolve("cache");
        var cached = archive.materialize(cache);

        assertTrue(cached.getFileName().toString().matches("[a-f0-9]{64}\\.mpatch"));
        assertArrayEquals(Files.readAllBytes(first), Files.readAllBytes(cached));
        assertNotEquals(cached, PatchArchive.read(second).materialize(cache));
        Files.writeString(cached, "corrupted");
        assertEquals(cached, archive.materialize(cache));
        assertArrayEquals(Files.readAllBytes(first), Files.readAllBytes(cached));
    }

    private PatchRegistry load(Set<String> presentTargets) {
        return PatchRegistry.load(directory, "installed"::equals, presentTargets::contains, this::mount);
    }

    private ClassLoader mount(PatchArchive archive) throws IOException {
        var cached = archive.materialize(directory.resolve("cache"));
        var loader = new URLClassLoader(new URL[] { cached.toUri().toURL() }, TestingPatch.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                loadedClasses.add(name);
                return super.findClass(name);
            }
        };
        loaders.add(loader);
        mounted.add(archive.metadata().id());
        return loader;
    }

    private static ClassNode apply(PatchRegistry registry, String target, String marker) {
        var node = new ClassNode();
        node.version = Opcodes.V21;
        node.name = target.replace('.', '/');
        node.superName = "java/lang/Object";
        registry.apply(target, node, marker);
        return node;
    }

    private Path writeBundle(String fileName, String id, String targetMod, String side, String... targets)
            throws IOException {
        return writeBundleAt(targetMod + "/" + fileName, fileName, id, targetMod, side, MIMETYPE, targets);
    }

    private Path writeBundleAt(String relativeName, String classGroup, String id, String targetMod, String side,
            String mimetype, String... targets) throws IOException {
        var metadata = new JsonObject();
        metadata.addProperty("id", id);
        metadata.addProperty("targetMod", targetMod);
        metadata.addProperty("side", side);
        metadata.addProperty("description", "Test bundle");
        metadata.addProperty("entrypoint", entrypoint(classGroup));
        var mixinPrefixLength = PatchArchive.MIXIN_PACKAGE.length() + 1;
        var targetNames = new JsonObject();
        for (int i = 0; i < targets.length; i++) {
            targetNames.addProperty(targets[i], marker(classGroup, i).substring(mixinPrefixLength));
        }
        metadata.add("targets", targetNames);

        var path = directory.resolve(relativeName + ".mpatch");
        Files.createDirectories(path.getParent());
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            writeMimetype(zip, mimetype.getBytes(StandardCharsets.UTF_8));
            write(zip, new ZipEntry("metadata.json"), metadata.toString().getBytes(StandardCharsets.UTF_8));
            writeClass(zip, entrypoint(classGroup), Type.getInternalName(TestingPatch.class));
            for (int i = 0; i < targets.length; i++) {
                writeClass(zip, marker(classGroup, i), "java/lang/Object");
            }
        }
        return path;
    }

    private static String entrypoint(String name) {
        return "com.monvhua.patch.probe." + name + ".Entrypoint";
    }

    private static String marker(String name, int index) {
        return PatchArchive.MIXIN_PACKAGE + "." + name + ".Marker" + index;
    }

    private static void writeMimetype(ZipOutputStream zip, byte[] mimetype) throws IOException {
        var crc = new CRC32();
        crc.update(mimetype);
        var entry = new ZipEntry("mimetype");
        entry.setTimeLocal(LocalDateTime.of(1980, 1, 2, 0, 0));
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(mimetype.length);
        entry.setCompressedSize(mimetype.length);
        entry.setCrc(crc.getValue());
        write(zip, entry, mimetype);
    }

    private static void writeClass(ZipOutputStream zip, String name, String superclass) throws IOException {
        var className = name.replace('.', '/');
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, className, null, superclass, null);
        var constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, superclass, "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        writer.visitEnd();
        write(zip, new ZipEntry(className + ".class"), writer.toByteArray());
    }

    private static void write(ZipOutputStream zip, ZipEntry entry, byte[] bytes) throws IOException {
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }
}
