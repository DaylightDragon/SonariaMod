package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact free-floating card UI inspired by the current Creatures of Sonaria menu: translucent
 * dark-slate cards with a thick dark outline and a single inner highlight, small crisp typography
 * with hard drop shadows, muted slate rows, and restrained saturated accent buttons (green primary,
 * red danger). No single full-screen window covers the animated backdrop.
 */
final class MenuTheme {
    static final int OUTLINE = 0xFF070A10;
    static final int PANEL_BG = 0xD9141B27;
    static final int CARD_BG = 0xCC101722;
    static final int ROW_BG = 0xFF1A2230;
    static final int ROW_BG_SELECTED = 0xFF1F2A3A;
    static final int ROW_BORDER = 0xFF0A0E15;
    static final int INSET_BG = 0xE60D131D;
    static final int INSET_BORDER = 0xFF2A3547;
    static final int TRACK_BG = 0xFF090D14;

    static final int TEXT = 0xFFF2F5FA;
    static final int TEXT_SOFT = 0xFFD5DCE8;
    static final int MUTED = 0xFF9AA7BA;
    static final int DIM = 0xFF6C788B;
    static final int BLUE = 0xFF69B7F0;
    static final int GREEN = 0xFF86DD5A;
    static final int AMBER = 0xFFE8BC5C;
    static final int RED = 0xFFF07A7A;
    static final int GOLD = 0xFFE0A93E;

    private MenuTheme() {
    }

    enum ButtonKind {
        PRIMARY,
        DANGER,
        DANGER_ARMED,
        NEUTRAL
    }

    static int margin(int width, int height) {
        return Math.clamp(Math.min(width, height) / 30, 8, 18);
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

    /** Fills a rectangle with its four corners cut by {@code cut} pixels. */
    private static void chamferFill(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                                    int cut, int color) {
        if (width <= 0 || height <= 0 || color == 0) {
            return;
        }
        cut = Math.min(cut, Math.min(width / 2, height / 2));
        if (cut <= 0) {
            graphics.fill(x, y, x + width, y + height, color);
            return;
        }
        graphics.fill(x + cut, y, x + width - cut, y + height, color);
        graphics.fill(x, y + cut, x + cut, y + height - cut, color);
        graphics.fill(x + width - cut, y + cut, x + width, y + height - cut, color);
    }

    /** Translucent dark-slate card/panel with a 2px dark outline and a subtle top highlight. */
    static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int fill) {
        chamferFill(graphics, x, y, width, height, 3, OUTLINE);
        chamferFill(graphics, x + 2, y + 2, width - 4, height - 4, 2, fill);
        if (width > 10) {
            graphics.fill(x + 4, y + 2, x + width - 4, y + 3, 0x1AFFFFFF);
            graphics.fill(x + 4, y + height - 3, x + width - 4, y + height - 2, 0x3A000000);
        }
    }

    /** Small sunken inset strip used for metadata, tracks and list rows. */
    static void inset(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                      int border, int fill) {
        chamferFill(graphics, x, y, width, height, 2, border);
        chamferFill(graphics, x + 1, y + 1, width - 2, height - 2, 1, fill);
    }

    static void slotRow(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                        boolean selected, int accentColor) {
        inset(graphics, x, y, width, height, ROW_BORDER, selected ? ROW_BG_SELECTED : ROW_BG);
        if (selected) {
            graphics.fill(x + 3, y + 2, x + width - 3, y + 3, 0x1CFFFFFF);
            if (accentColor != 0) {
                graphics.fill(x + 1, y + 4, x + 3, y + height - 4, accentColor);
            }
        }
    }

    /** Small gold/amber tag like the "Store" badge on reference creature cards. */
    static void badge(GuiGraphicsExtractor graphics, Font font, String label, int x, int y, int fill) {
        int width = font.width(label) + 10;
        int height = 12;
        chamferFill(graphics, x, y, width, height, 2, 0xFF35260A);
        chamferFill(graphics, x + 1, y + 1, width - 2, height - 2, 1, fill);
        graphics.fill(x + 2, y + 1, x + width - 2, y + 2, 0x33FFFFFF);
        textShadow(graphics, font, label, x + 5, y + 2, 0xFFFFFFFF);
    }

    static void button(GuiGraphicsExtractor graphics, Font font,
                       int x, int y, int width, int height,
                       ButtonKind kind, String label,
                       boolean hovered, boolean enabled) {
        int top;
        int bottom;
        int border;
        int textColor;
        if (!enabled) {
            top = 0xFF1C232F;
            bottom = 0xFF171D27;
            border = 0xFF0B0F16;
            textColor = 0xFF5E6A7B;
        } else {
            switch (kind) {
                case PRIMARY -> {
                    top = hovered ? 0xFF8ADF58 : 0xFF74C843;
                    bottom = hovered ? 0xFF6CBE41 : 0xFF57A331;
                    border = hovered ? 0xFF33591F : 0xFF1C3212;
                    textColor = 0xFFFFFFFF;
                }
                case DANGER -> {
                    top = hovered ? 0xFFD95656 : 0xFFBE4A4A;
                    bottom = hovered ? 0xFFB33F3F : 0xFF9C3737;
                    border = 0xFF3A1212;
                    textColor = 0xFFFFFFFF;
                }
                case DANGER_ARMED -> {
                    top = 0xFFE16161;
                    bottom = 0xFFC04343;
                    border = 0xFF4A1515;
                    textColor = 0xFFFFFFFF;
                }
                default -> {
                    top = hovered ? 0xFF36445A : 0xFF2B3546;
                    bottom = hovered ? 0xFF293446 : 0xFF222B3A;
                    border = 0xFF0B0F16;
                    textColor = hovered ? TEXT : TEXT_SOFT;
                }
            }
        }
        chamferFill(graphics, x, y, width, height, 2, border);
        chamferFill(graphics, x + 1, y + 1, width - 2, height - 2, 1, top);
        graphics.fill(x + 2, y + height / 2, x + width - 2, y + height - 1, bottom);
        graphics.fill(x + 2, y + 1, x + width - 2, y + 2, enabled ? 0x33FFFFFF : 0x12FFFFFF);
        graphics.fill(x + 2, y + height - 2, x + width - 2, y + height - 1, 0x45000000);

        float scale = 1.0f;
        int textWidth = font.width(label);
        if (textWidth > width - 10) {
            scale = Math.max(0.7f, (width - 10) / (float) Math.max(1, textWidth));
        }
        int drawWidth = Math.round(textWidth * scale);
        float tx = x + (width - drawWidth) / 2.0f;
        float ty = y + (height - font.lineHeight * scale) / 2.0f + 0.2f;
        if (enabled && textColor == 0xFFFFFFFF) {
            scaledText(graphics, font, label, tx + 1.0f, ty + 1.0f, scale, 0x99000000);
        } else if (enabled) {
            scaledText(graphics, font, label, tx + 0.8f, ty + 0.8f, scale, 0x55000000);
        }
        scaledText(graphics, font, label, tx, ty, scale, textColor);
    }

    static void iconButton(GuiGraphicsExtractor graphics, Font font,
                           int x, int y, int size, String glyph, boolean hovered) {
        button(graphics, font, x, y, size, size, hovered ? ButtonKind.DANGER : ButtonKind.NEUTRAL,
            glyph, hovered, true);
    }

    static void brand(GuiGraphicsExtractor graphics, Font font, int x, int y, String section) {
        float scale = 1.45f;
        scaledText(graphics, font, "SONARIA", x + 1.5f, y + 1.5f, scale, 0xAA000000);
        scaledText(graphics, font, "SONARIA", x, y, scale, 0xFFF4F7FC);
        int width = Math.round(font.width("SONARIA") * scale);
        textShadow(graphics, font, "/ " + section, x + width + 7, y + 5, 0xFFDDE5F0);
    }

    /** Fixed-height chip used for the version marker and centered footer status line. */
    static int chipWidth(Font font, String text) {
        return font.width(text) + 16;
    }

    static void chipAt(GuiGraphicsExtractor graphics, Font font, String text,
                       int x, int y, int textColor) {
        int width = chipWidth(font, text);
        int height = 16;
        chamferFill(graphics, x, y, width, height, 2, 0xB3070A10);
        chamferFill(graphics, x + 1, y + 1, width - 2, height - 2, 1, 0xCC0E141E);
        graphics.fill(x + 3, y + 1, x + width - 3, y + 2, 0x12FFFFFF);
        textCentered(graphics, font, text, x + width / 2, y + 4, textColor);
    }

    static int chipHeight() {
        return 16;
    }

    static void statusChip(GuiGraphicsExtractor graphics, Font font, String text,
                           int centerX, int y, int textColor) {
        int width = chipWidth(font, text);
        chipAt(graphics, font, text, centerX - width / 2, y, textColor);
    }

    static void text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
        graphics.text(font, text, x, y, color, false);
    }

    static void textShadow(GuiGraphicsExtractor graphics, Font font, String text,
                           int x, int y, int color) {
        graphics.text(font, text, x + 1, y + 1, 0x99000000, false);
        graphics.text(font, text, x, y, color, false);
    }

    static void textRight(GuiGraphicsExtractor graphics, Font font, String text,
                          int rightX, int y, int color) {
        graphics.text(font, text, rightX - font.width(text), y, color, false);
    }

    static void textCentered(GuiGraphicsExtractor graphics, Font font, String text,
                             int centerX, int y, int color) {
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

    static void scaledTextShadow(GuiGraphicsExtractor graphics, Font font, String text,
                                 float x, float y, float scale, int color) {
        scaledText(graphics, font, text, x + 1.2f, y + 1.2f, scale, 0xAA000000);
        scaledText(graphics, font, text, x, y, scale, color);
    }

    static void scaledTextCenteredShadow(GuiGraphicsExtractor graphics, Font font, String text,
                                         float centerX, float y, float scale, int color) {
        float width = font.width(text) * scale;
        scaledTextShadow(graphics, font, text, centerX - width / 2.0f, y, scale, color);
    }

    static void progressBar(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                            float ratio, int fillColor) {
        graphics.fill(x, y, x + width, y + height, 0xFF080B11);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, TRACK_BG);
        int innerWidth = width - 2;
        int innerHeight = height - 2;
        if (innerWidth <= 0 || innerHeight <= 0) {
            return;
        }
        int filled = Math.round(innerWidth * Math.clamp(ratio, 0.0f, 1.0f));
        if (filled > 0) {
            graphics.fill(x + 1, y + 1, x + 1 + filled, y + 1 + innerHeight, fillColor);
            graphics.fill(x + 1, y + 1, x + 1 + filled, y + 2, 0x44FFFFFF);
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

    static List<String> wrapLines(Font font, String text, int maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        String[] words = text.split(" ");
        int index = 0;
        while (index < words.length && lines.size() < maxLines) {
            StringBuilder line = new StringBuilder(words[index++]);
            while (index < words.length && font.width(line + " " + words[index]) <= maxWidth) {
                line.append(' ').append(words[index++]);
            }
            lines.add(line.toString());
        }
        if (index < words.length && !lines.isEmpty()) {
            int last = lines.size() - 1;
            lines.set(last, ellipsize(font, lines.get(last) + " ...", maxWidth));
        }
        return lines;
    }
}
