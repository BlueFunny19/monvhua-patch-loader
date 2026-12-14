package com.monvhua.patch.title;

import java.util.ArrayList;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;

final class TitleBytecode {
    static final String GL_STATE = "com/monvhua/patch/title/runtime/TitleGlState";
    static final String FRAMEBUFFER = "me/shiiyuko/manosaba/utils/FramebufferUtils";
    static final String RESOLUTION = FRAMEBUFFER + "$Resolution";
    static final String BUILD_SURFACE_DESCRIPTOR = "()L" + RESOLUTION + ";";
    static final String SKIA_CONTEXT = "Lorg/jetbrains/skia/DirectContext;";

    private static final String LEGACY_GL_STATE = "me/shiiyuko/manosaba/utils/GlStateUtils";

    private TitleBytecode() {
    }

    static MethodInsnNode call(MethodNode method, String owner, String name, String descriptor) {
        if (method == null) {
            return null;
        }
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner)
                    && call.name.equals(name) && call.desc.equals(descriptor)) {
                return call;
            }
        }
        return null;
    }

    static AbstractInsnNode previousOpcode(AbstractInsnNode instruction) {
        AbstractInsnNode previous = instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) {
            previous = previous.getPrevious();
        }
        return previous;
    }

    static List<MethodInsnNode> legacyGlCalls(MethodNode render) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode instruction : render.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(LEGACY_GL_STATE)
                    && call.desc.equals("()V")
                    && (call.name.equals("save") || call.name.equals("restore"))) {
                if (!(call.getPrevious() instanceof FieldInsnNode receiver)
                        || receiver.getOpcode() != Opcodes.GETSTATIC || !receiver.owner.equals(LEGACY_GL_STATE)
                        || !receiver.name.equals("INSTANCE") || !receiver.desc.equals("L" + LEGACY_GL_STATE + ";")) {
                    return List.of();
                }
                calls.add(call);
            }
        }
        return calls.stream().map(call -> call.name).toList().equals(List.of("save", "restore", "restore"))
                ? calls
                : List.of();
    }

    static void removeLegacyGlCalls(MethodNode render, List<MethodInsnNode> calls) {
        for (MethodInsnNode call : calls) {
            render.instructions.remove(call.getPrevious());
            render.instructions.remove(call);
        }
    }

    static void guardResolution(InsnList instructions, MethodInsnNode resolution, int returnOpcode) {
        LabelNode invalid = new LabelNode();
        LabelNode valid = new LabelNode();
        InsnList guard = new InsnList();
        for (String getter : List.of("getFramebuffer", "getWidth", "getHeight")) {
            guard.add(new InsnNode(Opcodes.DUP));
            guard.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, RESOLUTION, getter, "()I", false));
            guard.add(new JumpInsnNode(Opcodes.IFLE, invalid));
        }
        guard.add(new JumpInsnNode(Opcodes.GOTO, valid));
        guard.add(invalid);
        if (returnOpcode != Opcodes.ARETURN) {
            guard.add(new InsnNode(Opcodes.POP));
            if (returnOpcode == Opcodes.IRETURN) {
                guard.add(new InsnNode(Opcodes.ICONST_0));
            }
        }
        guard.add(new InsnNode(returnOpcode));
        guard.add(valid);
        instructions.insert(resolution, guard);
    }

    static void preserveGlState(MethodNode method, int returnOpcode) {
        int stateLocal = method.maxLocals++;
        LabelNode start = new LabelNode();
        LabelNode end = new LabelNode();
        LabelNode exceptionalExit = new LabelNode();
        InsnList capture = new InsnList();
        capture.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GL_STATE, "capture", "()L" + GL_STATE + ";", false));
        capture.add(new VarInsnNode(Opcodes.ASTORE, stateLocal));
        capture.add(start);

        // Route all normal exits through one restore and add an outer finally for exceptions.
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() == returnOpcode) {
                method.instructions.set(instruction, new JumpInsnNode(Opcodes.GOTO, end));
            }
        }
        method.instructions.insert(capture);
        method.instructions.add(end);
        appendRestore(method.instructions, stateLocal);
        method.instructions.add(new InsnNode(returnOpcode));
        method.instructions.add(exceptionalExit);
        appendRestore(method.instructions, stateLocal);
        method.instructions.add(new InsnNode(Opcodes.ATHROW));
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, exceptionalExit, null));
    }

    private static void appendRestore(InsnList instructions, int local) {
        instructions.add(new VarInsnNode(Opcodes.ALOAD, local));
        instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GL_STATE, "restore", "()V", false));
    }
}
