package com.monvhua.patch.title;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class TitlePatchTest {
    private static final String LEGACY_GL_STATE = "me/shiiyuko/manosaba/utils/GlStateUtils";

    @Test
    void capturesBeforeBuildingAndRestoresOnEverySplashExit() {
        ClassNode splash = splashFixture(true);
        TitlePatch patch = new TitlePatch();
        assertTrue(patch.apply(splash));

        MethodNode render = TitlePatch.method(splash, "render", "(FF)Z");
        MethodInsnNode capture = TitleBytecode.call(render, TitleBytecode.GL_STATE, "capture",
                "()L" + TitleBytecode.GL_STATE + ";");
        MethodInsnNode build = TitleBytecode.call(render, splash.name, "buildSkiaSurface",
                TitleBytecode.BUILD_SURFACE_DESCRIPTOR);
        assertNotNull(capture);
        assertTrue(render.instructions.indexOf(capture) < render.instructions.indexOf(build));
        assertEquals(2, callCount(render, TitleBytecode.GL_STATE, "restore"));
        assertEquals(0, callCount(render, LEGACY_GL_STATE, "restore"));
        assertEquals(1, render.tryCatchBlocks.size());
        assertEquals(2, callCount(TitlePatch.method(splash, "cleanup", "()V"), TitleBytecode.GL_STATE, "restore"));

        byte[] patched = write(splash);
        assertFalse(patch.apply(splash));
        assertArrayEquals(patched, write(splash));
    }

    @Test
    void leavesAnUnknownRenderingShapeUntouched() {
        ClassNode splash = splashFixture(false);
        byte[] unmodified = write(splash);
        assertFalse(new TitlePatch().apply(splash));
        assertArrayEquals(unmodified, write(splash));
    }

    private static ClassNode splashFixture(boolean legacy) {
        ClassNode target = new ClassNode();
        target.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, TitlePatch.SPLASH, null, "java/lang/Object", null);

        MethodNode builder = method(target, Opcodes.ACC_PRIVATE, "buildSkiaSurface",
                TitleBytecode.BUILD_SURFACE_DESCRIPTOR);
        builder.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, TitleBytecode.FRAMEBUFFER, "INSTANCE",
                "L" + TitleBytecode.FRAMEBUFFER + ";"));
        builder.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        builder.instructions.add(new InsnNode(Opcodes.ICONST_1));
        builder.instructions.add(new InsnNode(Opcodes.ICONST_1));
        builder.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, TitleBytecode.FRAMEBUFFER, "resolve",
                "(Lnet/minecraft/class_310;II)L" + TitleBytecode.RESOLUTION + ";", false));
        builder.instructions.add(new InsnNode(Opcodes.ARETURN));

        MethodNode render = method(target, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "render", "(FF)Z");
        render.maxLocals = 2;
        render.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        render.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, target.name, "buildSkiaSurface",
                TitleBytecode.BUILD_SURFACE_DESCRIPTOR, false));
        render.instructions.add(new InsnNode(Opcodes.POP));
        if (legacy) {
            legacyGlCall(render, "save");
            legacyGlCall(render, "restore");
            legacyGlCall(render, "restore");
        }
        render.instructions.add(new InsnNode(Opcodes.ICONST_1));
        render.instructions.add(new InsnNode(Opcodes.IRETURN));

        MethodNode cleanup = method(target, Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "cleanup", "()V");
        cleanup.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        cleanup.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, target.name, "closeSkiaResources", "()V",
                false));
        cleanup.instructions.add(new InsnNode(Opcodes.RETURN));
        method(target, Opcodes.ACC_PRIVATE, "closeSkiaResources", "()V").instructions.add(new InsnNode(Opcodes.RETURN));
        return target;
    }

    private static MethodNode method(ClassNode target, int access, String name, String descriptor) {
        MethodNode method = new MethodNode(access, name, descriptor, null, null);
        target.methods.add(method);
        return method;
    }

    private static void legacyGlCall(MethodNode method, String name) {
        method.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, LEGACY_GL_STATE, "INSTANCE",
                "L" + LEGACY_GL_STATE + ";"));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, LEGACY_GL_STATE, name, "()V", false));
    }

    private static int callCount(MethodNode method, String owner, String name) {
        int count = 0;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) {
                count++;
            }
        }
        return count;
    }

    private static byte[] write(ClassNode target) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        target.accept(writer);
        return writer.toByteArray();
    }
}
