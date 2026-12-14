package com.monvhua.patch.hiromagic;

import java.util.Arrays;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.monvhua.patch.ClassPatch;

public final class KeyPatch implements ClassPatch {
    private static final Logger LOGGER = LoggerFactory.getLogger(KeyPatch.class);

    private static final String TARGET = "cn/blockforge/generated/modc6a83298/HiromagicKeyBindings";
    private static final String CLIENT = "net/minecraft/class_310";
    private static final String BINDING = "net/minecraft/class_304";
    private static final String WINDOW = "net/minecraft/class_1041";
    private static final String INPUT = "net/minecraft/class_3675";
    private static final String KEY = INPUT + "$class_306";
    private static final String TYPE = INPUT + "$class_307";
    private static final String CLIENT_DESCRIPTOR = "(L" + CLIENT + ";)Z";
    private static final String HELD_DESCRIPTOR = "(L" + CLIENT + ";L" + BINDING + ";)Z";
    private static final String KEY_BINDING_HELPER = "net/fabricmc/fabric/api/client/keybinding/v1/KeyBindingHelper";

    @Override
    public boolean apply(ClassNode target) {
        if (!TARGET.equals(target.name)) {
            return skip("target class did not match");
        }

        var held = findMethod(target, "held", HELD_DESCRIPTOR, Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC);
        var wheel = findMethod(target, "wheelHeld", CLIENT_DESCRIPTOR, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        var cast = findMethod(target, "castHeld", CLIENT_DESCRIPTOR, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        if (held == null || wheel == null || cast == null) {
            return skip("polling method or callers are missing, ambiguous or have changed access");
        }

        var body = instructions(held);
        var earlyReturn = nullCheckReturn(body);
        var wheelBody = instructions(wheel);
        var castBody = instructions(cast);
        if (hasUnboundGuard(body, 0, loadAt(body, 0, 1))
                || (earlyReturn != null && hasUnboundGuard(body, 7, loadAt(body, 7, 1)))
                || (hasUnboundGuard(wheelBody, 0, bindingAt(wheelBody, 0, "WHEEL"))
                        && hasUnboundGuard(castBody, 0, bindingAt(castBody, 0, "CAST")))) {
            return skip("unbound bindings are already guarded");
        }
        if (earlyReturn == null || !delegates(wheelBody, "WHEEL") || !delegates(castBody, "CAST")
                || !pollsBoundKeyboardKey(body)) {
            return skip("unrecognized polling or caller instructions");
        }

        // Branch to the existing null return while only the two parameters are live in the frame.
        var guard = new InsnList();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
        guard.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, BINDING, "method_1415", "()Z", false));
        guard.add(new JumpInsnNode(Opcodes.IFNE, earlyReturn));
        held.instructions.insertBefore(body.get(7), guard);
        return true;
    }

    private static boolean skip(String reason) {
        LOGGER.atLevel(ClassPatch.detailLevel()).log("Hiromagic key patch skipped: {}", reason);
        return false;
    }

    private static MethodNode findMethod(ClassNode target, String name, String descriptor, int access) {
        var matches = target.methods.stream()
                .filter(method -> name.equals(method.name) && descriptor.equals(method.desc))
                .toList();
        if (matches.size() != 1) {
            return null;
        }
        var method = matches.getFirst();
        return method.access == access && method.tryCatchBlocks.isEmpty() ? method : null;
    }

    private static List<AbstractInsnNode> instructions(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(instruction -> instruction.getOpcode() >= 0)
                .toList();
    }

    private static boolean delegates(List<AbstractInsnNode> body, String field) {
        return body.size() == 4 && loadAt(body, 0, 0) && bindingAt(body, 1, field)
                && calls(body.get(2), Opcodes.INVOKESTATIC, TARGET, "held", HELD_DESCRIPTOR)
                && body.get(3).getOpcode() == Opcodes.IRETURN;
    }

    private static boolean hasUnboundGuard(List<AbstractInsnNode> body, int start, boolean loadsBinding) {
        if (!loadsBinding || body.size() < start + 4
                || !calls(body.get(start + 1), Opcodes.INVOKEVIRTUAL, BINDING, "method_1415", "()Z")
                || !(body.get(start + 2) instanceof JumpInsnNode branch)) {
            return false;
        }
        if (branch.getOpcode() == Opcodes.IFNE) {
            return returnsFalse(nextInstruction(branch.label));
        }
        return branch.getOpcode() == Opcodes.IFEQ && returnsFalse(body.get(start + 3));
    }

    private static LabelNode nullCheckReturn(List<AbstractInsnNode> body) {
        if (body.size() < 8 || !loadAt(body, 0, 0) || !loadAt(body, 2, 0)
                || !(body.get(1) instanceof JumpInsnNode noClient) || noClient.getOpcode() != Opcodes.IFNULL
                || !calls(body.get(3), Opcodes.INVOKEVIRTUAL, CLIENT, "method_22683", "()L" + WINDOW + ";")
                || !(body.get(4) instanceof JumpInsnNode hasWindow) || hasWindow.getOpcode() != Opcodes.IFNONNULL
                || nextInstruction(noClient.label) != body.get(5) || !returnsFalse(body.get(5))
                || nextInstruction(hasWindow.label) != body.get(7)) {
            return null;
        }
        return noClient.label;
    }

    private static boolean pollsBoundKeyboardKey(List<AbstractInsnNode> body) {
        // The bound key must go straight into the type switch, then supply the keyboard poll without a guard.
        var dispatch = body.stream().skip(7)
                .filter(instruction -> instruction instanceof JumpInsnNode || instruction.getOpcode() == Opcodes.IRETURN
                        || instruction.getOpcode() == Opcodes.LOOKUPSWITCH
                        || instruction.getOpcode() == Opcodes.TABLESWITCH)
                .findFirst().orElse(null);
        if (!(dispatch instanceof LookupSwitchInsnNode keyTypes) || !keyTypes.keys.equals(List.of(1, 2))) {
            return false;
        }
        int keySwitch = body.indexOf(keyTypes);
        int keyboard = body.indexOf(nextInstruction(keyTypes.labels.getFirst()));
        if (keySwitch < 13 || keyboard <= keySwitch || body.size() <= keyboard + 4) {
            return false;
        }

        return calls(body.get(11), Opcodes.INVOKESTATIC, KEY_BINDING_HELPER, "getBoundKeyOf",
                "(L" + BINDING + ";)L" + KEY + ";")
                && loadAt(body, 10, 1) && usesSlot(body.get(12), Opcodes.ASTORE, 3)
                && body.subList(13, keyboard).stream()
                        .noneMatch(instruction -> usesSlot(instruction, Opcodes.ASTORE, 3))
                && loadAt(body, keySwitch - 4, 3)
                && calls(body.get(keySwitch - 3), Opcodes.INVOKEVIRTUAL, KEY, "method_1442", "()L" + TYPE + ";")
                && calls(body.get(keySwitch - 2), Opcodes.INVOKEVIRTUAL, TYPE, "ordinal", "()I")
                && body.get(keySwitch - 1).getOpcode() == Opcodes.IALOAD
                && loadAt(body, keyboard, 2) && loadAt(body, keyboard + 2, 3)
                && calls(body.get(keyboard + 1), Opcodes.INVOKEVIRTUAL, WINDOW, "method_4490", "()J")
                && calls(body.get(keyboard + 3), Opcodes.INVOKEVIRTUAL, KEY, "method_1444", "()I")
                && calls(body.get(keyboard + 4), Opcodes.INVOKESTATIC, INPUT, "method_15987", "(JI)Z");
    }

    private static boolean loadAt(List<AbstractInsnNode> body, int index, int slot) {
        return body.size() > index && usesSlot(body.get(index), Opcodes.ALOAD, slot);
    }

    private static boolean usesSlot(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode access && access.getOpcode() == opcode && access.var == slot;
    }

    private static boolean bindingAt(List<AbstractInsnNode> body, int index, String name) {
        return body.size() > index && body.get(index) instanceof FieldInsnNode field
                && field.getOpcode() == Opcodes.GETSTATIC && TARGET.equals(field.owner) && name.equals(field.name)
                && ("L" + BINDING + ";").equals(field.desc);
    }

    private static boolean returnsFalse(AbstractInsnNode instruction) {
        if (instruction == null || instruction.getOpcode() != Opcodes.ICONST_0) {
            return false;
        }
        var next = nextInstruction(instruction);
        return next != null && next.getOpcode() == Opcodes.IRETURN;
    }

    private static boolean calls(AbstractInsnNode instruction, int opcode, String owner, String name,
            String descriptor) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == opcode && !call.itf
                && owner.equals(call.owner) && name.equals(call.name) && descriptor.equals(call.desc);
    }

    private static AbstractInsnNode nextInstruction(AbstractInsnNode anchor) {
        var instruction = anchor.getNext();
        while (instruction != null && instruction.getOpcode() < 0) {
            instruction = instruction.getNext();
        }
        return instruction;
    }
}
