package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Chunky pixel-event visual language: hard outlines, offset drop shadows, inner bevel highlights,
 * saturated accent buttons and bold uppercase typography.
 */
final class MenuTheme {
    static final int OUTLINE = 0xFF070B12;
    static final int SHADOW = 0xA0000000;
    static final int PANEL = 0xFF1D2431;
    static final int PANEL_ALT = 0xFF252D3C;
    static final int PANEL_SOFT = 0xE61A202C;
    static final int PANEL_HOVER = 0xFF303A4B;
    static final int PANEL_BORDER = 0xFF06090F;
    static final int PANEL_HIGHLIGHT = 0xFF5A667A;
    static final int PANEL_LOW = 0xFF131822;

    static final int TEXT = 0xFFFFF7E8;
    static final int TEXT_SOFT = 0xFFE7DFD0;
    static final int MUTED = 0xFFAAB6C7;
    static final int DIM = 0xFF728095;
    static final int TEXT_SHADOW = 0xFF1A2230;
    static final int HEADING_SHADOW = 0xFF111823;

    static final int CYAN = 0xFF63D4F0;
    static final int CYAN_HIGHLIGHT = 0xFFB9F1FF;
    static final int CYAN_SHADOW = 0xFF297E9B;
    static final int CYAN_DARK = 0xFF103C4D;

    static final int GREEN = 0xFF54C766;
    static final int GREEN_HOVER = 0xFF72DE7C;
    static final int GREEN_HIGHLIGHT = 0xFFA2F39F;
    static final int GREEN_SHADOW = 0xFF2D7D3A;
    static final int GREEN_DARK = 0xFF0B2010;

    static final int RED = 0xFFC64A50;
    static final int RED_HOVER = 0xFFE06468;
    static final int RED_HIGHLIGHT = 0xFFFF9A98;
    static final int RED_SHADOW = 0xFF7A252B;

    static final int BLUE = 0xFF3D7ECF;
    static final int BLUE_HOVER = 0xFF5A9AE8;
    static final int BLUE_HIGHLIGHT = 0xFF8FC2FA;
    static final int BLUE_SHADOW = 0xFF21497F;

    static final int GOLD = 0xFFFFC84A;
    static final int GOLD_SHADOW = 0xFF9C6416;
    static final int WARN = 0xFFFFC857;

    private MenuTheme() {
    }

    record ButtonPalette(
        int fill,
        int hoverFill,
        int highlight,
        int shadow,
        int border,
        int text,
        int textShadow,
        int disabledFill,
        int disabledText
    ) {
    }

    static final ButtonPalette GREEN_BUTTON = new ButtonPalette(
        GREEN, GREEN_HOVER, GREEN_HIGHLIGHT, GREEN_SHADOW, OUTLINE,
        TEXT, GREEN_DARK, 0xFF263C2B, DIM
    );
    static final ButtonPalette BLUE_BUTTON = new ButtonPalette(
        BLUE, BLUE_HOVER, BLUE_HIGHLIGHT, BLUE_SHADOW, OUTLINE,
        TEXT, 0xFF132946, 0xFF1D2B3E, DIM
    );
    static final ButtonPalette RED_BUTTON = new ButtonPalette(
        RED, RED_HOVER, RED_HIGHLIGHT, RED_SHADOW, OUTLINE,
        TEXT, 0xFF3A1114, 0xFF372226, DIM
    );
    static final ButtonPalette SLATE_BUTTON = new ButtonPalette(
        PANEL_ALT, PANEL_HOVER, 0xFF69778D, PANEL_LOW, OUTLINE,
        TEXT, TEXT_SHADOW, 0xFF202630, DIM
    );
    static final ButtonPalette GHOST_BUTTON = new ButtonPalette(
        PANEL_SOFT, PANEL_HOVER, 0xFF566277, 0xFF10151E, OUTLINE,
        TEXT_SOFT, TEXT_SHADOW, 0xFF1B2029, DIM
    );

    static int margin(int width, int height) {
        return Math.clamp(Math.min(width, height) / 24, 12, 30);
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

    static void fullRect(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + height, color);
    }

    /**
     * Opaque chunky panel: hard drop shadow, dark outline, filled body, top/left bevel highlight and
     * bottom/right inner shadow. Optionally adds a subtle pixel checker texture inside the body.
     */
    static void panel(GuiGraphicsExtractor graphics,
                      int x, int y, int width, int height,
                      int fill, boolean textured) {
        if (width <= 6 || height <= 6) {
            return;
        }
        fullRect(graphics, x + 5, y + 6, width, height, SHADOW);
        fullRect(graphics, x, y, width, height, PANEL_BORDER);
        int innerX = x + 3;
        int innerY = y + 3;
        int innerW = width - 6;
        int innerH = height - 6;
        fullRect(graphics, innerX, innerY, innerW, innerH, fill);
        if (textured) {
            checker(graphics, innerX, innerY, innerW, innerH, 0x0DFFFFFF);
        }
        // Bevel highlight (top + left).
        fullRect(graphics, innerX, innerY, innerW, 2, PANEL_HIGHLIGHT);
        fullRect(graphics, innerX, innerY, 2, innerH, 0xCC5A667A);
        // Inner shade (bottom + right).
        fullRect(graphics, innerX, innerY + innerH - 3, innerW, 3, PANEL_LOW);
        fullRect(graphics, innerX + innerW - 3, innerY, 3, innerH, 0xAA131822);
        // One extra bright top pixel row like Bedrock event panels.
        fullRect(graphics, innerX + 2, innerY, innerW - 4, 1, 0xFF8B98AD);
    }

    static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int fill) {
        panel(graphics, x, y, width, height, fill, false);
    }

    static void checker(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        int step = 10;
        for (int row = 0, py = y; py < y + height; row++, py += step) {
            int start = (row & 1) == 0 ? 0 : step / 2;
            for (int px = x + start; px < x + width; px += step) {
                int w = Math.min(step / 2, x + width - px);
                int h = Math.min(step / 2, y + height - py);
                if (w > 0 && h > 0) {
                    graphics.fill(px, py, px + w, py + h, color);
                }
            }
        }
    }

    static void button(GuiGraphicsExtractor graphics, Font font,
                       int x, int y, int width, int height,
                       ButtonPalette palette, String label,
                       float scale, boolean hovered, boolean enabled) {
        int fill = enabled ? (hovered ? palette.hoverFill() : palette.fill()) : palette.disabledFill();
        int highlight = enabled ? palette.highlight() : 0xFF3A4350;
        int shadow = enabled ? palette.shadow() : 0xFF171C24;
        int textColor = enabled ? palette.text() : palette.disabledText();
        int textShadow = enabled ? palette.textShadow() : 0xFF11151B;

        // Hard offset shadow.
        fullRect(graphics, x + 4, y + 5, width, height, SHADOW);
        // Outer dark outline.
        fullRect(graphics, x, y, width, height, palette.border());
        int ix = x + 3;
        int iy = y + 3;
        int iw = width - 6;
        int ih = height - 6;
        fullRect(graphics, ix, iy, iw, ih, fill);
        // Chunky pixel bevel.
        fullRect(graphics, ix, iy, iw, 2, highlight);
        fullRect(graphics, ix, iy, 2, ih, withAlpha(highlight, 0xB8));
        fullRect(graphics, ix, iy + ih - 4, iw, 4, shadow);
        fullRect(graphics, ix + iw - 2, iy, 2, ih, withAlpha(shadow, 0xB0));
        fullRect(graphics, ix + 2, iy + 2, iw - 4, 1, withAlpha(0xFFFFFFFF, enabled ? 0x20 : 0x08));

        buttonLabel(graphics, font, label, x, y, width, height, scale, textColor, textShadow);
    }

    static void buttonLabel(GuiGraphicsExtractor graphics, Font font, String label,
                            int x, int y, int width, int height,
                            float scale, int color, int shadowColor) {
        float labelWidth = font.width(label) * scale;
        float tx = x + (width - labelWidth) / 2.0f;
        float ty = y + (height - 9.0f * scale) / 2.0f + 0.5f;
        shadowedScaledText(graphics, font, label, tx, ty, scale, color, shadowColor, 1.5f, 2.0f);
    }

    static void shadowedScaledText(GuiGraphicsExtractor graphics, Font font, String text,
                                   float x, float y, float scale, int color, int shadowColor,
                                   float shadowDx, float shadowDy) {
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(x, y);
            graphics.pose().scale(scale, scale);
            graphics.text(font, text, Math.round(shadowDx), Math.round(shadowDy), shadowColor, false);
            if (shadowDx >= 2.0f || shadowDy >= 2.0f) {
                graphics.text(font, text, Math.max(1, Math.round(shadowDx - 1.0f)),
                    Math.max(1, Math.round(shadowDy - 1.0f)), shadowColor, false);
            }
            graphics.text(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    static void text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
        graphics.text(font, text, x, y, color, false);
    }

    static void textShadow(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color, int shadowColor) {
        graphics.text(font, text, x + 1, y + 2, shadowColor, false);
        graphics.text(font, text, x, y, color, false);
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

    static void spacedTextShadow(GuiGraphicsExtractor graphics, Font font, String text,
                                 int x, int y, int color, int shadowColor, int extraSpacing) {
        spacedText(graphics, font, text, x + 1, y + 2, shadowColor, extraSpacing);
        spacedText(graphics, font, text, x, y, color, extraSpacing);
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
