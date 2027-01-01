package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;

import java.util.List;

/**
 * Placeholder step for the future multi-screen first-run setup flow, using the same free-floating
 * reference style as the lobby: brand wordmark on the backdrop, one compact content card, a
 * detached primary button row and a bottom status chip.
 */
public final class SetupPlaceholderScreen extends AbstractSonariaMenuScreen {
    private static final int TOP_ROW_HEIGHT = 20;
    private static final int VERSION_CHIP_WIDTH = 56;

    private record Layout(
        int topY, int versionX, int closeX, int closeY, int closeSize,
        int cardX, int cardY, int cardWidth, int cardHeight,
        int continueX, int continueY, int continueWidth, int continueHeight,
        int statusY
    ) {
        static Layout of(int width, int height) {
            int margin = MenuTheme.margin(width, height);
            int topY = margin;

            int closeSize = 20;
            int closeX = width - margin - closeSize;
            int closeY = topY;
            int versionX = closeX - 6 - VERSION_CHIP_WIDTH;

            int cardW = Math.clamp(Math.round(width * 0.44f), 270, 420);
            cardW = Math.min(cardW, width - margin * 2);
            int cardH = Math.clamp(Math.round(height * 0.40f), 118, 150);
            int buttonH = 24;
            int buttonW = Math.clamp(Math.round(cardW * 0.38f), 108, 156);

            int topLimit = topY + TOP_ROW_HEIGHT + 8;
            int statusY = height - margin - MenuTheme.chipHeight();
            int bottomLimit = statusY - 4;
            int groupH = cardH + 10 + buttonH;
            int area = Math.max(80, bottomLimit - topLimit);
            if (groupH > area) {
                cardH = Math.max(100, area - 10 - buttonH);
            }
            int cardX = (width - cardW) / 2;
            int cardY = topLimit + Math.max(0, (area - (cardH + 10 + buttonH)) / 2);
            int continueX = width / 2 - buttonW / 2;
            int continueY = cardY + cardH + 10;
            return new Layout(topY, versionX, closeX, closeY, closeSize,
                cardX, cardY, cardW, cardH,
                continueX, continueY, buttonW, buttonH, statusY);
        }
    }

    @Override
    protected void renderMenu(GuiGraphicsExtractor graphics) {
        Layout l = Layout.of(width, height);
        boolean pending = ClientSessionFlowManager.isPending();
        int margin = MenuTheme.margin(width, height);
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();

        // Top bar directly on the backdrop.
        MenuTheme.brand(graphics, font, margin + 1, l.topY + 2, "SETUP");
        MenuTheme.chipAt(graphics, font, "MC 26.4", l.versionX, l.topY + 2, MenuTheme.MUTED);
        boolean closeHovered = inside(mouseX, mouseY, l.closeX, l.closeY, l.closeSize, l.closeSize);
        MenuTheme.iconButton(graphics, font, l.closeX, l.closeY, l.closeSize, "x", closeHovered);

        // Compact frosted content card (no full-screen window).
        MenuTheme.panel(graphics, l.cardX, l.cardY, l.cardWidth, l.cardHeight, MenuTheme.CARD_BG);
        int pad = 12;
        int innerX = l.cardX + pad;
        int innerW = l.cardWidth - pad * 2;

        MenuTheme.text(graphics, font, "FIRST-RUN SETUP", innerX, l.cardY + 10, MenuTheme.BLUE);
        MenuTheme.textRight(graphics, font, "STEP 01 / 01", innerX + innerW, l.cardY + 10, MenuTheme.DIM);
        MenuTheme.scaledTextShadow(graphics, font, "World configuration", innerX, l.cardY + 24,
            1.3f, MenuTheme.TEXT);

        int descY = l.cardY + 43;
        int maxLines = l.cardHeight >= 116 ? 2 : 1;
        List<String> lines = MenuTheme.wrapLines(font,
            "This world is not configured yet. Setup options will be added here later.",
            innerW, maxLines);
        for (int i = 0; i < lines.size(); i++) {
            MenuTheme.text(graphics, font, lines.get(i), innerX, descY + i * 10, MenuTheme.MUTED);
        }

        // Metadata strip inside the card.
        int metaH = 20;
        int metaY = l.cardY + l.cardHeight - pad + 2 - metaH;
        MenuTheme.inset(graphics, innerX, metaY, innerW, metaH, MenuTheme.OUTLINE, MenuTheme.INSET_BG);
        int col = innerW / 3;
        int metaTextY = metaY + (metaH - 8) / 2 + 1;
        drawMeta(graphics, innerX + 8, metaTextY, "TYPE", "LOCAL", MenuTheme.TEXT_SOFT);
        drawMeta(graphics, innerX + col + 8, metaTextY, "STEP", "01/01", MenuTheme.TEXT_SOFT);
        drawMeta(graphics, innerX + col * 2 + 8, metaTextY, "STATUS",
            pending ? "SAVING" : "READY", pending ? MenuTheme.BLUE : MenuTheme.GREEN);

        // Detached primary action row below the card.
        boolean hovered = !pending && inside(mouseX, mouseY,
            l.continueX, l.continueY, l.continueWidth, l.continueHeight);
        MenuTheme.button(graphics, font, l.continueX, l.continueY, l.continueWidth, l.continueHeight,
            MenuTheme.ButtonKind.PRIMARY, pending ? "Saving..." : "Continue", hovered, !pending);

        String message = ClientSessionFlowManager.currentMessage();
        if (!message.isEmpty()) {
            String shown = MenuTheme.ellipsize(font, message, Math.max(90, width - margin * 2 - 24));
            MenuTheme.statusChip(graphics, font, shown, width / 2, l.statusY, MenuTheme.AMBER);
        }
    }

    private void drawMeta(GuiGraphicsExtractor graphics, int x, int y, String label, String value,
                          int valueColor) {
        MenuTheme.text(graphics, font, label, x, y, MenuTheme.DIM);
        int labelWidth = font.width(label);
        MenuTheme.text(graphics, font, value, x + labelWidth + 5, y, valueColor);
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
        return inside(mouseX, mouseY, l.cardX, l.cardY, l.cardWidth, l.cardHeight);
    }

    @Override
    protected boolean onConfirmKey() {
        if (!ClientSessionFlowManager.isPending()) {
            ClientSessionFlowManager.sendAction(SessionActionPayload.Action.COMPLETE_SETUP);
        }
        return true;
    }
}
