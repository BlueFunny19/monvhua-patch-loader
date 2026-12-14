package com.monvhua.patch.title.runtime;

public record TitleViewport(int width, int height, int designWidth, int designHeight, float scale) {

    public static final long POINTER_UNAVAILABLE = 0x7fc000007fc00000L;
    private static final int REFERENCE_WIDTH = 1920;
    private static final int REFERENCE_HEIGHT = 1080;

    public static TitleViewport atSize(TitleViewport previous, int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Framebuffer dimensions must be positive");
        }
        if (previous != null && previous.width == width && previous.height == height) {
            return previous;
        }

        long widthAtReferenceHeight = (long) width * REFERENCE_HEIGHT;
        long heightAtReferenceWidth = (long) height * REFERENCE_WIDTH;
        // Round the expanded axis up so the scene covers every framebuffer pixel.
        if (widthAtReferenceHeight <= heightAtReferenceWidth) {
            return new TitleViewport(width, height, REFERENCE_WIDTH,
                    Math.toIntExact(Math.ceilDiv(heightAtReferenceWidth, width)), (float) width / REFERENCE_WIDTH);
        }
        return new TitleViewport(width, height, Math.toIntExact(Math.ceilDiv(widthAtReferenceHeight, height)),
                REFERENCE_HEIGHT, (float) height / REFERENCE_HEIGHT);
    }

    public float offsetX() {
        return offset(width, designWidth);
    }

    public float offsetY() {
        return offset(height, designHeight);
    }

    public static long pointer(TitleViewport viewport, double guiX, double guiY, int guiWidth, int guiHeight) {
        if (viewport == null || guiWidth <= 0 || guiHeight <= 0) {
            return POINTER_UNAVAILABLE;
        }
        float x = (float) ((guiX * viewport.width / guiWidth - viewport.offsetX()) / viewport.scale);
        float y = (float) ((guiY * viewport.height / guiHeight - viewport.offsetY()) / viewport.scale);
        // Compose Offset represents two raw float components in a single JVM long.
        return (long) Float.floatToRawIntBits(x) << Integer.SIZE | Integer.toUnsignedLong(Float.floatToRawIntBits(y));
    }

    private float offset(int framebufferSize, int designSize) {
        return (float) ((framebufferSize - designSize * (double) scale) / 2);
    }
}
