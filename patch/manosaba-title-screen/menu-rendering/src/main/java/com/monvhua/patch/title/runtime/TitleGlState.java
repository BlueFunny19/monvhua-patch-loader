package com.monvhua.patch.title.runtime;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;

public final class TitleGlState {
    private static final int[] UNPACK_PARAMETERS = {
            GL11C.GL_UNPACK_SWAP_BYTES, GL11C.GL_UNPACK_LSB_FIRST, GL11C.GL_UNPACK_ROW_LENGTH,
            GL11C.GL_UNPACK_SKIP_ROWS, GL11C.GL_UNPACK_SKIP_PIXELS, GL11C.GL_UNPACK_ALIGNMENT
    };

    private final boolean blendEnabled = GL11C.glIsEnabled(GL11C.GL_BLEND);
    private final int blendSrcRgb = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_RGB);
    private final int blendDstRgb = GL11C.glGetInteger(GL14C.GL_BLEND_DST_RGB);
    private final int blendSrcAlpha = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_ALPHA);
    private final int blendDstAlpha = GL11C.glGetInteger(GL14C.GL_BLEND_DST_ALPHA);
    private final int blendEquationRgb = GL11C.glGetInteger(GL20C.GL_BLEND_EQUATION_RGB);
    private final int blendEquationAlpha = GL11C.glGetInteger(GL20C.GL_BLEND_EQUATION_ALPHA);
    private final int drawFramebuffer = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFramebuffer = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
    private final boolean depthTestEnabled = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
    private final boolean depthMask = GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
    private final int depthFunction = GL11C.glGetInteger(GL11C.GL_DEPTH_FUNC);
    private final boolean cullEnabled = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
    private final int cullFace = GL11C.glGetInteger(GL11C.GL_CULL_FACE_MODE);
    private final int activeTexture = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
    private final int program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
    private final int vertexArray = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
    private final int unpackBuffer = GL11C.glGetInteger(GL21C.GL_PIXEL_UNPACK_BUFFER_BINDING);
    private final boolean scissorEnabled = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
    private final int[] viewport;
    private final int[] scissor;
    private final int[] textures;
    private final int[] samplers;
    private final int[] pixelUnpack = new int[UNPACK_PARAMETERS.length];
    private final boolean red;
    private final boolean green;
    private final boolean blue;
    private final boolean alpha;

    public static TitleGlState capture() {
        return new TitleGlState();
    }

    private TitleGlState() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            viewport = readRectangle(stack, GL11C.GL_VIEWPORT);
            scissor = readRectangle(stack, GL11C.GL_SCISSOR_BOX);
            ByteBuffer mask = stack.malloc(4);
            GL11C.glGetBooleanv(GL11C.GL_COLOR_WRITEMASK, mask);
            red = mask.get(0) != 0;
            green = mask.get(1) != 0;
            blue = mask.get(2) != 0;
            alpha = mask.get(3) != 0;
        }

        int textureUnits = GL11C.glGetInteger(GL20C.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS);
        textures = new int[textureUnits];
        samplers = new int[textureUnits];
        try {
            for (int i = 0; i < textureUnits; i++) {
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + i);
                textures[i] = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
                samplers[i] = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            }
        } finally {
            GL13C.glActiveTexture(activeTexture);
        }
        for (int i = 0; i < UNPACK_PARAMETERS.length; i++) {
            pixelUnpack[i] = GL11C.glGetInteger(UNPACK_PARAMETERS[i]);
        }
    }

    public void restore() {
        setEnabled(GL11C.GL_BLEND, blendEnabled);
        GL14C.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
        GL20C.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, readFramebuffer);
        GL11C.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        setEnabled(GL11C.GL_DEPTH_TEST, depthTestEnabled);
        GL11C.glDepthMask(depthMask);
        GL11C.glDepthFunc(depthFunction);
        setEnabled(GL11C.GL_CULL_FACE, cullEnabled);
        GL11C.glCullFace(cullFace);

        for (int i = 0; i < textures.length; i++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + i);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, textures[i]);
            GL33C.glBindSampler(i, samplers[i]);
        }
        GL13C.glActiveTexture(activeTexture);

        GL20C.glUseProgram(program);
        GL30C.glBindVertexArray(vertexArray);
        GL11C.glColorMask(red, green, blue, alpha);
        for (int i = 0; i < UNPACK_PARAMETERS.length; i++) {
            GL11C.glPixelStorei(UNPACK_PARAMETERS[i], pixelUnpack[i]);
        }
        GL21C.glBindBuffer(GL21C.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        setEnabled(GL11C.GL_SCISSOR_TEST, scissorEnabled);
        GL11C.glScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
    }

    private static int[] readRectangle(MemoryStack stack, int parameter) {
        IntBuffer values = stack.mallocInt(4);
        GL11C.glGetIntegerv(parameter, values);
        return new int[] { values.get(0), values.get(1), values.get(2), values.get(3) };
    }

    private static void setEnabled(int capability, boolean enabled) {
        if (enabled) {
            GL11C.glEnable(capability);
        } else {
            GL11C.glDisable(capability);
        }
    }
}
