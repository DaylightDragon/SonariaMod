package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Compact, calm dark utility UI inspired by the vProxyManager screen: near-black translucent window,
 * thin slate borders, small typography, minimal shadowing and restrained accent colors.
 */
final class MenuTheme {
    static final int SHADOW = 0x55000000;
    static final int WINDOW_BG = 0xF20A0D14;
    static final int WINDOW_BORDER = 0xFF263144;
    static final int HEADER_SEPARATOR = 0xFF1B2432;
    static final int ROW_BG = 0xFF101622;
    static final int ROW_BG_SOFT = 0xFF0D121C;
    static final int ROW_BORDER = 0xFF1E2939;
    static final int ROW_BORDER_HOVER = 0xFF2D3B50;
    static final int BUTTON_BG = 0xFF141B27;
    static final int BUTTON_BG_HOVER = 0xFF1B2535;
    static final int BUTTON_BORDER = 0xFF273447;
    static final int BUTTON_BORDER_HOVER = 0xFF3A4B63;
    static final int TRACK_BG = 0xFF090D15;
    static final int TRACK_BORDER = 0xFF1E2939;

    static final int TEXT = 0xFFE3E9F1;
    static final int TEXT_SOFT = 0xFFC4CEDA;
    static final int MUTED = 0xFF8795A8;
    static final int DIM = 0xFF5C697C;
    static final int BLUE = 0xFF6B9CF2;
    static final int GREEN = 0xFF5ED695;
    static final int GREEN_BRIGHT = 0xFF8BE9B8;
    static final int GREEN_BG = 0xFF0F241C;
    static final int GREEN_BG_HOVER = 0xFF153328;
    static final int GREEN_BORDER = 0xFF2A664D;
    static final int GREEN_BORDER_HOVER = 0xFF429A72;
    static final int RED = 0xFFED777C;
    static final int RED_BG = 0xFF281419;
    static final int RED_BG_HOVER = 0xFF351A20;
    static final int RED_BORDER = 0xFF733137;
    static final int AMBER = 0xFFEFB45A;
    static final int CYAN = 0xFF69C7D7;

    private MenuTheme() {
    }

    enum ButtonKind {
        NEUTRAL,
        CREATE,
        REMOVE,
        REMOVE_ARMED,
        START
    }

    static int margin(int width, int height) {
        return Math.clamp(Math.min(width, height) / 24, 10, 24);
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

    static void fill(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + height, color);
    }

    static void border(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    static void window(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        // Very restrained shadow; the crisp border does most of the separation work.
        fill(graphics, x + 3, y + 4, width, height, SHADOW);
        fill(graphics, x, y, width, height, WINDOW_BG);
        border(graphics, x, y, width, height, WINDOW_BORDER);
        // Subtle inner top line.
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, 0x0FFFFFFF);
    }

    static void row(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int accentColor) {
        fill(graphics, x, y, width, height, ROW_BG);
        border(graphics, x, y, width, height, ROW_BORDER);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, 0x0AFFFFFF);
        if (accentColor != 0) {
            graphics.fill(x + 1, y + 1, x + 4, y + height - 1, accentColor);
        }
    }

    static void button(GuiGraphicsExtractor graphics, Font font,
                       int x, int y, int width, int height,
                       ButtonKind kind, String label,
                       boolean hovered, boolean enabled, boolean armed) {
        int bg;
        int border;
        int text;
        switch (kind) {
            case START -> {
                if (enabled) {
                    bg = hovered ? GREEN_BG_HOVER : GREEN_BG;
                    border = hovered ? GREEN_BORDER_HOVER : GREEN_BORDER;
                    text = hovered ? GREEN_BRIGHT : GREEN;
                } else {
                    bg = ROW_BG_SOFT;
                    border = ROW_BORDER;
                    text = DIM;
                }
            }
            case CREATE -> {
                if (enabled) {
                    bg = hovered ? BUTTON_BG_HOVER : BUTTON_BG;
                    border = hovered ? 0xFF3D5E92 : BUTTON_BORDER;
                    text = hovered ? 0xFF8DB6FA : BLUE;
                } else {
                    bg = ROW_BG_SOFT;
                    border = ROW_BORDER;
                    text = DIM;
                }
            }
            case REMOVE, REMOVE_ARMED -> {
                boolean danger = armed || kind == ButtonKind.REMOVE_ARMED;
                if (enabled) {
                    bg = hovered ? RED_BG_HOVER : (danger ? RED_BG : BUTTON_BG);
                    border = hovered ? RED_BORDER : (danger ? RED_BORDER : BUTTON_BORDER);
                    text = hovered ? 0xFFF6A0A3 : RED;
                } else {
                    bg = ROW_BG_SOFT;
                    border = ROW_BORDER;
                    text = DIM;
                }
            }
            default -> {
                if (enabled) {
                    bg = hovered ? BUTTON_BG_HOVER : BUTTON_BG;
                    border = hovered ? BUTTON_BORDER_HOVER : BUTTON_BORDER;
                    text = hovered ? TEXT : TEXT_SOFT;
                } else {
                    bg = ROW_BG_SOFT;
                    border = ROW_BORDER;
                    text = DIM;
                }
            }
        }
        fill(graphics, x, y, width, height, bg);
        border(graphics, x, y, width, height, border);
        // Subtle dark bottom edge like the compact reference buttons; no large drop shadow.
        graphics.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, 0x33000000);
        float scale = 1.0f;
        int textWidth = font.width(label);
        if (textWidth > width - 12) {
            scale = Math.max(0.72f, (width - 12) / (float) Math.max(1, textWidth));
        }
        int drawWidth = Math.round(textWidth * scale);
        float tx = x + (width - drawWidth) / 2.0f;
        float ty = y + (height - 9.0f * scale) / 2.0f + 0.5f;
        scaledText(graphics, font, label, tx, ty, scale, text);
    }

    static void iconButton(GuiGraphicsExtractor graphics, Font font,
                           int x, int y, int size, String glyph, boolean hovered) {
        int bg = hovered ? RED_BG_HOVER : ROW_BG_SOFT;
        int borderColor = hovered ? RED_BORDER : ROW_BORDER;
        int textColor = hovered ? RED : MUTED;
        fill(graphics, x, y, size, size, bg);
        border(graphics, x, y, size, size, borderColor);
        int textWidth = font.width(glyph);
        text(graphics, font, glyph, x + (size - textWidth) / 2, y + (size - 9) / 2 + 1, textColor);
    }

    static void text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
        graphics.text(font, text, x, y, color, false);
    }

    static void textRight(GuiGraphicsExtractor graphics, Font font, String text, int rightX, int y, int color) {
        graphics.text(font, text, rightX - font.width(text), y, color, false);
    }

    static void textCentered(GuiGraphicsExtractor graphics, Font font, String text, int centerX, int y, int color) {
        graphics.text(font, text, centerX - font.width(text) / 2, y, color, false);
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

    static void divider(GuiGraphicsExtractor graphics, int x, int y, int width, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
    }

    static void progressBar(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                            float ratio, int fillColor) {
        fill(graphics, x, y, width, height, TRACK_BG);
        border(graphics, x, y, width, height, TRACK_BORDER);
        int innerWidth = width - 2;
        int innerHeight = height - 2;
        if (innerWidth <= 0 || innerHeight <= 0) {
            return;
        }
        int filled = Math.round(innerWidth * Math.clamp(ratio, 0.0f, 1.0f));
        if (filled > 0) {
            graphics.fill(x + 1, y + 1, x + 1 + filled, y + 1 + innerHeight, fillColor);
            graphics.fill(x + 1, y + 1, x + 1 + filled, y + 2, withAlpha(0xFFFFFFFF, 0x28));
        }
        // Subtle ticks along the track.
        for (int tick = 16; tick < innerWidth; tick += 16) {
            graphics.fill(x + 1 + tick, y + 1, x + 2 + tick, y + 1 + innerHeight, 0x28000000);
        }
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
