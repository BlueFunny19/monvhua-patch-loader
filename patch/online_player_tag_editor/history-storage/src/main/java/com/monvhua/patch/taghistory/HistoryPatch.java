package com.monvhua.patch.taghistory;

import java.util.Arrays;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.LoggerFactory;

import com.monvhua.patch.ClassPatch;

public final class HistoryPatch implements ClassPatch {
    private static final String SERVICE = "com/lantern/onlineplayertageditor/scoreboard/MonvhuaHistoryService";
    private static final String DATA = "L" + SERVICE + "$HistoryData;";
    private static final String SAVE = "(" + DATA + ")V";
    private static final String PATH = "Ljava/nio/file/Path;";
    private static final String GSON = "Lcom/google/gson/Gson;";
    private static final String STORE = "com/monvhua/patch/taghistory/HistoryStore";

    @Override
    public boolean apply(ClassNode target) {
        if (!SERVICE.equals(target.name)) {
            return false;
        }
        var read = method(target, "historyFor", "(Ljava/util/UUID;J)Ljava/util/List;");
        var save = method(target, "save", SAVE);
        if (read == null || save == null || !originalWriter(save) || !originalRead(read)) {
            LoggerFactory.getLogger(HistoryPatch.class).atLevel(ClassPatch.detailLevel())
                    .log("Skipping taghistory: unrecognized history service or already patched");
            return false;
        }

        // Keep the upstream window calculation and return value, but omit the unconditional put and save.
        var code = instructions(read);
        int start = code.size() - 11;
        read.instructions.insertBefore(code.get(start), delegate("retry", 3));
        for (int i = start; i < code.size() - 3; i++) {
            read.instructions.remove(code.get(i));
        }
        read.maxStack = Math.max(read.maxStack, 3);

        coalesceScoreChanges(target);
        skipRepeatedObservations(target);

        var replacement = new MethodNode(save.access, save.name, save.desc, save.signature,
                save.exceptions.toArray(String[]::new));
        replacement.instructions.add(delegate("save", 0));
        replacement.instructions.add(new InsnNode(Opcodes.RETURN));
        replacement.maxLocals = 1;
        replacement.maxStack = 3;
        target.methods.set(target.methods.indexOf(save), replacement);
        return true;
    }

    // In 2.6.x recordScore already updates the observed value. Only the other branch needs the extra call.
    private static void coalesceScoreChanges(ClassNode target) {
        var change = method(target, "recordScoreChange", "(Ljava/util/UUID;IIJ)Z");
        var record = method(target, "recordScore", "(Ljava/util/UUID;IJ)V");
        if (change == null || record == null || !change.tryCatchBlocks.isEmpty()) {
            return;
        }
        var code = instructions(change);
        var writer = instructions(record);
        if (code.size() != 15 || !variable(code.get(0), Opcodes.ALOAD, 0)
                || !variable(code.get(1), Opcodes.ILOAD, 2)
                || !call(code.get(2), SERVICE, "updateObservedScore", "(Ljava/util/UUID;I)V")
                || !variable(code.get(3), Opcodes.ILOAD, 1) || !variable(code.get(4), Opcodes.ILOAD, 2)
                || !call(code.get(5), "com/lantern/onlineplayertageditor/scoreboard/MonvhuaHistory",
                        "shouldRecordChange", "(II)Z")
                || !(code.get(6) instanceof JumpInsnNode branch) || branch.getOpcode() != Opcodes.IFNE
                || code.get(7).getOpcode() != Opcodes.ICONST_0 || code.get(8).getOpcode() != Opcodes.IRETURN
                || !variable(code.get(9), Opcodes.ALOAD, 0) || !variable(code.get(10), Opcodes.ILOAD, 2)
                || !variable(code.get(11), Opcodes.LLOAD, 3)
                || !call(code.get(12), SERVICE, "recordScore", record.desc)
                || code.get(13).getOpcode() != Opcodes.ICONST_1 || code.get(14).getOpcode() != Opcodes.IRETURN
                || writer.size() < 14 || !observedPut(writer, 9, 1)
                || writer.stream().noneMatch(i -> call(i, SERVICE, "save", SAVE))) {
            return;
        }
        var destination = branch.label.getNext();
        while (destination != null && destination.getOpcode() < 0) {
            destination = destination.getNext();
        }
        if (destination == code.get(9)) {
            for (var insn : code.subList(0, 3)) {
                change.instructions.remove(insn);
                change.instructions.insertBefore(code.get(7), insn);
            }
        }
    }

    private static boolean observedPut(List<AbstractInsnNode> code, int fieldIndex, int score) {
        return field(code.get(fieldIndex), Opcodes.GETFIELD, SERVICE + "$HistoryData", "observedScores",
                "Ljava/util/Map;")
                && variable(code.get(fieldIndex + 2), Opcodes.ILOAD, score)
                && call(code.get(fieldIndex + 3), "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;")
                && call(code.get(fieldIndex + 4), "java/util/Map", "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");
    }

    // Map.put returns the previous observed score. Reuse it to suppress unchanged manual assignments.
    private static void skipRepeatedObservations(ClassNode target) {
        var update = method(target, "updateObservedScore", "(Ljava/util/UUID;I)V");
        if (update == null || !update.tryCatchBlocks.isEmpty()) {
            return;
        }
        var code = instructions(update);
        if (code.size() != 16
                || !field(code.get(6), Opcodes.GETFIELD, SERVICE + "$HistoryData", "observedScores", "Ljava/util/Map;")
                || !variable(code.get(9), Opcodes.ILOAD, 1)
                || !call(code.get(10), "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;")
                || !call(code.get(11), "java/util/Map", "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")
                || code.get(12).getOpcode() != Opcodes.POP || !variable(code.get(13), Opcodes.ALOAD, 2)
                || !call(code.get(14), SERVICE, "save", SAVE) || code.get(15).getOpcode() != Opcodes.RETURN) {
            return;
        }
        var args = new InsnList();
        args.add(new VarInsnNode(Opcodes.ILOAD, 1));
        args.add(delegate("saveObserved", 2, "Ljava/lang/Object;I"));
        update.instructions.insertBefore(code.get(12), args);
        for (var insn : code.subList(12, 15)) {
            update.instructions.remove(insn);
        }
        update.maxStack = Math.max(update.maxStack, 5);
    }

    private static InsnList delegate(String name, int slot) {
        return delegate(name, slot, "");
    }

    private static InsnList delegate(String name, int slot, String prefix) {
        var code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, slot));
        code.add(new FieldInsnNode(Opcodes.GETSTATIC, SERVICE, "HISTORY_PATH", PATH));
        code.add(new FieldInsnNode(Opcodes.GETSTATIC, SERVICE, "GSON", GSON));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, STORE, name,
                "(" + prefix + "Ljava/lang/Object;" + PATH + GSON + ")V",
                false));
        return code;
    }

    private static MethodNode method(ClassNode target, String name, String descriptor) {
        var matches = target.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)
                && (m.access & Opcodes.ACC_STATIC) != 0).toList();
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    private static List<AbstractInsnNode> instructions(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList();
    }

    private static boolean originalRead(MethodNode method) {
        var code = instructions(method);
        int i = code.size() - 11;
        return i >= 2 && method.tryCatchBlocks.isEmpty()
                && call(code.get(i - 2), "com/lantern/onlineplayertageditor/scoreboard/MonvhuaHistory",
                        "window", "(Ljava/util/List;J)Ljava/util/List;")
                && variable(code.get(i - 1), Opcodes.ASTORE, 5)
                && variable(code.get(i), Opcodes.ALOAD, 3)
                && field(code.get(i + 1), Opcodes.GETFIELD, SERVICE + "$HistoryData", "players", "Ljava/util/Map;")
                && variable(code.get(i + 2), Opcodes.ALOAD, 4)
                && variable(code.get(i + 3), Opcodes.ALOAD, 5)
                && call(code.get(i + 4), "java/util/Map", "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")
                && code.get(i + 5).getOpcode() == Opcodes.POP
                && variable(code.get(i + 6), Opcodes.ALOAD, 3)
                && call(code.get(i + 7), SERVICE, "save", SAVE)
                && variable(code.get(i + 8), Opcodes.ALOAD, 5)
                && call(code.get(i + 9), "java/util/List", "copyOf", "(Ljava/util/Collection;)Ljava/util/List;")
                && code.get(i + 10).getOpcode() == Opcodes.ARETURN;
    }

    private static boolean originalWriter(MethodNode method) {
        var code = instructions(method);
        return (method.access & Opcodes.ACC_PRIVATE) != 0
                && method.tryCatchBlocks.stream().anyMatch(t -> "java/io/IOException".equals(t.type))
                && code.stream().noneMatch(i -> i instanceof MethodInsnNode m
                        && (m.name.equals("move") || m.name.equals("createTempFile") || m.owner.equals(STORE)))
                && code.stream().anyMatch(i -> field(i, Opcodes.GETSTATIC, SERVICE, "HISTORY_PATH", PATH))
                && code.stream().anyMatch(i -> field(i, Opcodes.GETSTATIC, SERVICE, "GSON", GSON))
                && code.stream().anyMatch(i -> call(i, "java/nio/file/Files", "newBufferedWriter",
                        "(Ljava/nio/file/Path;Ljava/nio/charset/Charset;[Ljava/nio/file/OpenOption;)Ljava/io/BufferedWriter;"))
                && code.stream().anyMatch(i -> call(i, "com/google/gson/Gson", "toJson",
                        "(Ljava/lang/Object;Ljava/lang/Appendable;)V"));
    }

    private static boolean variable(AbstractInsnNode node, int opcode, int slot) {
        return node instanceof VarInsnNode v && v.getOpcode() == opcode && v.var == slot;
    }

    private static boolean call(AbstractInsnNode node, String owner, String name, String descriptor) {
        return node instanceof MethodInsnNode m && m.owner.equals(owner) && m.name.equals(name)
                && m.desc.equals(descriptor);
    }

    private static boolean field(AbstractInsnNode node, int opcode, String owner, String name, String descriptor) {
        return node instanceof FieldInsnNode f && f.getOpcode() == opcode && f.owner.equals(owner)
                && f.name.equals(name) && f.desc.equals(descriptor);
    }
}
