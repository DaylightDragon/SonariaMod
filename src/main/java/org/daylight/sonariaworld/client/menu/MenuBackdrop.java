package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Slowly drifting multi-stop gradient in deep blue / cyan / violet / dusty pink, rendered as a
 * grid of vertical gradient strips (smooth, cheap and opaque) with subtle modern geometry.
 */
final class MenuBackdrop {
    private static final int DEEP = 0xFF050812;
    private static final int NAVY = 0xFF0A1D40;
    private static final int BLUE = 0xFF124E8E;
    private static final int CYAN = 0xFF2A8FB7;
    private static final int VIOLET = 0xFF54399A;
    private static final int PLUM = 0xFF74388A;
    private static final int PINK = 0xFFA95790;

    private MenuBackdrop() {
    }

    static void render(GuiGraphicsExtractor graphics) {
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        float time = (System.nanoTime() % 86_400_000_000_000L) / 1_000_000_000.0f;

        int columns = Math.clamp(width / 8, 32, 160);
        for (int i = 0; i < columns; i++) {
            float u0 = (float) i / columns;
            float u1 = (float) (i + 1) / columns;
            int x0 = Math.round(u0 * width);
            int x1 = Math.max(x0 + 1, Math.round(u1 * width));
            int top = columnColor(u0, time, 0.0f);
            int bottom = columnColor(u0, time, 1.0f);
            graphics.fillGradient(x0, 0, x1, height, top, bottom);
        }

        // Soft cool darkening so the foreground panels/text stay crisp over the animated colors.
        graphics.fillGradient(0, 0, width, height, 0x18020612, 0x59080916);

        // Subtle drifting diagonal light planes.
        float drift = (float) Math.sin(time * 0.16f) * width * 0.035f;
        drawSlantedPlane(graphics, width * 0.78f + drift, height * 0.32f, width * 0.55f, height * 1.35f,
            -0.42f, 0x143FA8D8);
        drawSlantedPlane(graphics, width * 0.20f - drift * 0.7f, height * 0.72f, width * 0.42f, height * 0.9f,
            0.34f, 0x12B36A9E);
        drawSlantedPlane(graphics, width * 0.56f, height * 0.08f + drift * 0.4f, width * 0.34f, height * 0.8f,
            -0.18f, 0x0F6A5CE0);

        // Restrained technical grid lines.
        int gridColor = 0x12CFE8FF;
        int step = Math.max(48, Math.min(width, height) / 7);
        for (int x = step; x < width; x += step) {
            graphics.verticalLine(x, 0, height, gridColor);
        }
        for (int y = step; y < height; y += step) {
            graphics.horizontalLine(0, width, y, gridColor);
        }

        // Drifting pixel confetti/specks (Bedrock event-screen feel).
        int[] palette = {0xFFFFF4DD, 0xFF9FE9FF, 0xFFFFA6D2, 0xFF9CF2B7, 0xFFD8C2FF};
        for (int i = 0; i < 56; i++) {
            float seedX = hash01(i * 37 + 11);
            float seedY = hash01(i * 53 + 29);
            float speed = 0.004f + hash01(i * 19 + 7) * 0.009f;
            float phase = hash01(i * 71 + 3) * 6.28318f;
            float u = (seedX + time * speed * 0.35f) % 1.0f;
            float v = (seedY + time * speed) % 1.0f;
            float sway = (float) Math.sin(time * 0.35f + phase) * 10.0f;
            int px = Math.round(u * width + sway);
            int py = Math.round(v * height);
            int size = 2 + (i % 4 == 0 ? 3 : (i % 3 == 0 ? 2 : 0));
            float twinkle = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(time * 1.1f + phase * 2.3f));
            int alpha = Math.round((0x30 + hash01(i * 13 + 5) * 0x70) * twinkle);
            int color = MenuTheme.withAlpha(palette[i % palette.length], alpha);
            graphics.fill(px, py, px + size, py + size, color);
            if (i % 11 == 0) {
                graphics.fill(px - 2, py + 1, px + size + 2, py + 2, color);
            }
        }
    }

    private static float hash01(int value) {
        int x = value * 1103515245 + 12345;
        x ^= x >>> 15;
        x *= 0x85EBCA77;
        x ^= x >>> 13;
        return (x & 0x7FFFFFFF) / (float) Integer.MAX_VALUE;
    }

    private static void drawSlantedPlane(GuiGraphicsExtractor graphics,
                                         float centerX, float centerY,
                                         float width, float height,
                                         float angleRadians, int color) {
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(centerX, centerY);
            graphics.pose().rotate(angleRadians);
            int halfW = Math.round(width * 0.5f);
            int halfH = Math.round(height * 0.5f);
            graphics.fill(-halfW, -halfH, halfW, halfH, color);
            graphics.fill(-halfW + 2, -halfH, -halfW + 3, halfH, MenuTheme.withAlpha(0xFFB6DDF2, 0x18));
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private static int columnColor(float u, float time, float vertical) {
        float flowA = 0.5f + 0.5f * (float) Math.sin(u * 3.1f + time * 0.085f + vertical * 1.1f
            + 0.55f * (float) Math.sin(time * 0.041f + u * 2.3f));
        float flowB = 0.5f + 0.5f * (float) Math.sin(u * 5.3f - time * 0.067f + 1.7f + vertical * 2.1f
            + 0.45f * (float) Math.sin(time * 0.033f - u * 4.1f));
        float flowC = 0.5f + 0.5f * (float) Math.sin(u * 1.9f + time * 0.052f + 4.2f - vertical * 1.4f);

        int color = DEEP;
        color = MenuTheme.lerpColor(color, NAVY, 0.85f);
        color = MenuTheme.lerpColor(color, BLUE, smooth(flowA) * (vertical < 0.5f ? 0.50f : 0.62f));
        color = MenuTheme.lerpColor(color, CYAN, smooth(flowB) * 0.34f * vertical);
        color = MenuTheme.lerpColor(color, VIOLET, smooth(flowC) * (vertical < 0.5f ? 0.64f : 0.42f));
        color = MenuTheme.lerpColor(color, PLUM, smooth(flowA * flowC * 1.7f) * 0.32f);
        color = MenuTheme.lerpColor(color, PINK, smooth(flowB * flowC * 1.8f) * 0.24f * vertical);

        // A slow bright ribbon moving across the composition.
        float ribbon = 0.5f + 0.5f * (float) Math.sin(u * 6.1f + vertical * 2.6f - time * 0.145f);
        float ribbonWeight = smoothstep(0.68f, 0.96f, ribbon) * 0.20f;
        color = MenuTheme.lerpColor(color, vertical < 0.45f ? 0xFF69C1E4 : 0xFFC978AA, ribbonWeight);
        return color;
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float t = Math.clamp((value - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }
}
