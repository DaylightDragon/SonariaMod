package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Small pixel-art Lissiceous emblem drawn without textures so it stays crisp at any GUI scale. */
final class PixelCreatureSprite {
    private static final String[] ROWS = {
        "........................",
        "..................KKKK..",
        ".................KLLWCK.",
        "................KLLWCCK.",
        "...............KLLCCCK..",
        "..............KLLCCCK...",
        ".............KLLCCCK....",
        ".....KKK....KLLCCCK.....",
        "....KLLLK..KLLCCCK......",
        "...KLLCCKKKLLCCCK.......",
        "..KLLCCCCCCCCCCCK.......",
        ".KLLCCCCCCCCCCCK........",
        "KLLCCCCCCCCCCCCK........",
        "KKDDCCCCCCCCCKK.........",
        "..KKKCCKKKCCK...........",
        ".....KK...KK............",
        "........................",
        "........................"
    };

    private static final int OUTLINE = 0xFF07131F;
    private static final int BODY = 0xFF63CBE8;
    private static final int HIGHLIGHT = 0xFFC6F4FF;
    private static final int BELLY = 0xFF2F7FA0;
    private static final int EYE = 0xFFFFF3C4;

    private PixelCreatureSprite() {
    }

    /** Draws the sprite centered at (centerX, centerY); pixelSize is the size of one sprite pixel. */
    static void render(GuiGraphicsExtractor graphics, int centerX, int centerY, int pixelSize, boolean occupied) {
        int columns = 0;
        for (String row : ROWS) {
            columns = Math.max(columns, row.length());
        }
        int width = columns * pixelSize;
        int height = ROWS.length * pixelSize;
        int originX = centerX - width / 2;
        int originY = centerY - height / 2;
        for (int rowIndex = 0; rowIndex < ROWS.length; rowIndex++) {
            String row = ROWS[rowIndex];
            for (int column = 0; column < row.length(); column++) {
                char cell = row.charAt(column);
                if (cell == '.') {
                    continue;
                }
                int color = switch (cell) {
                    case 'K' -> OUTLINE;
                    case 'L' -> occupied ? HIGHLIGHT : 0xFF6A788B;
                    case 'C' -> occupied ? BODY : 0xFF3D495B;
                    case 'D' -> occupied ? BELLY : 0xFF2B3443;
                    case 'W' -> occupied ? EYE : 0xFF8A96A8;
                    default -> OUTLINE;
                };
                int x = originX + column * pixelSize;
                int y = originY + rowIndex * pixelSize;
                graphics.fill(x, y, x + pixelSize, y + pixelSize, color);
            }
        }
        if (occupied) {
            // Tiny glint on the eye/plate to add a deliberate pixel-art highlight.
            int glintX = originX + 18 * pixelSize;
            int glintY = originY + 2 * pixelSize;
            graphics.fill(glintX, glintY, glintX + pixelSize, glintY + pixelSize, 0xFFFFFBE8);
        }
    }
}
