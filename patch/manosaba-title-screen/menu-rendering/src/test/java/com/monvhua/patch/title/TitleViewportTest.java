package com.monvhua.patch.title;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

import com.monvhua.patch.title.runtime.TitleViewport;

class TitleViewportTest {
    @Test
    void mapsGuiToTheSameCoordinatesUsedByRendering() {
        checkViewport(1920, 1080, 1920, 1080);
        checkViewport(3840, 2160, 1920, 1080);
        checkViewport(1024, 720, 1920, 1350);
        checkViewport(2560, 1600, 1920, 1200);
        checkViewport(2560, 1080, 2560, 1080);
        checkViewport(1280, 1024, 1920, 1536);
        checkViewport(500, 333, 1920, 1279);
        checkViewport(1001, 503, 2150, 1080);
    }

    @Test
    void rejectsInputWithoutAValidRenderedViewportAndReusesStableLayout() {
        TitleViewport viewport = TitleViewport.atSize(null, 1001, 503);
        assertSame(viewport, TitleViewport.atSize(viewport, 1001, 503));
        assertEquals(TitleViewport.POINTER_UNAVAILABLE, TitleViewport.pointer(null, 12, 34, 334, 168));
        assertEquals(TitleViewport.POINTER_UNAVAILABLE, TitleViewport.pointer(viewport, 12, 34, 0, 168));
        assertEquals(TitleViewport.POINTER_UNAVAILABLE, TitleViewport.pointer(viewport, 12, 34, 334, 0));
    }

    private static void checkViewport(int width, int height, int designWidth, int designHeight) {
        TitleViewport viewport = TitleViewport.atSize(null, width, height);
        assertEquals(designWidth, viewport.designWidth());
        assertEquals(designHeight, viewport.designHeight());
        for (int guiScale = 1; guiScale <= 4; guiScale++) {
            int guiWidth = Math.ceilDiv(width, guiScale);
            int guiHeight = Math.ceilDiv(height, guiScale);
            checkPoint(viewport, 24, designHeight - 24, guiWidth, guiHeight);
            checkPoint(viewport, designWidth / 2.0f, designHeight / 2.0f, guiWidth, guiHeight);
            checkPoint(viewport, designWidth - 24, 24, guiWidth, guiHeight);
        }
    }

    private static void checkPoint(TitleViewport viewport, float x, float y, int guiWidth, int guiHeight) {
        double guiX = (x * (double) viewport.scale() + viewport.offsetX()) * guiWidth / viewport.width();
        double guiY = (y * (double) viewport.scale() + viewport.offsetY()) * guiHeight / viewport.height();
        long packed = TitleViewport.pointer(viewport, guiX, guiY, guiWidth, guiHeight);
        assertEquals(x, Float.intBitsToFloat((int) (packed >>> Integer.SIZE)), 0.001f);
        assertEquals(y, Float.intBitsToFloat((int) packed), 0.001f);
    }
}
