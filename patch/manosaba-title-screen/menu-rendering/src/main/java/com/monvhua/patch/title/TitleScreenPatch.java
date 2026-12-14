package com.monvhua.patch.title;

import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import com.monvhua.patch.title.runtime.TitleViewport;

final class TitleScreenPatch {
    private static final String VIEWPORT = "com/monvhua/patch/title/runtime/TitleViewport";
    private static final String VIEWPORT_DESCRIPTOR = "L" + VIEWPORT + ";";
    private static final String VIEWPORT_FIELD = "monvhua$titleViewport";
    private static final String SCENE = "androidx/compose/ui/scene/ComposeScene";
    private static final String SCENE_DESCRIPTOR = "L" + SCENE + ";";
    private static final String INT_SIZE = "androidx/compose/ui/unit/IntSize";
    private static final String LAYOUT = "calculateScaleParams";
    private static final String POINTER = "toDesignCoord-dBAh8RU";
    private static final String POINTER_DESCRIPTOR = "(DD)J";
    private static final String CLOSE_SKIA = "closeSkiaResources";

    private TitleScreenPatch() {
    }

    static boolean apply(ClassNode target) {
        ScreenNames names = ScreenNames.from(target.superName);
        return names != null && patch(target, names);
    }

    private static boolean patch(ClassNode target, ScreenNames names) {
        String owner = target.name;
        MethodNode render = TitlePatch.method(target, names.render(), names.renderDescriptor());
        MethodNode layout = TitlePatch.method(target, LAYOUT, "(II)V");
        MethodNode pointer = TitlePatch.method(target, POINTER, POINTER_DESCRIPTOR);
        MethodNode resize = TitlePatch.method(target, names.resize(), names.resizeDescriptor());
        MethodNode close = TitlePatch.method(target, names.close(), "()V");
        MethodNode builder = TitlePatch.method(target, "buildSkiaSurface", TitleBytecode.BUILD_SURFACE_DESCRIPTOR);
        MethodNode mouse = TitlePatch.method(target, "sendMouseEvent-JgTKd1Q",
                "(DDIIILandroidx/compose/ui/geometry/Offset;)V");
        MethodNode scroll = TitlePatch.method(target, names.scroll(), "(DDDD)Z");
        MethodNode initScene = TitlePatch.method(target, "initCompose", "()V");
        MethodInsnNode resolve = TitlePatch.resolveCall(builder);
        MethodInsnNode build = TitleBytecode.call(render, owner, "buildSkiaSurface",
                TitleBytecode.BUILD_SURFACE_DESCRIPTOR);
        MethodInsnNode mousePointer = TitleBytecode.call(mouse, owner, POINTER, POINTER_DESCRIPTOR);
        MethodInsnNode scrollPointer = TitleBytecode.call(scroll, owner, POINTER, POINTER_DESCRIPTOR);
        AbstractInsnNode scrollFallback = scrollFallback(target, names, scroll);
        if (resolve == null || build == null || mousePointer == null || scrollPointer == null || scrollFallback == null
                || !legacyScreen(target, names, render, layout, pointer, resize, close, initScene)) {
            return false;
        }
        List<MethodInsnNode> legacyGlCalls = TitleBytecode.legacyGlCalls(render);
        if (legacyGlCalls.isEmpty()
                || render.instructions.indexOf(build) > render.instructions.indexOf(legacyGlCalls.getFirst())) {
            return false;
        }

        target.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, VIEWPORT_FIELD,
                VIEWPORT_DESCRIPTOR, null, null));
        replaceLayout(owner, layout);
        replacePointer(owner, names, pointer);
        guardPointer(mouse, mousePointer, null);
        LabelNode fallback = new LabelNode();
        scroll.instructions.insertBefore(scrollFallback, fallback);
        guardPointer(scroll, scrollPointer, fallback);
        replaceResize(target, names, resize);
        replaceClose(target, names, close);
        addRemoved(target, names);

        TitleBytecode.guardResolution(builder.instructions, resolve, Opcodes.ARETURN);
        TitleBytecode.guardResolution(render.instructions, build, Opcodes.RETURN);
        TitleBytecode.removeLegacyGlCalls(render, legacyGlCalls);
        TitleBytecode.preserveGlState(render, Opcodes.RETURN);
        guardWindow(render, owner, names);
        return true;
    }

    private static boolean legacyScreen(ClassNode target, ScreenNames names, MethodNode render, MethodNode layout,
            MethodNode pointer, MethodNode resize, MethodNode close, MethodNode initScene) {
        return TitlePatch.method(target, names.removed(), "()V") == null
                && TitlePatch.method(target, "getWindow", "()L" + names.window() + ";") != null
                && TitlePatch.method(target, CLOSE_SKIA, "()V") != null
                && !TitlePatch.hasField(target, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR, 0)
                && TitlePatch.hasField(target, "renderScale", "F", 0)
                && TitlePatch.hasField(target, "renderOffsetX", "F", 0)
                && TitlePatch.hasField(target, "renderOffsetY", "F", 0)
                && TitlePatch.hasField(target, "composeScene", SCENE_DESCRIPTOR, 0)
                && TitlePatch.hasField(target, "skiaContext", TitleBytecode.SKIA_CONTEXT, 0)
                && TitleBytecode.call(render, target.name, LAYOUT, "(II)V") != null
                && TitleBytecode.call(layout, "java/lang/Math", "max", "(FF)F") != null
                && TitleBytecode.call(pointer, names.window(), names.scaleFactor(), "()I") != null
                && TitleBytecode.call(resize, "org/jetbrains/skia/Surface", "close", "()V") != null
                && TitleBytecode.call(resize, "org/jetbrains/skia/BackendRenderTarget", "close", "()V") != null
                && TitleBytecode.call(resize, target.superName, names.resize(), names.resizeDescriptor()) != null
                && TitleBytecode.call(close, target.name, CLOSE_SKIA, "()V") != null
                && TitleBytecode.call(close, SCENE, "close", "()V") != null
                && TitleBytecode.call(close, target.superName, names.close(), "()V") != null
                && TitleBytecode.call(initScene, SCENE, "setSize-fhxjrPA", "(L" + INT_SIZE + ";)V") != null;
    }

    private static AbstractInsnNode scrollFallback(ClassNode target, ScreenNames names, MethodNode scroll) {
        MethodInsnNode superScroll = TitleBytecode.call(scroll, target.superName, names.scroll(), "(DDDD)Z");
        if (superScroll == null || superScroll.getOpcode() != Opcodes.INVOKESPECIAL) {
            return null;
        }
        AbstractInsnNode instruction = superScroll;
        for (int local : new int[] { 7, 5, 3, 1, 0 }) {
            instruction = TitleBytecode.previousOpcode(instruction);
            int opcode = local == 0 ? Opcodes.ALOAD : Opcodes.DLOAD;
            if (!(instruction instanceof VarInsnNode load) || load.getOpcode() != opcode || load.var != local) {
                return null;
            }
        }
        return instruction;
    }

    private static void replaceLayout(String owner, MethodNode layout) {
        InsnList body = new InsnList();
        LabelNode unchanged = new LabelNode();
        loadViewport(body, owner);
        body.add(new VarInsnNode(Opcodes.ILOAD, 1));
        body.add(new VarInsnNode(Opcodes.ILOAD, 2));
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, VIEWPORT, "atSize",
                "(" + VIEWPORT_DESCRIPTOR + "II)" + VIEWPORT_DESCRIPTOR, false));
        body.add(new VarInsnNode(Opcodes.ASTORE, 3));
        body.add(new VarInsnNode(Opcodes.ALOAD, 3));
        loadViewport(body, owner);
        body.add(new JumpInsnNode(Opcodes.IF_ACMPEQ, unchanged));

        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new VarInsnNode(Opcodes.ALOAD, 3));
        body.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR));
        storeLayoutFloat(body, owner, "renderScale", "scale");
        storeLayoutFloat(body, owner, "renderOffsetX", "offsetX");
        storeLayoutFloat(body, owner, "renderOffsetY", "offsetY");
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, owner, "composeScene", SCENE_DESCRIPTOR));
        for (String dimension : List.of("designWidth", "designHeight")) {
            body.add(new VarInsnNode(Opcodes.ALOAD, 3));
            body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, VIEWPORT, dimension, "()I", false));
        }
        // The legacy Compose ABI boxes the inline IntSize when assigning the nullable scene size.
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, INT_SIZE + "Kt", "IntSize", "(II)J", false));
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, INT_SIZE, "box-impl", "(J)L" + INT_SIZE + ";", false));
        body.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, SCENE, "setSize-fhxjrPA", "(L" + INT_SIZE + ";)V", true));
        body.add(unchanged);
        body.add(new InsnNode(Opcodes.RETURN));
        replaceBody(layout, body, 4);
    }

    private static void storeLayoutFloat(InsnList body, String owner, String field, String getter) {
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new VarInsnNode(Opcodes.ALOAD, 3));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, VIEWPORT, getter, "()F", false));
        body.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, field, "F"));
    }

    private static void replacePointer(String owner, ScreenNames names, MethodNode pointer) {
        InsnList body = new InsnList();
        loadViewport(body, owner);
        body.add(new VarInsnNode(Opcodes.DLOAD, 1));
        body.add(new VarInsnNode(Opcodes.DLOAD, 3));
        windowDimension(body, owner, names, names.scaledWidth());
        windowDimension(body, owner, names, names.scaledHeight());
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, VIEWPORT, "pointer",
                "(" + VIEWPORT_DESCRIPTOR + "DDII)J", false));
        body.add(new InsnNode(Opcodes.LRETURN));
        replaceBody(pointer, body, 5);
    }

    private static void guardPointer(MethodNode method, MethodInsnNode pointer, LabelNode fallback) {
        LabelNode valid = new LabelNode();
        InsnList guard = new InsnList();
        guard.add(new InsnNode(Opcodes.DUP2));
        guard.add(new LdcInsnNode(TitleViewport.POINTER_UNAVAILABLE));
        guard.add(new InsnNode(Opcodes.LCMP));
        guard.add(new JumpInsnNode(Opcodes.IFNE, valid));
        guard.add(new InsnNode(Opcodes.POP2));
        guard.add(fallback == null ? new InsnNode(Opcodes.RETURN) : new JumpInsnNode(Opcodes.GOTO, fallback));
        guard.add(valid);
        method.instructions.insert(pointer, guard);
    }

    private static void replaceResize(ClassNode target, ScreenNames names, MethodNode resize) {
        InsnList body = new InsnList();
        // Wait for the next resolved framebuffer before accepting pointer input or rebuilding Skia.
        clearField(body, target.name, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR);
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        body.add(new VarInsnNode(Opcodes.ILOAD, 2));
        body.add(new VarInsnNode(Opcodes.ILOAD, 3));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, target.superName, names.resize(),
                names.resizeDescriptor(), false));
        body.add(new InsnNode(Opcodes.RETURN));
        replaceBody(resize, body, 4);
    }

    private static void replaceClose(ClassNode target, ScreenNames names, MethodNode close) {
        InsnList body = new InsnList();
        LabelNode noScene = new LabelNode();
        LabelNode done = new LabelNode();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, target.name, "composeScene", SCENE_DESCRIPTOR));
        clearField(body, target.name, "composeScene", SCENE_DESCRIPTOR);
        clearField(body, target.name, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR);
        body.add(new InsnNode(Opcodes.DUP));
        body.add(new JumpInsnNode(Opcodes.IFNULL, noScene));
        body.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, SCENE, "close", "()V", true));
        body.add(new JumpInsnNode(Opcodes.GOTO, done));
        body.add(noScene);
        body.add(new InsnNode(Opcodes.POP));
        body.add(done);
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, target.superName, names.close(), "()V", false));
        body.add(new InsnNode(Opcodes.RETURN));
        replaceBody(close, body, 1);
    }

    private static void addRemoved(ClassNode target, ScreenNames names) {
        MethodNode removed = new MethodNode(Opcodes.ACC_PUBLIC, names.removed(), "()V", null, null);
        removed.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        removed.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, target.name, CLOSE_SKIA, "()V", false));
        removed.instructions.add(new InsnNode(Opcodes.RETURN));
        removed.maxLocals = 1;
        TitleBytecode.preserveGlState(removed, Opcodes.RETURN);

        LabelNode delegate = new LabelNode();
        InsnList guard = new InsnList();
        clearField(guard, target.name, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR);
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new FieldInsnNode(Opcodes.GETFIELD, target.name, "skiaContext", TitleBytecode.SKIA_CONTEXT));
        guard.add(new JumpInsnNode(Opcodes.IFNULL, delegate));
        removed.instructions.insert(guard);
        // Delegate after restoring GL, including when this screen never rendered.
        for (AbstractInsnNode instruction : removed.instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.RETURN) {
                removed.instructions.set(instruction, new JumpInsnNode(Opcodes.GOTO, delegate));
            }
        }
        removed.instructions.add(delegate);
        removed.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        removed.instructions
                .add(new MethodInsnNode(Opcodes.INVOKESPECIAL, target.superName, names.removed(), "()V", false));
        removed.instructions.add(new InsnNode(Opcodes.RETURN));
        target.methods.add(removed);
    }

    private static void guardWindow(MethodNode render, String owner, ScreenNames names) {
        LabelNode invalid = new LabelNode();
        LabelNode valid = new LabelNode();
        InsnList guard = new InsnList();
        windowDimension(guard, owner, names, names.framebufferWidth());
        guard.add(new JumpInsnNode(Opcodes.IFLE, invalid));
        windowDimension(guard, owner, names, names.framebufferHeight());
        guard.add(new JumpInsnNode(Opcodes.IFGT, valid));
        guard.add(invalid);
        clearField(guard, owner, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR);
        guard.add(new InsnNode(Opcodes.RETURN));
        guard.add(valid);
        render.instructions.insert(guard);
    }

    private static void windowDimension(InsnList body, String owner, ScreenNames names, String getter) {
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, owner, "getWindow", "()L" + names.window() + ";", false));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, names.window(), getter, "()I", false));
    }

    private static void loadViewport(InsnList body, String owner) {
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, owner, VIEWPORT_FIELD, VIEWPORT_DESCRIPTOR));
    }

    private static void clearField(InsnList body, String owner, String name, String descriptor) {
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new InsnNode(Opcodes.ACONST_NULL));
        body.add(new FieldInsnNode(Opcodes.PUTFIELD, owner, name, descriptor));
    }

    private static void replaceBody(MethodNode method, InsnList instructions, int locals) {
        method.instructions = instructions;
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        method.maxLocals = locals;
    }

    private record ScreenNames(String render, String renderDescriptor, String resize, String resizeDescriptor,
            String close, String removed, String scroll, String window, String framebufferWidth,
            String framebufferHeight,
            String scaledWidth, String scaledHeight, String scaleFactor) {
        static ScreenNames from(String superName) {
            return switch (superName) {
                case "net/minecraft/class_437" -> new ScreenNames("method_25394", "(Lnet/minecraft/class_332;IIF)V",
                        "method_25410", "(Lnet/minecraft/class_310;II)V", "method_25419", "method_25432",
                        "method_25401",
                        "net/minecraft/class_1041", "method_4489", "method_4506", "method_4486", "method_4502",
                        "method_4495");
                case "net/minecraft/client/gui/screen/Screen" -> new ScreenNames("render",
                        "(Lnet/minecraft/client/gui/DrawContext;IIF)V", "resize",
                        "(Lnet/minecraft/client/MinecraftClient;II)V", "close", "removed", "mouseScrolled",
                        "net/minecraft/client/util/Window", "getFramebufferWidth", "getFramebufferHeight",
                        "getScaledWidth", "getScaledHeight", "getScaleFactor");
                default -> null;
            };
        }
    }
}
