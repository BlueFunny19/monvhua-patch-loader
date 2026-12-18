package com.monvhua.patch.dizziness;

import java.util.Arrays;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import com.monvhua.patch.ClassPatch;
import com.monvhua.patch.PatchSwitches;

public final class DizzinessPatch implements ClassPatch {
    private static final String LIVING = "net/minecraft/class_1309";
    private static final String PLAYER = "net/minecraft/class_1657";
    private static final String LEVEL = "net/minecraft/class_1937";
    private static final String HELPER_DESC = "(L" + PLAYER + ";)V";
    private static final String HANDLER_DESC = "(DFLnet/minecraft/class_1282;"
            + "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V";

    @Override
    public boolean apply(ClassNode target) {
        if (!LIVING.equals(target.name)) {
            return false;
        }
        var handlers = target.methods.stream().filter(method -> method.name.endsWith("$mano_effect$onCauseFallDamage")
                && HANDLER_DESC.equals(method.desc) && method.access == Opcodes.ACC_PRIVATE).toList();
        var helpers = target.methods.stream().filter(method -> method.name.equals("applyDizziness")
                && HELPER_DESC.equals(method.desc)).toList();
        if (handlers.size() != 1 || helpers.size() != 1 || !isDizzinessHelper(helpers.getFirst())) {
            return false;
        }

        var handler = handlers.getFirst();
        var body = instructions(handler);
        var calls = body.stream().filter(node -> node instanceof MethodInsnNode call && call.owner.equals(LIVING)
                && call.name.equals("applyDizziness") && call.desc.equals(HELPER_DESC)).toList();
        if (calls.size() != 1 || calls.getFirst().getOpcode() != Opcodes.INVOKESTATIC) {
            return false;
        }

        // The original comparison jumps past just the dizziness call, before other injury checks.
        int index = body.indexOf(calls.getFirst());
        if (index < 5 || index + 1 >= body.size() || body.get(index - 5).getOpcode() != Opcodes.DLOAD
                || !(body.get(index - 4) instanceof LdcInsnNode height) || !Double.valueOf(8.0).equals(height.cst)
                || body.get(index - 3).getOpcode() != Opcodes.DCMPL
                || !(body.get(index - 2) instanceof JumpInsnNode below) || below.getOpcode() != Opcodes.IFLT
                || !(body.get(index - 1) instanceof VarInsnNode player) || player.getOpcode() != Opcodes.ALOAD
                || nextInstruction(below.label) != body.get(index + 1)
                || !(body.get(index + 1) instanceof MethodInsnNode next)
                || !next.owner.equals("com/example/Mano_effect") || !next.name.equals("getFallDamageEnabled")
                || !next.desc.equals("()Z") || next.getOpcode() != Opcodes.INVOKESTATIC) {
            return false;
        }

        // An upstream fix may return on the client before checking the fall distance.
        if (body.subList(0, index).stream().anyMatch(node -> node instanceof MethodInsnNode call
                && call.owner.equals(LEVEL) && call.name.equals("method_8608") && call.desc.equals("()Z"))) {
            return false;
        }

        // An integrated server uses this same class. Skip prediction only in the client world.
        var guard = new InsnList();
        guard.add(new VarInsnNode(Opcodes.ALOAD, player.var));
        guard.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, PLAYER, "method_37908", "()L" + LEVEL + ";", false));
        guard.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, LEVEL, "method_8608", "()Z", false));
        guard.add(new LdcInsnNode("dizziness"));
        guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, Type.getInternalName(PatchSwitches.class),
                "enabled", "(Ljava/lang/String;)Z", false));
        guard.add(new InsnNode(Opcodes.IAND));
        guard.add(new JumpInsnNode(Opcodes.IFNE, below.label));
        handler.instructions.insertBefore(player, guard);
        return true;
    }

    private static boolean isDizzinessHelper(MethodNode method) {
        var body = instructions(method);
        return method.access == (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC) && body.size() == 11
                && body.getFirst().getOpcode() == Opcodes.GETSTATIC
                && body.get(1) instanceof LdcInsnNode namespace && "mano_effect".equals(namespace.cst)
                && body.get(2) instanceof LdcInsnNode path && "dizziness".equals(path.cst)
                && body.get(8).getOpcode() == Opcodes.INVOKEDYNAMIC
                && body.get(9) instanceof MethodInsnNode use && use.owner.equals("java/util/Optional")
                && use.name.equals("ifPresent") && body.getLast().getOpcode() == Opcodes.RETURN;
    }

    private static List<AbstractInsnNode> instructions(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(node -> node.getOpcode() >= 0).toList();
    }

    private static AbstractInsnNode nextInstruction(AbstractInsnNode node) {
        while (node != null && node.getOpcode() < 0) {
            node = node.getNext();
        }
        return node;
    }
}
