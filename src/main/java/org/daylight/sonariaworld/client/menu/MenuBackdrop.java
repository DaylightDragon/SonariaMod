package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Smooth two-color diagonal gradient whose color pair slowly drifts between a blue/cyan and
 * violet/pink palette, with sparse drifting light streaks and pixel sparkles. No visible grid,
 * anchors, bands or blobs; the gradient is always a simple continuous blend of two colors.
 */
final class MenuBackdrop {
    // Two slowly cycling two-color pairs:
    // pair A: royal blue -> cyan; pair B: violet -> dusty pink.
    private static final int BLUE = 0xFF3858D6;
    private static final int CYAN = 0xFF2DA0D2;
    private static final int VIOLET = 0xFF7A4AC8;
    private static final int PINK = 0xFFB55F9F;

    private MenuBackdrop() {
    }

    static void render(GuiGraphicsExtractor graphics) {
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        float time = (System.nanoTime() % 86_400_000_000_000L) / 1_000_000_000.0f;

        // Slow continuous palette drift (periods ~35s and ~55s), no abrupt spatial anchors.
        float driftA = 0.5f + 0.5f * (float) Math.sin(time * 0.18f);
        float driftB = 0.5f + 0.5f * (float) Math.sin(time * 0.115f + 1.75f);
        int colorA = MenuTheme.lerpColor(BLUE, VIOLET, smooth(driftA));
        int colorB = MenuTheme.lerpColor(CYAN, PINK, smooth(driftB));

        // Smooth diagonal two-color gradient: color = mix(colorA, colorB, u * 0.58 + v * 0.42).
        int columns = Math.clamp(width / 4, 48, 220);
        for (int i = 0; i < columns; i++) {
            float uMid = (i + 0.5f) / columns;
            int top = MenuTheme.lerpColor(colorA, colorB, uMid * 0.58f);
            int bottom = MenuTheme.lerpColor(colorA, colorB, uMid * 0.58f + 0.42f);
            int x0 = Math.round((float) i / columns * width);
            int x1 = Math.max(x0 + 1, Math.round((float) (i + 1) / columns * width));
            graphics.fillGradient(x0, 0, x1, height, top, bottom);
        }

        // Sparse flying light lines.
        for (int i = 0; i < 8; i++) {
            drawStreak(graphics, width, height, time, i);
        }

        // Tiny star/sparkle pixels.
        for (int i = 0; i < 14; i++) {
            drawSparkle(graphics, width, height, time, i);
        }
    }

    private static void drawStreak(GuiGraphicsExtractor graphics, int width, int height, float time, int seed) {
        float r1 = hash01(seed * 173 + 19);
        float r2 = hash01(seed * 311 + 7);
        float r3 = hash01(seed * 47 + 131);
        float r4 = hash01(seed * 97 + 53);

        float speed = 38.0f + r1 * 56.0f;
        float travel = width * 1.55f + height * 0.7f;
        float p = fractal(r2 + time * speed / Math.max(1.0f, travel));
        float x = -width * 0.25f + p * (width * 1.5f);
        float laneY = height * (0.12f + r3 * 0.88f);
        float slope = -0.34f - r4 * 0.18f;
        float y = laneY + (x - width * 0.5f) * slope;

        float fade = (float) Math.sin(Math.min(1.0f, Math.max(0.0f, p)) * Math.PI);
        if (fade <= 0.02f) {
            return;
        }
        int baseAlpha = (int) ((0x38 + r4 * 0x58) * fade);
        if (baseAlpha <= 2) {
            return;
        }
        boolean cool = (seed & 1) == 0;
        int coreColor = MenuTheme.withAlpha(cool ? 0xFFE8FBFF : 0xFFFFF0F8, baseAlpha);
        int glowColor = MenuTheme.withAlpha(cool ? 0xFF9FE7FF : 0xFFFFC3E3, baseAlpha / 4);
        float length = 60.0f + r1 * 170.0f;
        float angle = (float) Math.atan(slope);

        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(x, y);
            graphics.pose().rotate(angle);
            graphics.fill(Math.round(-length / 2.0f) - 1, -2, Math.round(length / 2.0f) + 1, 2, glowColor);
            graphics.fill(Math.round(-length / 2.0f), 0, Math.round(length / 2.0f), 1, coreColor);
            // Bright leading tip pixel.
            graphics.fill(Math.round(length / 2.0f) - 3, -1, Math.round(length / 2.0f), 2,
                MenuTheme.withAlpha(0xFFFFFFFF, baseAlpha));
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private static void drawSparkle(GuiGraphicsExtractor graphics, int width, int height, float time, int seed) {
        float rx = hash01(seed * 211 + 37);
        float ry = hash01(seed * 149 + 71);
        float phase = hash01(seed * 67 + 11) * 6.28318f;
        float twinkle = 0.5f + 0.5f * (float) Math.sin(time * 0.65f + phase);
        int alpha = (int) (0x38 + twinkle * 0x78);
        if (alpha <= 4) {
            return;
        }
        float drift = (time * (3.0f + rx * 4.0f)) % 60.0f;
        int x = Math.round((rx * width + drift) % (width + 20)) - 10;
        int y = Math.round(((ry * height - time * (1.5f + ry * 2.0f)) % height + height) % height);
        int color = MenuTheme.withAlpha(seed % 3 == 0 ? 0xFFFFF2FF : 0xFFF2FCFF, alpha);
        int big = seed % 4 == 0 ? 1 : 0;
        graphics.fill(x, y, x + 2, y + 2, color);
        if (big > 0) {
            graphics.fill(x - 2, y, x + 4, y + 2, MenuTheme.withAlpha(0xFFFFFFFF, alpha / 2));
            graphics.fill(x, y - 2, x + 2, y + 4, MenuTheme.withAlpha(0xFFFFFFFF, alpha / 2));
        }
    }

    private static float fractal(float value) {
        return value - (float) Math.floor(value);
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float hash01(int value) {
        int x = value * 1103515245 + 12345;
        x ^= x >>> 15;
        x *= 0x85EBCA77;
        x ^= x >>> 13;
        return (x & 0x7FFFFFFF) / (float) Integer.MAX_VALUE;
    }
}
