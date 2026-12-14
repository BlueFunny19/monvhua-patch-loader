package com.monvhua.patch.skin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class SkinPatchTest {

    private static final String PLAYER_LIST_ENTRY = "net/minecraft/class_640";
    private static final String SKIN_MIXIN = "com.example.client.mixin.PlayerListEntryMixin";
    private static final String LOGGER = "org/slf4j/Logger";
    private static final String WARN = "(Ljava/lang/String;Ljava/lang/Object;)V";
    private static final String WARNINGS = "com/monvhua/patch/skin/runtime/SkinWarnings";
    private static final String MISSING_MESSAGE = "Skin data not found for: {}";

    @Test
    void patchesTheRenamedMergedMethodAndKeepsOtherCalls() {
        var target = createTarget();
        var loader = addSkinLoader(target, "md1234$loadSkinTexture", SKIN_MIXIN, MISSING_MESSAGE, "method_4616");

        assertTrue(new SkinPatch().apply(target));

        var calls = Arrays.stream(loader.instructions.toArray())
                .filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast)
                .map(call -> call.owner + "." + call.name)
                .toList();
        var expectedCalls = List.of(LOGGER + ".warn", "com/example/skin/SkinManager.readSkinFile",
                WARNINGS + ".warnMissing", "net/minecraft/class_1060.method_4616", "java/util/Map.put",
                WARNINGS + ".markLoaded", LOGGER + ".info");
        assertEquals(expectedCalls, calls);
        assertEquals(2, Arrays.stream(loader.instructions.toArray())
                .filter(instruction -> instruction.getOpcode() == Opcodes.ARETURN)
                .count());
    }

    @Test
    void leavesAnAlreadyPatchedClassUnchanged() {
        var target = createTarget();
        addSkinLoader(target, "loadSkinTexture", SKIN_MIXIN, MISSING_MESSAGE, "method_4616");
        var patch = new SkinPatch();
        assertTrue(patch.apply(target));
        var before = toBytes(target);

        assertFalse(patch.apply(target));
        assertArrayEquals(before, toBytes(target));
    }

    @Test
    void leavesAnUnknownSuccessPathUnchanged() {
        var target = createTarget();
        addSkinLoader(target, "loadSkinTexture", SKIN_MIXIN, MISSING_MESSAGE, "registerDifferentTexture");
        assertUnchanged(target);
    }

    @Test
    void leavesAnUnknownWarningUnchanged() {
        var target = createTarget();
        addSkinLoader(target, "loadSkinTexture", SKIN_MIXIN, "No skin data for {}", "method_4616");
        assertUnchanged(target);
    }

    @Test
    void leavesAnUnrelatedMixinUnchanged() {
        var target = createTarget();
        addSkinLoader(target, "loadSkinTexture", "com.example.OtherMixin", MISSING_MESSAGE, "method_4616");
        assertUnchanged(target);
    }

    @Test
    void leavesAmbiguousMethodsUnchanged() {
        var target = createTarget();
        addSkinLoader(target, "loadSkinTexture", SKIN_MIXIN, MISSING_MESSAGE, "method_4616");
        addSkinLoader(target, "secondSkinLoader", SKIN_MIXIN, MISSING_MESSAGE, "method_4616");
        assertUnchanged(target);
    }

    private static void assertUnchanged(ClassNode target) {
        var before = toBytes(target);
        assertFalse(new SkinPatch().apply(target));
        assertArrayEquals(before, toBytes(target));
    }

    private static byte[] toBytes(ClassNode target) {
        var writer = new ClassWriter(0);
        target.accept(writer);
        return writer.toByteArray();
    }

    private static ClassNode createTarget() {
        var target = new ClassNode();
        target.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, PLAYER_LIST_ENTRY, null, "java/lang/Object", null);
        return target;
    }

    private static MethodNode addSkinLoader(ClassNode target, String name, String mixin, String missingMessage,
            String registerTexture) {
        var method = (MethodNode) target.visitMethod(Opcodes.ACC_PRIVATE, name,
                "(Ljava/lang/String;Lcom/example/skin/SkinManager;)Lnet/minecraft/class_2960;", null, null);
        var annotation = method.visitAnnotation("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;", true);
        annotation.visit("mixin", mixin);
        annotation.visitEnd();

        method.visitCode();
        emitWarning(method, "An unrelated warning: {}");
        method.visitVarInsn(Opcodes.ALOAD, 2);
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/example/skin/SkinManager", "readSkinFile",
                "(Ljava/lang/String;)[B", false);
        method.visitVarInsn(Opcodes.ASTORE, 3);
        method.visitVarInsn(Opcodes.ALOAD, 3);
        var present = new Label();
        method.visitJumpInsn(Opcodes.IFNONNULL, present);
        emitWarning(method, missingMessage);
        method.visitInsn(Opcodes.ACONST_NULL);
        method.visitInsn(Opcodes.ARETURN);

        method.visitLabel(present);
        method.visitFrame(Opcodes.F_APPEND, 1, new Object[] { "[B" }, 0, null);
        method.visitInsn(Opcodes.ACONST_NULL);
        method.visitVarInsn(Opcodes.ASTORE, 4);
        method.visitInsn(Opcodes.ACONST_NULL);
        method.visitVarInsn(Opcodes.ALOAD, 4);
        method.visitInsn(Opcodes.ACONST_NULL);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/class_1060", registerTexture,
                "(Lnet/minecraft/class_2960;Lnet/minecraft/class_1044;)V", false);
        method.visitFieldInsn(Opcodes.GETSTATIC, PLAYER_LIST_ENTRY, "renamedTextures", "Ljava/util/Map;");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitVarInsn(Opcodes.ALOAD, 4);
        method.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "put",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", true);
        method.visitInsn(Opcodes.POP);
        emitLogger(method);
        method.visitLdcInsn("Loaded skin texture: {} -> {}");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitVarInsn(Opcodes.ALOAD, 4);
        method.visitMethodInsn(Opcodes.INVOKEINTERFACE, LOGGER, "info",
                "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V", true);
        method.visitVarInsn(Opcodes.ALOAD, 4);
        method.visitInsn(Opcodes.ARETURN);
        method.visitMaxs(4, 5);
        method.visitEnd();
        return method;
    }

    private static void emitWarning(MethodNode method, String message) {
        emitLogger(method);
        method.visitLdcInsn(message);
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitMethodInsn(Opcodes.INVOKEINTERFACE, LOGGER, "warn", WARN, true);
    }

    private static void emitLogger(MethodNode method) {
        method.visitFieldInsn(Opcodes.GETSTATIC, "com/example/Haidan1", "LOGGER", "Lorg/slf4j/Logger;");
    }
}
