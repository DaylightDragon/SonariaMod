package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Sharp, modern, non-vanilla visual language shared by the front-end screens. */
final class MenuTheme {
    static final int TEXT = 0xFFF2EDE2;
    static final int TEXT_SOFT = 0xFFD9D4C7;
    static final int MUTED = 0xFF9BA9BC;
    static final int DIM = 0xFF66758A;

    static final int CYAN = 0xFF8AD6E8;
    static final int CYAN_SOFT = 0xFF6FB8CC;
    static final int GREEN = 0xFF4FCB8B;
    static final int GREEN_HOVER = 0xFF70E3A8;
    static final int GREEN_DARK = 0xFF082016;
    static final int GREEN_DISABLED = 0xFF214238;
    static final int WARN = 0xFFF1C27D;

    static final int PANEL = 0xE60A101C;
    static final int PANEL_SOFT = 0xB80A101C;
    static final int PANEL_HOVER = 0xF0121B2A;
    static final int BORDER = 0xA078A2BA;
    static final int BORDER_SOFT = 0x556887A0;
    static final int TRACK = 0x662B3A4C;

    private MenuTheme() {
    }

    static int margin(int width, int height) {
        return Math.clamp(Math.min(width, height) / 26, 12, 30);
    }

    static int withAlpha(int color, int alpha) {
        return (Math.clamp(alpha, 0, 255) << 24) | (color & 0x00FFFFFF);
    }

    static int lerpColor(int a, int b, float t) {
        t = Math.clamp(t, 0.0f, 1.0f);
        int aa = (a >>> 24) & 0xFF;
        int ar = (a >>> 16) & 0xFF;
        int ag = (a >>> 8) & 0xFF;
        int ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF;
        int br = (b >>> 16) & 0xFF;
        int bg = (b >>> 8) & 0xFF;
        int bb = b & 0xFF;
        int ra = Math.round(aa + (ba - aa) * t);
        int rr = Math.round(ar + (br - ar) * t);
        int rg = Math.round(ag + (bg - ag) * t);
        int rb = Math.round(ab + (bb - ab) * t);
        return (ra << 24) | (rr << 16) | (rg << 8) | rb;
    }

    /**
     * Filled rectangle with a diagonal cut on the top-left and/or bottom-right corner, built from
     * only a few axis-aligned quads so it stays crisp and cheap in the new GUI extractor.
     */
    static void fillCut(GuiGraphicsExtractor graphics,
                        int x, int y, int width, int height,
                        int cutTopLeft, int cutBottomRight, int color) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int maxCut = Math.min(width, height) / 2;
        int top = Math.clamp(cutTopLeft, 0, maxCut);
        int bottom = Math.clamp(cutBottomRight, 0, maxCut);
        if (top + bottom > height) {
            int scaleTop = height * top / Math.max(1, top + bottom);
            top = scaleTop;
            bottom = height - top;
        }
        for (int row = 0; row < top; row++) {
            int inset = top - row;
            graphics.fill(x + inset, y + row, x + width, y + row + 1, color);
        }
        int middleStart = top;
        int middleEnd = height - bottom;
        if (middleEnd > middleStart) {
            graphics.fill(x, y + middleStart, x + width, y + middleEnd, color);
        }
        for (int row = 0; row < bottom; row++) {
            int rowY = y + height - bottom + row;
            int inset = row + 1;
            graphics.fill(x, rowY, x + width - inset, rowY + 1, color);
        }
    }

    static void panel(GuiGraphicsExtractor graphics,
                      int x, int y, int width, int height,
                      int cutTopLeft, int cutBottomRight,
                      int fillColor, int borderColor) {
        fillCut(graphics, x - 1, y - 1, width + 2, height + 2,
            cutTopLeft + 1, cutBottomRight + 1, borderColor);
        fillCut(graphics, x, y, width, height, cutTopLeft, cutBottomRight, fillColor);
    }

    static void text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
        graphics.text(font, text, x, y, color, false);
    }

    static void textShadow(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
        graphics.text(font, text, x, y, color, true);
    }

    static void scaledText(GuiGraphicsExtractor graphics, Font font, String text,
                           float x, float y, float scale, int color) {
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(x, y);
            graphics.pose().scale(scale, scale);
            graphics.text(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    static void spacedText(GuiGraphicsExtractor graphics, Font font, String text,
                           int x, int y, int color, int extraSpacing) {
        int cursor = x;
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            graphics.text(font, ch, cursor, y, color, false);
            cursor += font.width(ch) + extraSpacing;
        }
    }

    static int spacedWidth(Font font, String text, int extraSpacing) {
        if (text.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (int i = 0; i < text.length(); i++) {
            total += font.width(String.valueOf(text.charAt(i)));
            if (i < text.length() - 1) {
                total += extraSpacing;
            }
        }
        return total;
    }

    static String ellipsize(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int allowed = Math.max(0, maxWidth - font.width(ellipsis));
        return font.plainSubstrByWidth(text, allowed) + ellipsis;
    }
}
