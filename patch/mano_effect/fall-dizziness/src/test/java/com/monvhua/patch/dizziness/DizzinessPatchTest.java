package com.monvhua.patch.dizziness;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

class DizzinessPatchTest implements Opcodes {
    private static final String TARGET = "net/minecraft/class_1309";
    private static final String PLAYER = "net/minecraft/class_1657";
    private static final String HELPER = "(L" + PLAYER + ";)V";
    private final DizzinessPatch patch = new DizzinessPatch();

    @Test
    void onlySkipsTheClientGrantAndReusesTheInjuryBranch() throws AnalyzerException {
        var target = example();
        var handler = target.methods.getFirst();
        var original = handler.instructions.toArray();
        var helper = target.methods.getLast().instructions.toArray();
        assertTrue(patch.apply(target));
        new Analyzer<>(new BasicVerifier()).analyze(TARGET, handler);
        var body = handler.instructions.toArray();
        assertEquals(original.length + 7, body.length);
        var branches = Arrays.stream(body).filter(JumpInsnNode.class::isInstance).map(JumpInsnNode.class::cast)
                .toList();
        assertEquals(2, branches.size());
        var gate = branches.getLast();
        assertSame(branches.getFirst().label, gate.label);
        assertEquals(IFNE, gate.getOpcode());
        assertEquals(IAND, gate.getPrevious().getOpcode());
        var enabled = (MethodInsnNode) gate.getPrevious().getPrevious();
        assertEquals("com/monvhua/patch/PatchSwitches", enabled.owner);
        assertEquals("enabled", enabled.name);
        assertEquals("dizziness", ((LdcInsnNode) enabled.getPrevious()).cst);
        var side = (MethodInsnNode) enabled.getPrevious().getPrevious();
        assertEquals("method_8608", side.name);
        assertEquals("method_37908", ((MethodInsnNode) side.getPrevious()).name);
        assertEquals(((VarInsnNode) gate.getNext()).var, ((VarInsnNode) side.getPrevious().getPrevious()).var);
        assertEquals("applyDizziness", ((MethodInsnNode) gate.getNext().getNext()).name);
        assertEquals("getFallDamageEnabled", ((MethodInsnNode) gate.label.getNext()).name);
        assertArrayEquals(helper, target.methods.getLast().instructions.toArray());
        assertSkipped(target);
    }

    @Test
    void skipsUpstreamClientReturnBeforeHeightCheck() {
        var target = example();
        var handler = target.methods.getFirst();
        var height = Arrays.stream(handler.instructions.toArray()).filter(node -> node.getOpcode() == DLOAD)
                .findFirst().orElseThrow();
        var server = new LabelNode();
        handler.instructions.insertBefore(height, new VarInsnNode(ALOAD, 6));
        handler.instructions.insertBefore(height,
                new MethodInsnNode(INVOKEVIRTUAL, PLAYER, "method_37908", "()Lnet/minecraft/class_1937;", false));
        handler.instructions.insertBefore(height,
                new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/class_1937", "method_8608", "()Z", false));
        handler.instructions.insertBefore(height, new JumpInsnNode(IFEQ, server));
        handler.instructions.insertBefore(height, new InsnNode(RETURN));
        handler.instructions.insertBefore(height, server);
        assertSkipped(target);
    }

    @Test
    void skipsUpstreamSideChecksInEitherMethod() {
        var target = example();
        var handler = target.methods.getFirst();
        var original = (JumpInsnNode) Arrays.stream(handler.instructions.toArray())
                .filter(JumpInsnNode.class::isInstance).findFirst().orElseThrow();
        var load = original.getNext();
        handler.instructions.insertBefore(load, new VarInsnNode(ALOAD, 6));
        handler.instructions.insertBefore(load,
                new MethodInsnNode(INVOKEVIRTUAL, PLAYER, "method_37908", "()Lnet/minecraft/class_1937;", false));
        handler.instructions.insertBefore(load,
                new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/class_1937", "method_8608", "()Z", false));
        handler.instructions.insertBefore(load, new JumpInsnNode(IFNE, original.label));
        assertSkipped(target);

        target = example();
        var helper = target.methods.getLast();
        var grant = new LabelNode();
        helper.instructions.insert(grant);
        helper.instructions.insert(new InsnNode(RETURN));
        helper.instructions.insert(new JumpInsnNode(IFEQ, grant));
        helper.instructions
                .insert(new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/class_1937", "method_8608", "()Z", false));
        helper.instructions.insert(
                new MethodInsnNode(INVOKEVIRTUAL, PLAYER, "method_37908", "()Lnet/minecraft/class_1937;", false));
        helper.instructions.insert(new VarInsnNode(ALOAD, 0));
        assertSkipped(target);
    }

    @Test
    void skipsUnrelatedEffectsAndAmbiguousOrMissingHandlers() {
        var target = example();
        ((LdcInsnNode) target.methods.getLast().instructions.get(2)).cst = "fracture";
        assertSkipped(target);
        target = example();
        target.methods.add(example().methods.getFirst());
        assertSkipped(target);
        target = example();
        target.methods.getFirst().name = "unrelated";
        assertSkipped(target);
        target = example();
        target.name = "other/Entity";
        assertSkipped(target);
    }

    @Test
    void rejectsBranchThatWouldSkipOtherInjuryLogic() {
        var target = example();
        var handler = target.methods.getFirst();
        var branch = (JumpInsnNode) Arrays.stream(handler.instructions.toArray())
                .filter(JumpInsnNode.class::isInstance).findFirst().orElseThrow();
        handler.instructions.insertBefore(branch.label, new InsnNode(NOP));
        assertSkipped(target);
    }

    private void assertSkipped(ClassNode target) {
        var before = target.methods.stream().map(method -> method.instructions.toArray()).toList();
        assertFalse(patch.apply(target));
        for (int i = 0; i < before.size(); i++) {
            assertArrayEquals(before.get(i), target.methods.get(i).instructions.toArray());
        }
    }

    private static ClassNode example() {
        var target = new ClassNode();
        target.name = TARGET;
        var handler = new MethodNode(ACC_PRIVATE, "handler$abc000$mano_effect$onCauseFallDamage",
                "(DFLnet/minecraft/class_1282;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V",
                null, null);
        var skip = new LabelNode();
        handler.visitVarInsn(ALOAD, 0);
        handler.visitTypeInsn(CHECKCAST, PLAYER);
        handler.visitVarInsn(ASTORE, 6);
        handler.visitVarInsn(DLOAD, 1);
        handler.visitLdcInsn(8.0);
        handler.visitInsn(DCMPL);
        handler.instructions.add(new JumpInsnNode(IFLT, skip));
        handler.visitVarInsn(ALOAD, 6);
        handler.visitMethodInsn(INVOKESTATIC, TARGET, "applyDizziness", HELPER, false);
        handler.instructions.add(skip);
        handler.visitMethodInsn(INVOKESTATIC, "com/example/Mano_effect", "getFallDamageEnabled", "()Z", false);
        handler.visitInsn(POP);
        handler.visitInsn(RETURN);
        handler.visitMaxs(4, 7);
        target.methods.add(handler);

        var helper = new MethodNode(ACC_PRIVATE | ACC_STATIC, "applyDizziness", HELPER, null, null);
        helper.visitFieldInsn(GETSTATIC, "net/minecraft/class_7923", "field_41174", "Lnet/minecraft/class_2378;");
        helper.visitLdcInsn("mano_effect");
        helper.visitLdcInsn("dizziness");
        helper.visitMethodInsn(INVOKESTATIC, "net/minecraft/class_2960", "method_60655",
                "(Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/class_2960;", false);
        helper.visitMethodInsn(INVOKEINTERFACE, "net/minecraft/class_2378", "method_10223",
                "(Lnet/minecraft/class_2960;)Ljava/util/Optional;", true);
        helper.visitVarInsn(ASTORE, 1);
        helper.visitVarInsn(ALOAD, 1);
        helper.visitVarInsn(ALOAD, 0);
        helper.visitInvokeDynamicInsn("accept", "(L" + PLAYER + ";)Ljava/util/function/Consumer;",
                new Handle(H_INVOKESTATIC, "example/Fixture", "bootstrap", "()V", false));
        helper.visitMethodInsn(INVOKEVIRTUAL, "java/util/Optional", "ifPresent", "(Ljava/util/function/Consumer;)V",
                false);
        helper.visitInsn(RETURN);
        helper.visitMaxs(3, 2);
        target.methods.add(helper);
        return target;
    }
}
