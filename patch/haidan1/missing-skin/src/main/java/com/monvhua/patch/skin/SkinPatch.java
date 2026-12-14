package com.monvhua.patch.skin;

import java.util.Arrays;
import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.monvhua.patch.ClassPatch;

public final class SkinPatch implements ClassPatch {

    private static final Logger LOGGER = LoggerFactory.getLogger(SkinPatch.class);
    private static final String PLAYER_LIST_ENTRY = "net/minecraft/class_640";
    private static final String SKIN_MIXIN = "com.example.client.mixin.PlayerListEntryMixin";
    private static final String MIXIN_MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String SKIN_MANAGER = "com/example/skin/SkinManager";
    private static final String LOAD_SKIN = "(Ljava/lang/String;L" + SKIN_MANAGER + ";)Lnet/minecraft/class_2960;";
    private static final String LOGGER_OWNER = "org/slf4j/Logger";
    private static final String WARNINGS = "com/monvhua/patch/skin/runtime/SkinWarnings";
    private static final String WARN_MISSING = "(Lorg/slf4j/Logger;Ljava/lang/String;Ljava/lang/String;)V";
    private static final String MARK_LOADED = "(Ljava/lang/String;)V";
    private static final int FILE_NAME_SLOT = 1;

    @Override
    public boolean apply(ClassNode target) {
        if (!PLAYER_LIST_ENTRY.equals(target.name)) {
            return skip(target, "unexpected target class");
        }

        var loaders = target.methods.stream().filter(SkinPatch::isSkinLoader).toList();
        if (loaders.size() != 1) {
            return skip(target, "expected one haidan1 skin loader");
        }

        var loader = loaders.getFirst();
        var instructions = Arrays.stream(loader.instructions.toArray())
                .filter(instruction -> instruction.getOpcode() >= 0)
                .toList();
        if (instructions.stream().anyMatch(instruction -> isCall(instruction, Opcodes.INVOKESTATIC, WARNINGS,
                "warnMissing", WARN_MISSING))
                && instructions.stream().anyMatch(instruction -> isCall(instruction, Opcodes.INVOKESTATIC, WARNINGS,
                        "markLoaded", MARK_LOADED))) {
            return skip(target, "already applied");
        }

        var missingMessage = findUniqueMessage(instructions, "Skin data not found for: {}");
        var loadedMessage = findUniqueMessage(instructions, "Loaded skin texture: {} -> {}");
        var fallbackReturn = missingMessage + 4;
        var textureRegistration = loadedMessage - 7;
        if (missingMessage < 6 || textureRegistration <= fallbackReturn
                || loadedMessage + 3 >= instructions.size()
                || !matchesMissingBranch(instructions, missingMessage)
                || !matchesTextureStore(instructions, loadedMessage)) {
            return skip(target, "skin loader instructions did not match");
        }

        // Leave the read and fallback in place so a file can be loaded on the next attempt.
        loader.instructions.set(instructions.get(missingMessage + 2),
                new MethodInsnNode(Opcodes.INVOKESTATIC, WARNINGS, "warnMissing", WARN_MISSING, false));

        // Clear the warning only after the texture has been registered and stored in the cache.
        var resetWarning = new InsnList();
        resetWarning.add(new VarInsnNode(Opcodes.ALOAD, FILE_NAME_SLOT));
        resetWarning.add(new MethodInsnNode(Opcodes.INVOKESTATIC, WARNINGS, "markLoaded", MARK_LOADED, false));
        loader.instructions.insert(instructions.get(loadedMessage - 2), resetWarning);
        return true;
    }

    private static boolean skip(ClassNode target, String reason) {
        LOGGER.atLevel(ClassPatch.detailLevel()).log("Patch skin skipped for {} ({})", target.name, reason);
        return false;
    }

    private static boolean isSkinLoader(MethodNode method) {
        // Mixin can rename the method when it merges it into the target class.
        if (!LOAD_SKIN.equals(method.desc) || (method.access & Opcodes.ACC_STATIC) != 0
                || method.visibleAnnotations == null) {
            return false;
        }

        for (var annotation : method.visibleAnnotations) {
            if (MIXIN_MERGED.equals(annotation.desc) && annotation.values != null) {
                for (var index = 0; index + 1 < annotation.values.size(); index += 2) {
                    if ("mixin".equals(annotation.values.get(index))
                            && SKIN_MIXIN.equals(annotation.values.get(index + 1))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int findUniqueMessage(List<AbstractInsnNode> instructions, String message) {
        var match = -1;
        for (var index = 0; index < instructions.size(); index++) {
            if (instructions.get(index) instanceof LdcInsnNode constant && message.equals(constant.cst)) {
                if (match != -1) {
                    return -1;
                }
                match = index;
            }
        }
        return match;
    }

    private static boolean matchesMissingBranch(List<AbstractInsnNode> instructions, int message) {
        return isVariable(instructions.get(message - 6), Opcodes.ALOAD, FILE_NAME_SLOT)
                && isCall(instructions.get(message - 5), Opcodes.INVOKEVIRTUAL, SKIN_MANAGER, "readSkinFile",
                        "(Ljava/lang/String;)[B")
                && instructions.get(message - 4) instanceof VarInsnNode skinData
                && skinData.getOpcode() == Opcodes.ASTORE
                && isVariable(instructions.get(message - 3), Opcodes.ALOAD, skinData.var)
                && instructions.get(message - 2) instanceof JumpInsnNode present
                && present.getOpcode() == Opcodes.IFNONNULL
                && nextOpcode(present.label) == instructions.get(message + 5)
                && isSkinLogger(instructions.get(message - 1))
                && isVariable(instructions.get(message + 1), Opcodes.ALOAD, FILE_NAME_SLOT)
                && isCall(instructions.get(message + 2), Opcodes.INVOKEINTERFACE, LOGGER_OWNER, "warn",
                        "(Ljava/lang/String;Ljava/lang/Object;)V")
                && instructions.get(message + 3).getOpcode() == Opcodes.ACONST_NULL
                && instructions.get(message + 4).getOpcode() == Opcodes.ARETURN;
    }

    private static boolean matchesTextureStore(List<AbstractInsnNode> instructions, int message) {
        return isCall(instructions.get(message - 7), Opcodes.INVOKEVIRTUAL, "net/minecraft/class_1060", "method_4616",
                "(Lnet/minecraft/class_2960;Lnet/minecraft/class_1044;)V")
                && instructions.get(message - 6) instanceof FieldInsnNode cache
                && cache.getOpcode() == Opcodes.GETSTATIC && PLAYER_LIST_ENTRY.equals(cache.owner)
                && "Ljava/util/Map;".equals(cache.desc)
                && isVariable(instructions.get(message - 5), Opcodes.ALOAD, FILE_NAME_SLOT)
                && isCall(instructions.get(message - 3), Opcodes.INVOKEINTERFACE, "java/util/Map", "put",
                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")
                && instructions.get(message - 2).getOpcode() == Opcodes.POP
                && isCall(instructions.get(message + 3), Opcodes.INVOKEINTERFACE, LOGGER_OWNER, "info",
                        "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V");
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode instruction) {
        while (instruction != null && instruction.getOpcode() < 0) {
            instruction = instruction.getNext();
        }
        return instruction;
    }

    private static boolean isSkinLogger(AbstractInsnNode instruction) {
        return instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC
                && "com/example/Haidan1".equals(field.owner) && "LOGGER".equals(field.name)
                && "Lorg/slf4j/Logger;".equals(field.desc);
    }

    private static boolean isVariable(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == opcode && variable.var == slot;
    }

    private static boolean isCall(AbstractInsnNode instruction, int opcode, String owner, String name,
            String descriptor) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == opcode && owner.equals(call.owner)
                && name.equals(call.name) && descriptor.equals(call.desc);
    }
}
