package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;

/** Placeholder step for the future multi-screen first-run setup flow. */
public final class SetupPlaceholderScreen extends AbstractSonariaMenuScreen {
    private record Layout(
        int margin,
        int badgeX, int badgeY, int badgeSize,
        int titleX, int titleY,
        int panelX, int panelY, int panelWidth, int panelHeight,
        int continueX, int continueY, int continueWidth, int continueHeight,
        int closeX, int closeY, int closeSize
    ) {
        static Layout of(int width, int height) {
            int margin = MenuTheme.margin(width, height);
            int badgeSize = Math.clamp(height / 13, 32, 44);
            int titleX = margin + badgeSize + 12;
            int titleY = margin - 2;
            int panelWidth = Math.min(560, width - margin * 2);
            int panelHeight = Math.min(272, height - margin * 2 - badgeSize - 18);
            int panelX = (width - panelWidth) / 2;
            int panelY = Math.max(margin + badgeSize + 10, (height - panelHeight) / 2 + 12);
            if (panelY + panelHeight > height - margin) {
                panelY = height - margin - panelHeight;
            }
            int pad = Math.clamp(panelWidth / 22, 18, 26);
            int continueWidth = Math.clamp(panelWidth / 4, 136, 186);
            int continueHeight = Math.clamp(height / 8, 38, 46);
            int continueX = panelX + panelWidth - pad - continueWidth;
            int continueY = panelY + panelHeight - pad - continueHeight;
            int closeSize = Math.clamp(height / 15, 28, 38);
            int closeX = width - margin - closeSize;
            int closeY = margin;
            return new Layout(margin, margin, margin, badgeSize, titleX, titleY,
                panelX, panelY, panelWidth, panelHeight,
                continueX, continueY, continueWidth, continueHeight,
                closeX, closeY, closeSize);
        }
    }

    @Override
    protected void renderMenu(GuiGraphicsExtractor graphics) {
        Layout l = Layout.of(width, height);
        boolean pending = ClientSessionFlowManager.isPending();

        // Header badge + shadowed pixel title.
        drawBadge(graphics, font, l.badgeX, l.badgeY, l.badgeSize, "!");
        float titleScale = width >= 640 ? 2.15f : 1.75f;
        MenuTheme.shadowedScaledText(graphics, font, "WORLD SETUP", l.titleX, l.titleY, titleScale,
            MenuTheme.TEXT, MenuTheme.HEADING_SHADOW, 3.0f, 4.0f);
        int titleH = Math.round(9 * titleScale);
        MenuTheme.shadowedScaledText(graphics, font, "SONARIA // FIRST-RUN CONFIGURATION",
            l.titleX, l.titleY + titleH + 5, 1.0f, MenuTheme.GOLD, 0xFF3A2308, 1.0f, 2.0f);

        // Close X button top-right (red square like the event UI reference).
        boolean closeHovered = inside(graphics.mouseX(), graphics.mouseY(),
            l.closeX, l.closeY, l.closeSize, l.closeSize);
        MenuTheme.button(graphics, font, l.closeX, l.closeY, l.closeSize, l.closeSize,
            MenuTheme.RED_BUTTON, "X", l.closeSize >= 34 ? 1.6f : 1.35f, closeHovered, true);

        MenuTheme.panel(graphics, l.panelX, l.panelY, l.panelWidth, l.panelHeight, MenuTheme.PANEL, true);
        int pad = Math.clamp(l.panelWidth / 22, 18, 26);
        int left = l.panelX + pad;
        int top = l.panelY + pad;
        int innerRight = l.panelX + l.panelWidth - pad;

        // Step strip.
        int stepSize = 28;
        drawGoldBadge(graphics, font, left, top, stepSize, "01");
        MenuTheme.shadowedScaledText(graphics, font, "PLACEHOLDER STEP / 01",
            left + stepSize + 10, top + 3, 1.0f, MenuTheme.TEXT_SOFT, MenuTheme.TEXT_SHADOW, 1.0f, 2.0f);
        String tag = "FIRST LAUNCH";
        int tagWidth = MenuTheme.spacedWidth(font, tag, 1);
        MenuTheme.spacedTextShadow(graphics, font, tag, innerRight - tagWidth,
            top + 3, MenuTheme.CYAN, 0xFF0E2C36, 1);

        int headingY = top + stepSize + 16;
        float headingScale = l.panelWidth >= 470 ? 1.9f : 1.55f;
        MenuTheme.shadowedScaledText(graphics, font, "FIRST-TIME SETUP", left, headingY, headingScale,
            MenuTheme.TEXT, MenuTheme.HEADING_SHADOW, 2.0f, 3.0f);
        int headingH = Math.round(9 * headingScale);

        int bodyY = headingY + headingH + 16;
        MenuTheme.textShadow(graphics, font, "This world has not been configured yet.", left, bodyY,
            MenuTheme.TEXT_SOFT, MenuTheme.TEXT_SHADOW);
        MenuTheme.textShadow(graphics, font, "Later this flow will host multiple setup screens and choices.",
            left, bodyY + 14, MenuTheme.MUTED, MenuTheme.TEXT_SHADOW);
        MenuTheme.textShadow(graphics, font, "For now, continue to the creature lobby.",
            left, bodyY + 28, MenuTheme.MUTED, MenuTheme.TEXT_SHADOW);

        // Step dots.
        int dotsY = l.panelY + l.panelHeight - pad - 14;
        for (int i = 0; i < 5; i++) {
            int x = left + i * 14;
            int fill = i == 0 ? MenuTheme.GOLD : 0xFF394252;
            graphics.fill(x + 1, dotsY + 2, x + 11, dotsY + 10, 0x99000000);
            graphics.fill(x, dotsY, x + 10, dotsY + 8, MenuTheme.OUTLINE);
            graphics.fill(x + 2, dotsY + 2, x + 8, dotsY + 6, fill);
            if (i == 0) {
                graphics.fill(x + 2, dotsY + 2, x + 8, dotsY + 3, 0xFFFFE39A);
            }
        }

        String message = ClientSessionFlowManager.currentMessage();
        if (!message.isEmpty()) {
            int msgY = dotsY - 16;
            MenuTheme.textShadow(graphics, font, MenuTheme.ellipsize(font, message, Math.max(90, l.continueX - left - 12)),
                left, msgY, MenuTheme.WARN, 0xFF3E2709);
        }

        boolean continueHovered = !pending && inside(graphics.mouseX(), graphics.mouseY(),
            l.continueX, l.continueY, l.continueWidth, l.continueHeight);
        String continueLabel = pending ? "SAVING..." : "CONTINUE";
        MenuTheme.button(graphics, font, l.continueX, l.continueY, l.continueWidth, l.continueHeight,
            MenuTheme.GREEN_BUTTON, continueLabel, l.continueWidth < 150 ? 1.0f : 1.15f,
            continueHovered, !pending);
    }

    @Override
    protected boolean handleClick(double mouseX, double mouseY) {
        Layout l = Layout.of(width, height);
        if (inside(mouseX, mouseY, l.closeX, l.closeY, l.closeSize, l.closeSize)) {
            ClientSessionFlowManager.disconnect();
            return true;
        }
        if (inside(mouseX, mouseY, l.continueX, l.continueY, l.continueWidth, l.continueHeight)) {
            if (!ClientSessionFlowManager.isPending()) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.COMPLETE_SETUP);
            }
            return true;
        }
        return inside(mouseX, mouseY, l.panelX, l.panelY, l.panelWidth, l.panelHeight);
    }

    @Override
    protected boolean onConfirmKey() {
        if (!ClientSessionFlowManager.isPending()) {
            ClientSessionFlowManager.sendAction(SessionActionPayload.Action.COMPLETE_SETUP);
        }
        return true;
    }

    static void drawBadge(GuiGraphicsExtractor graphics, Font font, int x, int y, int size, String glyph) {
        MenuTheme.fullRect(graphics, x + 4, y + 5, size, size, MenuTheme.SHADOW);
        MenuTheme.fullRect(graphics, x, y, size, size, MenuTheme.OUTLINE);
        int inner = size - 6;
        MenuTheme.fullRect(graphics, x + 3, y + 3, inner, inner, MenuTheme.BLUE);
        MenuTheme.fullRect(graphics, x + 3, y + 3, inner, 3, MenuTheme.BLUE_HIGHLIGHT);
        MenuTheme.fullRect(graphics, x + 3, y + size - 6, inner, 3, MenuTheme.BLUE_SHADOW);
        MenuTheme.fullRect(graphics, x + 3, y + 3, 3, inner, MenuTheme.withAlpha(MenuTheme.BLUE_HIGHLIGHT, 0xB0));
        float scale = size >= 40 ? 2.1f : 1.7f;
        float tw = font.width(glyph) * scale;
        MenuTheme.shadowedScaledText(graphics, font, glyph,
            x + (size - tw) / 2.0f + 1, y + (size - 9 * scale) / 2.0f, scale,
            MenuTheme.TEXT, 0xFF132946, 1.5f, 2.0f);
    }

    static void drawGoldBadge(GuiGraphicsExtractor graphics, Font font, int x, int y, int size, String text) {
        MenuTheme.fullRect(graphics, x + 3, y + 4, size, size, MenuTheme.SHADOW);
        MenuTheme.fullRect(graphics, x, y, size, size, MenuTheme.OUTLINE);
        int inner = size - 6;
        MenuTheme.fullRect(graphics, x + 3, y + 3, inner, inner, MenuTheme.GOLD);
        MenuTheme.fullRect(graphics, x + 3, y + 3, inner, 3, 0xFFFFE7A3);
        MenuTheme.fullRect(graphics, x + 3, y + size - 6, inner, 3, MenuTheme.GOLD_SHADOW);
        MenuTheme.fullRect(graphics, x + 3, y + 3, 3, inner, 0xCCFFE7A3);
        float scale = size >= 28 ? 1.35f : 1.1f;
        int tw = Math.round(font.width(text) * scale);
        MenuTheme.shadowedScaledText(graphics, font, text,
            x + (size - tw) / 2.0f, y + (size - 9 * scale) / 2.0f + 0.5f, scale,
            MenuTheme.TEXT, 0xFF6B410B, 1.0f, 2.0f);
    }
}
