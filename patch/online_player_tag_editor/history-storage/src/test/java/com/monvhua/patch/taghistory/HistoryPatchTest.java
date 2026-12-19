package com.monvhua.patch.taghistory;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

class HistoryPatchTest {
    private final HistoryPatch patch = new HistoryPatch();

    @Test
    void rewritesBothMethodsOnceWithVerifiableStackAndRetainsWindow() throws Exception {
        var target = fixture();
        assertTrue(patch.apply(target));
        assertEquals(List.of("toString", "of", "getOrDefault", "window", "retry", "copyOf"),
                calls(target, "historyFor"));
        assertEquals(List.of("save"), calls(target, "save"));
        assertEquals(List.of("shouldRecordChange", "updateObservedScore", "recordScore"),
                calls(target, "recordScoreChange"));
        assertEquals(List.of("data", "toString", "valueOf", "put", "saveObserved"),
                calls(target, "updateObservedScore"));
        for (var method : target.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(target.name, method);
        }
        assertSkipped(target);
    }

    @Test
    void skipsAnUpstreamReadFixAndAnUnrecognizedWriterWithoutPartialChanges() throws IOException {
        var fixed = fixture();
        var method = fixed.methods.stream().filter(m -> m.name.equals("historyFor")).findFirst().orElseThrow();
        for (var instruction : method.instructions.toArray()) {
            if (instruction instanceof MethodInsnNode call && call.name.equals("save")) {
                method.instructions.remove(call.getPrevious());
                method.instructions.remove(call);
            }
        }
        assertSkipped(fixed);
        var unknown = fixture();
        unknown.methods.removeIf(m -> m.name.equals("save"));
        assertSkipped(unknown);
        var other = fixture();
        other.name = "unknown/Service";
        assertSkipped(other);
    }

    @Test
    void unknownStoragePathAndAnUpstreamAtomicWriterAreLeftIntact() throws IOException {
        var upstream = fixture();
        upstream.methods.removeIf(m -> m.name.equals("save"));
        upstream.methods.stream().filter(m -> m.name.equals("upstreamSave")).findFirst().orElseThrow().name = "save";
        assertSkipped(upstream);
        var unknown = fixture();
        for (var method : unknown.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof FieldInsnNode field && field.name.equals("HISTORY_PATH")) {
                    field.name = "OTHER_PATH";
                }
            }
        }
        assertSkipped(unknown);
    }

    private static List<String> calls(ClassNode node, String method) {
        var code = node.methods.stream().filter(m -> m.name.equals(method)).findFirst().orElseThrow().instructions;
        return Arrays.stream(code.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).map(m -> m.name).toList();
    }

    private void assertSkipped(ClassNode target) {
        var before = bytes(target);
        assertFalse(patch.apply(target));
        assertArrayEquals(before, bytes(target));
    }

    private static byte[] bytes(ClassNode node) {
        var writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static ClassNode fixture() throws IOException {
        var result = new ClassNode();
        try (var stream = HistoryPatchTest.class.getResourceAsStream(
                "/com/lantern/onlineplayertageditor/scoreboard/MonvhuaHistoryService.class")) {
            new ClassReader(stream).accept(result, 0);
        }
        return result;
    }
}
