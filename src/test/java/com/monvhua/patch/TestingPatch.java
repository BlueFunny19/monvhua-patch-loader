package com.monvhua.patch;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

public class TestingPatch implements ClassPatch {
    @Override
    public boolean apply(ClassNode target) {
        for (var method : target.methods) {
            if (method.name.equals("edit")) {
                method.access |= Opcodes.ACC_FINAL;
            }
        }
        target.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, new Result("patched").field(), "I", null, null));
        if (target.name.endsWith("Declined")) {
            return false;
        }
        if (target.name.endsWith("Failed")) {
            throw new IllegalStateException("Patch fixture failure");
        }
        return true;
    }

    private record Result(String field) {
    }
}
