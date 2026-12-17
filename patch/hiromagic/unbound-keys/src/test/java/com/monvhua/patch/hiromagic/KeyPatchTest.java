package com.monvhua.patch.hiromagic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

class KeyPatchTest implements Opcodes {
    private static final String TARGET = "cn/blockforge/generated/modc6a83298/HiromagicKeyBindings";
    private static final String CLIENT = "net/minecraft/class_310";
    private static final String BINDING = "net/minecraft/class_304";
    private static final String WINDOW = "net/minecraft/class_1041";
    private static final String INPUT = "net/minecraft/class_3675";
    private static final String KEY = INPUT + "$class_306";
    private static final String TYPE = INPUT + "$class_307";

    @Test
    void unboundBindingBranchesAroundBothPollsAndPatchIsIdempotent() {
        var target = fixture(false, false, "method_15987");
        var instructions = target.methods.getFirst().instructions;
        var original = instructions.toArray();
        var frames = Arrays.stream(original).filter(FrameNode.class::isInstance).toList();
        var windowCheck = Arrays.stream(original).filter(instruction -> instruction.getOpcode() == IFNONNULL)
                .map(JumpInsnNode.class::cast).findFirst().orElseThrow();
        var originalWindowPath = Arrays.stream(original).dropWhile(instruction -> instruction != windowCheck.label)
                .filter(instruction -> instruction.getOpcode() >= 0).findFirst().orElseThrow();
        var missingClient = Arrays.stream(original).filter(instruction -> instruction.getOpcode() == IFNULL)
                .map(JumpInsnNode.class::cast).findFirst().orElseThrow();

        var patch = new KeyPatch();
        assertTrue(patch.apply(target));
        assertEquals(original.length + 6, instructions.size());
        assertEquals(frames, Arrays.stream(instructions.toArray()).filter(FrameNode.class::isInstance).toList());

        var guard = Arrays.stream(instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).filter(call -> "method_1415".equals(call.name))
                .findFirst().orElseThrow();
        assertEquals(BINDING, guard.owner);
        assertEquals("()Z", guard.desc);
        var loadBinding = (VarInsnNode) guard.getPrevious();
        assertEquals(ALOAD, loadBinding.getOpcode());
        assertEquals(1, loadBinding.var);
        var id = (LdcInsnNode) guard.getNext();
        assertEquals("hiromagic", id.cst);
        var gate = (MethodInsnNode) id.getNext();
        assertEquals(INVOKESTATIC, gate.getOpcode());
        assertEquals("com/monvhua/patch/PatchSwitches", gate.owner);
        assertEquals("enabled", gate.name);
        assertEquals("(Ljava/lang/String;)Z", gate.desc);
        var mask = gate.getNext();
        assertEquals(IAND, mask.getOpcode());
        var branch = (JumpInsnNode) mask.getNext();
        assertEquals(IFNE, branch.getOpcode());
        assertSame(missingClient.label, branch.label);
        assertSame(originalWindowPath, branch.getNext());

        // A bound key executes the original keyboard or mouse poll with the original code getter.
        var preserved = Arrays.stream(instructions.toArray())
                .filter(instruction -> instruction != loadBinding && instruction != guard && instruction != branch)
                .filter(instruction -> instruction != id && instruction != gate && instruction != mask)
                .toArray(AbstractInsnNode[]::new);
        assertArrayEquals(original, preserved);

        var patched = write(target);
        assertFalse(patch.apply(target));
        assertArrayEquals(patched, write(target));
    }

    @Test
    void leavesAnUpstreamGuardAlone() {
        assertUnchanged(fixture(true, false, "method_15987"));
    }

    @Test
    void leavesAnUpstreamGuardInTheCallersAlone() {
        assertUnchanged(fixture(false, true, "method_15987"));
    }

    @Test
    void leavesAnUnknownKeyboardPollAlone() {
        assertUnchanged(fixture(false, false, "futurePoll"));
    }

    @Test
    void leavesMissingOrAmbiguousMethodsAlone() {
        var target = fixture(false, false, "method_15987");
        var method = target.methods.removeFirst();
        assertUnchanged(target);
        target.methods.add(method);
        target.methods.add(method);
        assertUnchanged(target);
    }

    private static void assertUnchanged(ClassNode target) {
        var original = write(target);
        assertFalse(new KeyPatch().apply(target));
        assertArrayEquals(original, write(target));
    }

    private static byte[] write(ClassNode target) {
        var writer = new ClassWriter(0);
        target.accept(writer);
        return writer.toByteArray();
    }

    private static ClassNode fixture(boolean guardedPoll, boolean guardedCallers, String keyboardPoll) {
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(V21, ACC_PUBLIC | ACC_FINAL, TARGET, null, "java/lang/Object", null);
        var method = writer.visitMethod(ACC_PRIVATE | ACC_STATIC, "held", "(L" + CLIENT + ";L" + BINDING + ";)Z",
                null, null);
        var missing = new Label();
        var query = new Label();
        var keyboard = new Label();
        var mouse = new Label();
        var unsupported = new Label();
        method.visitCode();
        method.visitVarInsn(ALOAD, 0);
        method.visitJumpInsn(IFNULL, missing);
        method.visitVarInsn(ALOAD, 0);
        method.visitMethodInsn(INVOKEVIRTUAL, CLIENT, "method_22683", "()L" + WINDOW + ";", false);
        method.visitJumpInsn(IFNONNULL, query);
        method.visitLabel(missing);
        method.visitInsn(ICONST_0);
        method.visitInsn(IRETURN);
        method.visitLabel(query);
        if (guardedPoll) {
            method.visitVarInsn(ALOAD, 1);
            method.visitMethodInsn(INVOKEVIRTUAL, BINDING, "method_1415", "()Z", false);
            method.visitJumpInsn(IFNE, missing);
        }
        method.visitVarInsn(ALOAD, 0);
        method.visitMethodInsn(INVOKEVIRTUAL, CLIENT, "method_22683", "()L" + WINDOW + ";", false);
        method.visitVarInsn(ASTORE, 2);
        method.visitVarInsn(ALOAD, 1);
        method.visitMethodInsn(INVOKESTATIC, "net/fabricmc/fabric/api/client/keybinding/v1/KeyBindingHelper",
                "getBoundKeyOf", "(L" + BINDING + ";)L" + KEY + ";", false);
        method.visitVarInsn(ASTORE, 3);
        method.visitFieldInsn(GETSTATIC, TARGET + "$1", "$SwitchMap$net$minecraft$client$util$InputUtil$Type", "[I");
        method.visitVarInsn(ALOAD, 3);
        method.visitMethodInsn(INVOKEVIRTUAL, KEY, "method_1442", "()L" + TYPE + ";", false);
        method.visitMethodInsn(INVOKEVIRTUAL, TYPE, "ordinal", "()I", false);
        method.visitInsn(IALOAD);
        method.visitLookupSwitchInsn(unsupported, new int[] { 1, 2 }, new Label[] { keyboard, mouse });
        method.visitLabel(keyboard);
        pollArguments(method);
        method.visitMethodInsn(INVOKESTATIC, INPUT, keyboardPoll, "(JI)Z", false);
        method.visitInsn(IRETURN);
        method.visitLabel(mouse);
        pollArguments(method);
        method.visitMethodInsn(INVOKESTATIC, "org/lwjgl/glfw/GLFW", "glfwGetMouseButton", "(JI)I", false);
        method.visitInsn(IRETURN);
        method.visitLabel(unsupported);
        method.visitInsn(ICONST_0);
        method.visitInsn(IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        caller(writer, "wheelHeld", "WHEEL", guardedCallers);
        caller(writer, "castHeld", "CAST", guardedCallers);
        writer.visitEnd();

        var node = new ClassNode();
        new ClassReader(writer.toByteArray()).accept(node, 0);
        return node;
    }

    private static void pollArguments(MethodVisitor method) {
        method.visitVarInsn(ALOAD, 2);
        method.visitMethodInsn(INVOKEVIRTUAL, WINDOW, "method_4490", "()J", false);
        method.visitVarInsn(ALOAD, 3);
        method.visitMethodInsn(INVOKEVIRTUAL, KEY, "method_1444", "()I", false);
    }

    private static void caller(ClassWriter writer, String name, String binding, boolean guarded) {
        var method = writer.visitMethod(ACC_PUBLIC | ACC_STATIC, name, "(L" + CLIENT + ";)Z", null, null);
        method.visitCode();
        if (guarded) {
            var bound = new Label();
            method.visitFieldInsn(GETSTATIC, TARGET, binding, "L" + BINDING + ";");
            method.visitMethodInsn(INVOKEVIRTUAL, BINDING, "method_1415", "()Z", false);
            method.visitJumpInsn(IFEQ, bound);
            method.visitInsn(ICONST_0);
            method.visitInsn(IRETURN);
            method.visitLabel(bound);
        }
        method.visitVarInsn(ALOAD, 0);
        method.visitFieldInsn(GETSTATIC, TARGET, binding, "L" + BINDING + ";");
        method.visitMethodInsn(INVOKESTATIC, TARGET, "held", "(L" + CLIENT + ";L" + BINDING + ";)Z", false);
        method.visitInsn(IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
    }
}
