package com.monvhua.patch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class PatchRegistry {
    private static final Logger LOG = LoggerFactory.getLogger("Monvhua Patch Loader");

    private final Map<String, Selection> patches;

    private PatchRegistry(Map<String, Selection> patches) {
        this.patches = Map.copyOf(patches);
    }

    static PatchRegistry empty() {
        return new PatchRegistry(Map.of());
    }

    static PatchRegistry load(Path directory, Predicate<String> isModLoaded, Predicate<String> targetExists,
            Mount mount) {
        return load(directory, isModLoaded, targetExists, mount, new PatchSwitches(), "client");
    }

    static PatchRegistry load(Path directory, Predicate<String> isModLoaded, Predicate<String> targetExists,
            Mount mount, PatchSwitches switches, String side) {
        var skipped = new LinkedHashSet<String>();
        var packages = discover(directory, skipped);
        var ids = new HashMap<String, Integer>();
        packages.forEach(archive -> ids.merge(archive.metadata().id(), 1, Integer::sum));

        var candidates = new LinkedHashMap<PatchArchive, Map<String, String>>();
        var targets = new HashMap<String, Integer>();
        for (var archive : packages) {
            var metadata = archive.metadata();
            var id = metadata.id();
            if (ids.get(id) > 1) {
                skipped.add(id + " (duplicate ID)");
                continue;
            }
            if (!metadata.side().equals("both") && !metadata.side().equals(side)) {
                skipped.add(id + " (other or unsupported side " + metadata.side() + ")");
                continue;
            }
            var entry = switches.register(metadata, isModLoaded.test(metadata.targetMod()));
            if (!entry.installed()) {
                skipped.add(id + " (missing mod " + metadata.targetMod() + ")");
                continue;
            }
            if (!metadata.live() && !entry.startEnabled()) {
                skipped.add(id + " (disabled at startup)");
                continue;
            }

            var presentTargets = new LinkedHashMap<String, String>();
            metadata.targets().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(target -> {
                if (targetExists.test(target.getKey())) {
                    presentTargets.put(target.getKey(), target.getValue());
                    targets.merge(target.getKey(), 1, Integer::sum);
                } else {
                    skipped.add(id + " (missing target " + target.getKey() + ")");
                }
            });
            if (!presentTargets.isEmpty()) {
                candidates.put(archive, presentTargets);
            }
        }

        var classes = new HashMap<String, Integer>();
        for (var candidate : candidates.entrySet()) {
            candidate.getValue().keySet().removeIf(target -> {
                if (targets.get(target) == 1) {
                    return false;
                }
                skipped.add(candidate.getKey().metadata().id() + " (conflicting target " + target + ")");
                return true;
            });
            if (!candidate.getValue().isEmpty()) {
                candidate.getKey().classes().forEach(name -> classes.merge(name, 1, Integer::sum));
            }
        }

        var ready = new ArrayList<String>();
        var selected = new HashMap<String, Selection>();
        for (var candidate : candidates.entrySet()) {
            var archive = candidate.getKey();
            var id = archive.metadata().id();
            if (candidate.getValue().isEmpty()) {
                continue;
            }
            if (archive.classes().stream().anyMatch(name -> classes.get(name) > 1)) {
                skipped.add(id + " (duplicate bundled class)");
                continue;
            }
            try {
                var loaded = new LoadedPatch(archive.metadata(), mount.attach(archive), switches.entry(id));
                loaded.status.ready(candidate.getValue().keySet());
                candidate.getValue().forEach((target, mixin) -> selected.put(target, new Selection(mixin, loaded)));
                ready.add(id);
            } catch (IOException | RuntimeException | LinkageError exception) {
                switches.entry(id).failed();
                skipped.add(id + " (mount failed)");
                LOG.debug("Could not mount patch {}", id, exception);
            }
        }
        LOG.info("Bundled patches ready {}, skipped entries {}", ready.size(), skipped.size());
        LOG.atLevel(ClassPatch.detailLevel()).log("Ready patches {}, skip reasons {}", ready, skipped);
        return new PatchRegistry(selected);
    }

    private static List<PatchArchive> discover(Path directory, Set<String> skipped) {
        var packages = new ArrayList<PatchArchive>();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            skipped.add("bundled patch directory (unreadable)");
            return packages;
        }
        try (var paths = Files.list(directory)) {
            var modDirectories = paths.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS));
            for (var modDirectory : modDirectories.sorted().toList()) {
                discoverModPatches(modDirectory, packages, skipped);
            }
        } catch (IOException | UncheckedIOException exception) {
            skipped.add("bundled patch directory (unreadable)");
            LOG.debug("Could not discover bundled patches", exception);
        }
        return packages;
    }

    private static void discoverModPatches(Path directory, List<PatchArchive> packages, Set<String> skipped) {
        var modId = directory.getFileName().toString();
        try (var paths = Files.list(directory)) {
            for (var path : paths.filter(PatchRegistry::isEmbeddedPatch).sorted().toList()) {
                var relativePath = modId + "/" + path.getFileName();
                try {
                    var archive = PatchArchive.read(path);
                    var targetMod = archive.metadata().targetMod();
                    if (!targetMod.equals(modId)) {
                        skipped.add(relativePath + " (target mod " + targetMod + " does not match directory)");
                        continue;
                    }
                    packages.add(archive);
                } catch (IOException | RuntimeException exception) {
                    skipped.add(relativePath + " (invalid bundle)");
                    LOG.debug("Could not read bundled patch {}", relativePath, exception);
                }
            }
        } catch (IOException | UncheckedIOException exception) {
            skipped.add(modId + " (unreadable directory)");
            LOG.debug("Could not discover bundled patches in {}", modId, exception);
        }
    }

    private static boolean isEmbeddedPatch(Path path) {
        return path.getFileName().toString().endsWith(".mpatch")
                && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
    }

    List<String> mixins() {
        return patches.values().stream().map(Selection::mixin).sorted().toList();
    }

    boolean matches(String target, String mixin) {
        var selection = patches.get(target);
        return selection != null && selection.mixin().equals(mixin);
    }

    void apply(String target, ClassNode classNode, String mixin) {
        var selection = patches.get(target);
        if (selection == null || !selection.mixin().equals(mixin) || !target.replace('.', '/').equals(classNode.name)) {
            return;
        }

        var patch = selection.patch();
        try {
            // Round-trip through bytes so the candidate cannot share labels or instructions with the original.
            var writer = new ClassWriter(0);
            classNode.accept(writer);
            var candidate = new ClassNode();
            new ClassReader(writer.toByteArray()).accept(candidate, 0);
            var fields = preserveUnchanged(classNode.fields, candidate.fields, FieldNode::accept);
            var methods = preserveUnchanged(classNode.methods, candidate.methods, MethodNode::accept);
            if (patch.apply(candidate)) {
                candidate.fields.replaceAll(fields);
                candidate.methods.replaceAll(methods);
                classNode.fields = candidate.fields;
                classNode.methods = candidate.methods;
                patch.status.record(target, true);
                LOG.atLevel(ClassPatch.detailLevel()).log("Applied patch {} to {}", patch.metadata.id(), target);
            } else {
                patch.status.record(target, false);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            patch.status.failed();
            LOG.warn("Could not apply patch {} to {}", patch.metadata.id(), target, exception);
        }
    }

    // MixinExtras may still have deferred work pointing to the original instructions.
    // Compare only the isolated copies, so serialization cannot invalidate those references.
    private static <T> UnaryOperator<T> preserveUnchanged(List<T> originals, List<T> copies,
            BiConsumer<T, ClassWriter> visit) {
        record Before<T>(T original, byte[] bytes) {
        }
        var before = new IdentityHashMap<T, Before<T>>();
        for (int i = 0; i < copies.size(); i++) {
            var copy = copies.get(i);
            before.put(copy, new Before<>(originals.get(i), serialize(copy, visit)));
        }
        return member -> {
            var prior = before.get(member);
            return prior != null && Arrays.equals(prior.bytes(), serialize(member, visit)) ? prior.original() : member;
        };
    }

    private static <T> byte[] serialize(T member, BiConsumer<T, ClassWriter> visit) {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, 0, "Member", null, "java/lang/Object", null);
        visit.accept(member, writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    @FunctionalInterface
    interface Mount {
        ClassLoader attach(PatchArchive archive) throws IOException;
    }

    private record Selection(String mixin, LoadedPatch patch) {
    }

    private static final class LoadedPatch {
        private final PatchArchive.Metadata metadata;
        private final ClassLoader loader;
        private final PatchSwitches.Entry status;
        private ClassPatch entrypoint;
        private boolean unavailable;

        private LoadedPatch(PatchArchive.Metadata metadata, ClassLoader loader, PatchSwitches.Entry status) {
            this.metadata = metadata;
            this.loader = loader;
            this.status = status;
        }

        private synchronized boolean apply(ClassNode target) throws ReflectiveOperationException {
            if (unavailable) {
                return false;
            }
            if (entrypoint == null) {
                try {
                    // Loading an entrypoint during Mixin discovery would re-enter Knot's transformer.
                    entrypoint = loader.loadClass(metadata.entrypoint()).asSubclass(ClassPatch.class)
                            .getConstructor().newInstance();
                } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
                    unavailable = true;
                    throw exception;
                }
            }
            return entrypoint.apply(target);
        }
    }
}
