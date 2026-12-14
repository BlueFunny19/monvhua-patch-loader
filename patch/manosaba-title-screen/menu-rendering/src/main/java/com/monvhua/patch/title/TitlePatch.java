package com.monvhua.patch.title;

import java.util.List;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.monvhua.patch.ClassPatch;

public final class TitlePatch implements ClassPatch {
    static final String SCREEN = "me/shiiyuko/manosaba/ui/ComposeScreen";
    static final String SPLASH = "me/shiiyuko/manosaba/splash/SplashOverlayRenderer";

    private static final Logger LOGGER = LoggerFactory.getLogger(TitlePatch.class);

    @Override
    public boolean apply(ClassNode target) {
        boolean applied = switch (target.name) {
            case SCREEN -> TitleScreenPatch.apply(target);
            case SPLASH -> patchSplash(target);
            default -> false;
        };
        if (!applied && (SCREEN.equals(target.name) || SPLASH.equals(target.name))) {
            LOGGER.atLevel(ClassPatch.detailLevel()).log("Patch title skipped {} ({})", target.name.replace('/', '.'),
                    alreadyFixed(target) ? "already fixed" : "unsupported rendering bytecode");
        }
        return applied;
    }

    static MethodNode method(ClassNode target, String name, String descriptor) {
        return target.methods.stream()
                .filter(method -> method.name.equals(name) && method.desc.equals(descriptor))
                .findFirst()
                .orElse(null);
    }

    static boolean hasField(ClassNode target, String name, String descriptor, int flags) {
        return target.fields.stream()
                .anyMatch(field -> field.name.equals(name) && field.desc.equals(descriptor)
                        && (field.access & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) == flags);
    }

    static MethodInsnNode resolveCall(MethodNode builder) {
        if (builder == null) {
            return null;
        }
        for (var instruction : builder.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(TitleBytecode.FRAMEBUFFER)
                    && call.name.equals("resolve") && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && Type.getReturnType(call.desc).getInternalName().equals(TitleBytecode.RESOLUTION)) {
                Type[] arguments = Type.getArgumentTypes(call.desc);
                if (arguments.length == 3 && arguments[0].getSort() == Type.OBJECT
                        && arguments[1].equals(Type.INT_TYPE) && arguments[2].equals(Type.INT_TYPE)) {
                    return call;
                }
            }
        }
        return null;
    }

    private static boolean alreadyFixed(ClassNode target) {
        if (SCREEN.equals(target.name)) {
            return hasField(target, "viewport", "Lme/shiiyuko/manosaba/ui/TitleViewport;", 0)
                    || hasField(target, "monvhua$titleViewport", "Lcom/monvhua/patch/title/runtime/TitleViewport;", 0);
        }
        return method(target, "buildSkiaSurface",
                "(L" + TitleBytecode.RESOLUTION + ";)Lorg/jetbrains/skia/Surface;") != null
                || TitleBytecode.call(method(target, "render", "(FF)Z"), TitleBytecode.GL_STATE, "capture",
                        "()L" + TitleBytecode.GL_STATE + ";") != null;
    }

    private static boolean patchSplash(ClassNode target) {
        MethodNode render = method(target, "render", "(FF)Z");
        MethodNode cleanup = method(target, "cleanup", "()V");
        MethodNode builder = method(target, "buildSkiaSurface", TitleBytecode.BUILD_SURFACE_DESCRIPTOR);
        MethodInsnNode resolve = resolveCall(builder);
        MethodInsnNode build = TitleBytecode.call(render, target.name, "buildSkiaSurface",
                TitleBytecode.BUILD_SURFACE_DESCRIPTOR);
        if (render == null || cleanup == null || resolve == null || build == null
                || (render.access & Opcodes.ACC_STATIC) == 0 || (cleanup.access & Opcodes.ACC_STATIC) == 0
                || TitleBytecode.call(cleanup, target.name, "closeSkiaResources", "()V") == null) {
            return false;
        }
        List<MethodInsnNode> legacyGlCalls = TitleBytecode.legacyGlCalls(render);
        if (legacyGlCalls.isEmpty()
                || render.instructions.indexOf(build) > render.instructions.indexOf(legacyGlCalls.getFirst())) {
            return false;
        }

        TitleBytecode.guardResolution(builder.instructions, resolve, Opcodes.ARETURN);
        TitleBytecode.guardResolution(render.instructions, build, Opcodes.IRETURN);
        TitleBytecode.removeLegacyGlCalls(render, legacyGlCalls);
        TitleBytecode.preserveGlState(render, Opcodes.IRETURN);
        TitleBytecode.preserveGlState(cleanup, Opcodes.RETURN);
        return true;
    }
}
