package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;

/** Placeholder step for the future multi-screen first-run setup flow. */
public final class SetupPlaceholderScreen extends AbstractSonariaMenuScreen {
    @Override
    protected void renderMenu(GuiGraphicsExtractor graphics) {
        int margin = MenuTheme.margin(width, height);
        int panelWidth = Math.min(540, width - margin * 2);
        int panelHeight = Math.min(254, height - margin * 2);
        int panelX = (width - panelWidth) / 2;
        int panelY = (height - panelHeight) / 2;
        int pad = Math.clamp(panelWidth / 22, 18, 28);

        int buttonWidth = Math.clamp(panelWidth / 4, 120, 168);
        int buttonHeight = 36;
        int buttonX = panelX + panelWidth - pad - buttonWidth;
        int buttonY = panelY + panelHeight - pad - buttonHeight + 2;
        int disconnectWidth = 108;
        int disconnectHeight = 24;
        int disconnectX = width - margin - disconnectWidth;
        int disconnectY = margin;

        MenuTheme.panel(graphics, panelX, panelY, panelWidth, panelHeight, 12, 12,
            MenuTheme.PANEL, MenuTheme.BORDER);

        // Accent slash on the left edge.
        graphics.fill(panelX + 1, panelY + 28, panelX + 3, panelY + panelHeight - 28, MenuTheme.CYAN);

        int left = panelX + pad;
        int top = panelY + pad;
        MenuTheme.spacedText(graphics, font, "SONARIA / SETUP", left, top, MenuTheme.CYAN, 1);
        String step = "STEP 01 / 01";
        int stepWidth = MenuTheme.spacedWidth(font, step, 1);
        MenuTheme.spacedText(graphics, font, step, panelX + panelWidth - pad - stepWidth, top, MenuTheme.DIM, 1);
        graphics.horizontalLine(left, panelX + panelWidth - pad, top + 14, MenuTheme.withAlpha(MenuTheme.BORDER, 0x66));

        float titleScale = panelWidth >= 480 ? 1.75f : 1.45f;
        MenuTheme.scaledText(graphics, font, "WORLD CONFIGURATION", left, top + 30, titleScale, MenuTheme.TEXT);

        int bodyY = top + 30 + Math.round(9 * titleScale) + 14;
        MenuTheme.text(graphics, font,
            "This world has not been configured yet.", left, bodyY, MenuTheme.TEXT_SOFT);
        MenuTheme.text(graphics, font,
            "Later this sequence will host multiple setup screens.", left, bodyY + 12, MenuTheme.MUTED);
        MenuTheme.text(graphics, font,
            "For now, continue to the creature lobby.", left, bodyY + 24, MenuTheme.MUTED);

        if (panelHeight >= 230) {
            int hintY = panelY + panelHeight - pad - 40;
            MenuTheme.spacedText(graphics, font, "PLACEHOLDER STEP / 01", left, hintY, MenuTheme.DIM, 1);
        }

        String message = ClientSessionFlowManager.currentMessage();
        if (!message.isEmpty()) {
            int msgY = buttonY - 16;
            MenuTheme.text(graphics, font,
                MenuTheme.ellipsize(font, message, panelWidth - pad * 2 - 8),
                left, msgY, MenuTheme.WARN);
        }

        boolean pending = ClientSessionFlowManager.isPending();
        boolean continueHovered = !pending && inside(graphics.mouseX(), graphics.mouseY(),
            buttonX, buttonY, buttonWidth, buttonHeight);
        int fill = pending ? MenuTheme.GREEN_DISABLED
            : (continueHovered ? MenuTheme.GREEN_HOVER : MenuTheme.GREEN);
        MenuTheme.fillCut(graphics, buttonX, buttonY, buttonWidth, buttonHeight, 7, 7, fill);
        String continueLabel = pending ? "SAVING..." : "CONTINUE";
        int labelColor = pending ? MenuTheme.DIM : MenuTheme.GREEN_DARK;
        int labelWidth = Math.round(font.width(continueLabel) * 1.25f);
        MenuTheme.scaledText(graphics, font, continueLabel,
            buttonX + (buttonWidth - labelWidth) / 2.0f,
            buttonY + (buttonHeight - 9 * 1.25f) / 2.0f + 0.5f,
            1.25f, labelColor);

        boolean disconnectHovered = inside(graphics.mouseX(), graphics.mouseY(),
            disconnectX, disconnectY, disconnectWidth, disconnectHeight);
        MenuTheme.panel(graphics, disconnectX, disconnectY, disconnectWidth, disconnectHeight, 4, 4,
            disconnectHovered ? MenuTheme.PANEL_HOVER : MenuTheme.PANEL_SOFT,
            disconnectHovered ? MenuTheme.BORDER : MenuTheme.BORDER_SOFT);
        MenuTheme.spacedText(graphics, font, "DISCONNECT",
            disconnectX + (disconnectWidth - MenuTheme.spacedWidth(font, "DISCONNECT", 1)) / 2,
            disconnectY + 8, disconnectHovered ? MenuTheme.TEXT : MenuTheme.MUTED, 1);
    }

    @Override
    protected boolean handleClick(double mouseX, double mouseY) {
        int margin = MenuTheme.margin(width, height);
        int panelWidth = Math.min(540, width - margin * 2);
        int panelHeight = Math.min(254, height - margin * 2);
        int panelX = (width - panelWidth) / 2;
        int panelY = (height - panelHeight) / 2;
        int pad = Math.clamp(panelWidth / 22, 18, 28);
        int buttonWidth = Math.clamp(panelWidth / 4, 120, 168);
        int buttonHeight = 36;
        int buttonX = panelX + panelWidth - pad - buttonWidth;
        int buttonY = panelY + panelHeight - pad - buttonHeight + 2;
        int disconnectWidth = 108;
        int disconnectHeight = 24;
        int disconnectX = width - margin - disconnectWidth;
        int disconnectY = margin;

        if (inside(mouseX, mouseY, buttonX, buttonY, buttonWidth, buttonHeight)) {
            if (!ClientSessionFlowManager.isPending()) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.COMPLETE_SETUP);
            }
            return true;
        }
        if (inside(mouseX, mouseY, disconnectX, disconnectY, disconnectWidth, disconnectHeight)) {
            ClientSessionFlowManager.disconnect();
            return true;
        }
        return inside(mouseX, mouseY, panelX, panelY, panelWidth, panelHeight);
    }

    @Override
    protected boolean onConfirmKey() {
        if (!ClientSessionFlowManager.isPending()) {
            ClientSessionFlowManager.sendAction(SessionActionPayload.Action.COMPLETE_SETUP);
        }
        return true;
    }
}
