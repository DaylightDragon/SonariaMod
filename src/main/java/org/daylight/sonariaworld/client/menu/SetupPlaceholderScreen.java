package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;

/** Placeholder step for the future multi-screen first-run setup flow. */
public final class SetupPlaceholderScreen extends AbstractSonariaMenuScreen {
    private static final int HEADER_HEIGHT = 28;

    private record Layout(
        int windowX, int windowY, int windowWidth, int windowHeight,
        int innerX, int innerWidth,
        int contentTop,
        int rowY, int rowHeight,
        int metaY, int metaHeight,
        int statusY, int statusHeight,
        int continueX, int continueY, int continueWidth, int continueHeight,
        int closeX, int closeY, int closeSize
    ) {
        static Layout of(int width, int height) {
            int margin = MenuTheme.margin(width, height);
            int windowWidth = Math.min(680, width - margin * 2);
            int windowHeight = Math.min(238, height - margin * 2);
            int windowX = (width - windowWidth) / 2;
            int windowY = (height - windowHeight) / 2;
            int innerPad = 12;
            int innerX = windowX + innerPad;
            int innerWidth = windowWidth - innerPad * 2;
            int contentTop = windowY + HEADER_HEIGHT + innerPad;

            int rowHeight = 58;
            int rowY = contentTop;
            int metaY = rowY + rowHeight + 8;
            int metaHeight = 24;

            int buttonHeight = 25;
            int buttonWidth = Math.clamp(innerWidth / 4, 120, 170);
            int buttonY = windowY + windowHeight - innerPad - buttonHeight;
            int buttonX = windowX + windowWidth - innerPad - buttonWidth;
            int statusHeight = 22;
            int statusY = buttonY - 8 - statusHeight;

            int closeSize = 16;
            int closeX = windowX + windowWidth - innerPad - closeSize;
            int closeY = windowY + (HEADER_HEIGHT - closeSize) / 2 + 1;

            return new Layout(windowX, windowY, windowWidth, windowHeight,
                innerX, innerWidth, contentTop,
                rowY, rowHeight, metaY, metaHeight,
                statusY, statusHeight,
                buttonX, buttonY, buttonWidth, buttonHeight,
                closeX, closeY, closeSize);
        }
    }

    @Override
    protected void renderMenu(GuiGraphicsExtractor graphics) {
        Layout l = Layout.of(width, height);
        drawChrome(graphics, l, "Setup");
        boolean pending = ClientSessionFlowManager.isPending();

        // Main setup row.
        MenuTheme.row(graphics, l.innerX, l.rowY, l.innerWidth, l.rowHeight, MenuTheme.BLUE);
        int left = l.innerX + 14;
        int right = l.innerX + l.innerWidth - 12;
        MenuTheme.text(graphics, font, "FIRST-RUN SETUP", left, l.rowY + 9, MenuTheme.BLUE);
        MenuTheme.textRight(graphics, font, "STEP 01 / 01", right, l.rowY + 9, MenuTheme.DIM);
        MenuTheme.scaledText(graphics, font, "World configuration", left, l.rowY + 22, 1.1f, MenuTheme.TEXT);
        MenuTheme.text(graphics, font, "This world has not been configured yet. Later this flow will contain a sequence of setup screens.",
            left, l.rowY + 43, MenuTheme.MUTED);

        // Compact key/value strip like the reference status row.
        MenuTheme.row(graphics, l.innerX, l.metaY, l.innerWidth, l.metaHeight, 0);
        int col = l.innerWidth / 4;
        drawMeta(graphics, l.innerX + 10, l.metaY + 8, "TYPE", "LOCAL", MenuTheme.TEXT_SOFT);
        drawMeta(graphics, l.innerX + col + 10, l.metaY + 8, "STEPS", "1 / 1", MenuTheme.TEXT_SOFT);
        drawMeta(graphics, l.innerX + col * 2 + 10, l.metaY + 8, "OPTIONS", "NONE", MenuTheme.AMBER);
        drawMeta(graphics, l.innerX + col * 3 + 10, l.metaY + 8, "STATUS", pending ? "SAVING" : "READY",
            pending ? MenuTheme.BLUE : MenuTheme.GREEN);

        // Message / hint strip.
        drawStatusStrip(graphics, l, ClientSessionFlowManager.currentMessage(),
            "Review the placeholder step and continue to the creature lobby.");

        boolean hovered = !pending && inside(graphics.mouseX(), graphics.mouseY(),
            l.continueX, l.continueY, l.continueWidth, l.continueHeight);
        MenuTheme.button(graphics, font, l.continueX, l.continueY, l.continueWidth, l.continueHeight,
            MenuTheme.ButtonKind.START, pending ? "SAVING..." : "CONTINUE", hovered, !pending, false);
    }

    private void drawChrome(GuiGraphicsExtractor graphics, Layout l, String section) {
        MenuTheme.window(graphics, l.windowX, l.windowY, l.windowWidth, l.windowHeight);
        int textY = l.windowY + (HEADER_HEIGHT - 11) / 2;
        MenuTheme.scaledText(graphics, font, "Sonaria", l.windowX + 12, textY - 1, 1.15f, MenuTheme.TEXT);
        int titleWidth = Math.round(font.width("Sonaria") * 1.15f);
        MenuTheme.text(graphics, font, "/ " + section, l.windowX + 12 + titleWidth + 5, textY + 1, MenuTheme.MUTED);
        MenuTheme.textRight(graphics, font, "MC 26.4", l.closeX - 10, textY + 1, MenuTheme.DIM);
        MenuTheme.divider(graphics, l.windowX + 1, l.windowY + HEADER_HEIGHT, l.windowWidth - 2, MenuTheme.HEADER_SEPARATOR);
        boolean closeHovered = inside(graphics.mouseX(), graphics.mouseY(), l.closeX, l.closeY, l.closeSize, l.closeSize);
        MenuTheme.iconButton(graphics, font, l.closeX, l.closeY, l.closeSize, "x", closeHovered);
    }

    private void drawStatusStrip(GuiGraphicsExtractor graphics, Layout l, String message, String fallback) {
        String text = message == null || message.isBlank() ? fallback : message;
        MenuTheme.row(graphics, l.innerX, l.statusY, l.innerWidth, l.statusHeight, 0);
        MenuTheme.textCentered(graphics, font, MenuTheme.ellipsize(font, text, l.innerWidth - 16),
            l.innerX + l.innerWidth / 2, l.statusY + (l.statusHeight - 9) / 2 + 1,
            message == null || message.isBlank() ? MenuTheme.BLUE : MenuTheme.AMBER);
    }

    private void drawMeta(GuiGraphicsExtractor graphics, int x, int y, String label, String value, int valueColor) {
        MenuTheme.text(graphics, font, label, x, y, MenuTheme.DIM);
        int labelWidth = font.width(label);
        MenuTheme.text(graphics, font, value, x + labelWidth + 6, y, valueColor);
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
        return inside(mouseX, mouseY, l.windowX, l.windowY, l.windowWidth, l.windowHeight);
    }

    @Override
    protected boolean onConfirmKey() {
        if (!ClientSessionFlowManager.isPending()) {
            ClientSessionFlowManager.sendAction(SessionActionPayload.Action.COMPLETE_SETUP);
        }
        return true;
    }
}
