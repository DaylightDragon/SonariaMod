package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;
import org.daylight.sonariaworld.common.network.payload.SessionFlowPayload;

import java.util.Locale;
import java.util.UUID;

/** Early front-end lobby: first creature slot, real storage-backed create/remove actions and Start. */
public final class MainMenuScreen extends AbstractSonariaMenuScreen {
    private boolean removeArmed;
    private UUID armedSlotId;
    private long removeArmedUntil;

    private record Layout(
        int margin,
        int badgeX, int badgeY, int badgeSize,
        int titleX, int titleY,
        int closeX, int closeY, int closeSize,
        int panelX, int panelY, int panelWidth, int panelHeight,
        int createX, int removeX, int buttonY,
        int createWidth, int removeWidth, int buttonHeight,
        int startX, int startWidth
    ) {
        static Layout of(int width, int height) {
            int margin = MenuTheme.margin(width, height);
            int badgeSize = Math.clamp(height / 13, 32, 44);
            int titleX = margin + badgeSize + 12;
            int titleY = margin - 2;
            int closeSize = Math.clamp(height / 15, 28, 38);
            int closeX = width - margin - closeSize;
            int closeY = margin;

            int panelX = margin;
            int panelWidth = Math.min(560, width - margin * 2);
            int panelY = margin + badgeSize + 12;
            int buttonHeight = height < 300 ? 38 : 46;
            int buttonY = height - margin - buttonHeight;
            int maxPanelHeight = Math.max(112, buttonY - 16 - panelY);
            int panelHeight = Math.min(204, maxPanelHeight);

            int total = width - margin * 2;
            int gap = 8;
            int startWidth = Math.clamp(total / 3, 138, 224);
            int leftAvailable = Math.max(226, total - startWidth - 24);
            int createWidth = Math.clamp(leftAvailable / 2, 114, 188);
            int removeWidth = Math.clamp(leftAvailable - createWidth - gap, 106, 170);
            int startX = width - margin - startWidth;
            int createX = margin;
            int removeX = createX + createWidth + gap;

            return new Layout(margin, margin, margin, badgeSize, titleX, titleY,
                closeX, closeY, closeSize,
                panelX, panelY, panelWidth, panelHeight,
                createX, removeX, buttonY, createWidth, removeWidth, buttonHeight,
                startX, startWidth);
        }
    }

    private void syncArmedState(SessionFlowPayload.SlotView slot) {
        if (!slot.present()) {
            removeArmed = false;
            armedSlotId = null;
            return;
        }
        if (!slot.id().equals(armedSlotId)) {
            armedSlotId = slot.id();
            removeArmed = false;
        }
        if (removeArmed && System.currentTimeMillis() > removeArmedUntil) {
            removeArmed = false;
        }
    }

    @Override
    protected void renderMenu(GuiGraphicsExtractor graphics) {
        SessionFlowPayload.SlotView slot = ClientSessionFlowManager.slot();
        syncArmedState(slot);
        Layout l = Layout.of(width, height);
        boolean pending = ClientSessionFlowManager.isPending();
        SessionActionPayload.Action pendingAction = ClientSessionFlowManager.pendingAction();

        // Header block.
        SetupPlaceholderScreen.drawBadge(graphics, font, l.badgeX, l.badgeY, l.badgeSize, "S");
        float titleScale = width >= 640 ? 2.35f : 1.95f;
        MenuTheme.shadowedScaledText(graphics, font, "SONARIA", l.titleX, l.titleY, titleScale,
            MenuTheme.TEXT, MenuTheme.HEADING_SHADOW, 3.0f, 4.0f);
        int titleH = Math.round(9 * titleScale);
        MenuTheme.shadowedScaledText(graphics, font, "CREATURE LOBBY", l.titleX,
            l.titleY + titleH + 4, 1.05f, MenuTheme.GOLD, 0xFF3C2508, 1.0f, 2.0f);

        boolean closeHovered = inside(graphics.mouseX(), graphics.mouseY(),
            l.closeX, l.closeY, l.closeSize, l.closeSize);
        MenuTheme.button(graphics, font, l.closeX, l.closeY, l.closeSize, l.closeSize,
            MenuTheme.RED_BUTTON, "X", l.closeSize >= 34 ? 1.6f : 1.35f, closeHovered, true);

        drawSlotCard(graphics, l, slot);

        String message = ClientSessionFlowManager.currentMessage();
        if (!message.isEmpty()) {
            int messageWidth = Math.max(120, l.startX - l.margin - 12);
            MenuTheme.textShadow(graphics, font, MenuTheme.ellipsize(font, message, messageWidth),
                l.margin, l.panelY + l.panelHeight + 5, MenuTheme.WARN, 0xFF3E2709);
        }

        // Create button.
        boolean createEnabled = !slot.present() && !pending;
        boolean createHovered = createEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.createX, l.buttonY, l.createWidth, l.buttonHeight);
        String createLabel = pendingAction == SessionActionPayload.Action.CREATE_CREATURE
            ? "CREATING..." : "CREATE LISSICEOUS";
        float createScale = l.createWidth < 142 ? 0.88f : 1.0f;
        MenuTheme.button(graphics, font, l.createX, l.buttonY, l.createWidth, l.buttonHeight,
            MenuTheme.BLUE_BUTTON, createLabel, createScale, createHovered, createEnabled);

        // Remove button with confirm step.
        boolean removeEnabled = slot.present() && !pending;
        boolean removeHovered = removeEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.removeX, l.buttonY, l.removeWidth, l.buttonHeight);
        String removeLabel = pendingAction == SessionActionPayload.Action.DELETE_CREATURE
            ? "REMOVING..." : (removeArmed ? "CONFIRM REMOVE" : "REMOVE INSTANCE");
        float removeScale = l.removeWidth < 128 ? 0.86f : 0.96f;
        MenuTheme.ButtonPalette removePalette = removeArmed ? MenuTheme.RED_BUTTON : MenuTheme.SLATE_BUTTON;
        MenuTheme.button(graphics, font, l.removeX, l.buttonY, l.removeWidth, l.buttonHeight,
            removePalette, removeLabel, removeScale, removeHovered, removeEnabled);

        // Primary green Start button.
        boolean startEnabled = slot.present() && !pending;
        boolean startHovered = startEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.startX, l.buttonY, l.startWidth, l.buttonHeight);
        String startLabel = pendingAction == SessionActionPayload.Action.START ? "STARTING..." : "START";
        float startScale = startLabel.length() > 7 ? 1.05f : 1.55f;
        MenuTheme.button(graphics, font, l.startX, l.buttonY, l.startWidth, l.buttonHeight,
            MenuTheme.GREEN_BUTTON, startLabel, startScale, startHovered, startEnabled);
    }

    private void drawSlotCard(GuiGraphicsExtractor graphics, Layout l, SessionFlowPayload.SlotView slot) {
        boolean occupied = slot.present();
        MenuTheme.panel(graphics, l.panelX, l.panelY, l.panelWidth, l.panelHeight, MenuTheme.PANEL, true);

        int pad = Math.clamp(l.panelWidth / 24, 16, 22);
        int left = l.panelX + pad;
        int right = l.panelX + l.panelWidth - pad;
        int top = l.panelY + pad - 2;

        // Slot badge + label + status chip.
        int badgeSize = l.panelHeight < 140 ? 26 : 30;
        SetupPlaceholderScreen.drawGoldBadge(graphics, font, left, top, badgeSize, "01");
        int headerX = left + badgeSize + 9;
        MenuTheme.shadowedScaledText(graphics, font, "SLOT 01", headerX, top + 3, 1.15f,
            MenuTheme.TEXT, MenuTheme.TEXT_SHADOW, 1.0f, 2.0f);
        MenuTheme.shadowedScaledText(graphics, font, "CREATURE INSTANCE", headerX, top + badgeSize - 8,
            0.9f, MenuTheme.MUTED, MenuTheme.TEXT_SHADOW, 1.0f, 1.0f);

        String statusText = occupied ? "ACTIVE" : "EMPTY";
        int chipWidth = Math.max(62, font.width(statusText) + 18);
        int chipX = right - chipWidth;
        int chipY = top + 2;
        drawStatusChip(graphics, chipX, chipY, chipWidth, 19, statusText, occupied);

        float titleScale = l.panelWidth >= 440 ? 1.85f : 1.5f;
        int contentTop = top + badgeSize + 9;
        if (occupied) {
            String species = slot.species().toUpperCase(Locale.ROOT);
            MenuTheme.shadowedScaledText(graphics, font, species, left, contentTop, titleScale,
                MenuTheme.TEXT, MenuTheme.HEADING_SHADOW, 2.0f, 3.0f);
            int titleH = Math.round(9 * titleScale);
            String shortId = slot.id().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            MenuTheme.textShadow(graphics, font, "INSTANCE #" + shortId, left, contentTop + titleH + 6,
                MenuTheme.MUTED, MenuTheme.TEXT_SHADOW);

            int glyphSpace = l.panelWidth >= 380 ? 136 : 0;
            int statsWidth = Math.max(118, right - left - glyphSpace);
            boolean compact = l.panelHeight < 168;
            int statsTop = contentTop + titleH + (compact ? 17 : 22);
            int statSpacing = compact ? 27 : 31;
            int barHeight = compact ? 9 : 11;
            drawStat(graphics, left, statsTop, statsWidth, barHeight, "VITAL",
                slot.health(), slot.maxHealth(), 0xFFE2525C, 0xFFFF9B95, 0xFF8D2932);
            drawStat(graphics, left, statsTop + statSpacing, statsWidth, barHeight, "STAMINA",
                slot.stamina(), slot.maxStamina(), 0xFFF0AE3F, 0xFFFFDF8F, 0xFF8D5517);

            if (glyphSpace > 0) {
                drawPreviewBox(graphics, right, l.panelY + l.panelHeight, l, occupied);
            }
        } else {
            MenuTheme.shadowedScaledText(graphics, font, "NO INSTANCE", left, contentTop, titleScale,
                MenuTheme.TEXT_SOFT, MenuTheme.HEADING_SHADOW, 2.0f, 3.0f);
            int titleH = Math.round(9 * titleScale);
            MenuTheme.textShadow(graphics, font, "Slot 01 is empty.", left, contentTop + titleH + 10,
                MenuTheme.MUTED, MenuTheme.TEXT_SHADOW);
            MenuTheme.textShadow(graphics, font, "Create a Lissiceous instance to continue.",
                left, contentTop + titleH + 23, MenuTheme.DIM, MenuTheme.TEXT_SHADOW);
            if (l.panelWidth >= 380) {
                drawPreviewBox(graphics, right, l.panelY + l.panelHeight, l, false);
            }
        }
    }

    private void drawPreviewBox(GuiGraphicsExtractor graphics, int right, int panelBottom, Layout l, boolean occupied) {
        int boxWidth = 116;
        int boxHeight = Math.min(116, Math.max(72, l.panelHeight - 34));
        int boxX = right - boxWidth;
        int boxY = l.panelY + (l.panelHeight - boxHeight) / 2 + 2;
        // Small chunky inset preview tile.
        MenuTheme.fullRect(graphics, boxX + 3, boxY + 4, boxWidth, boxHeight, 0x80000000);
        MenuTheme.fullRect(graphics, boxX, boxY, boxWidth, boxHeight, MenuTheme.OUTLINE);
        MenuTheme.fullRect(graphics, boxX + 2, boxY + 2, boxWidth - 4, boxHeight - 4, 0xFF121823);
        MenuTheme.checker(graphics, boxX + 2, boxY + 2, boxWidth - 4, boxHeight - 4, 0x0DFFFFFF);
        MenuTheme.fullRect(graphics, boxX + 2, boxY + 2, boxWidth - 4, 2, 0xFF4C586B);
        MenuTheme.fullRect(graphics, boxX + 2, boxY + boxHeight - 5, boxWidth - 4, 3, 0xFF090D14);
        int pixelSize = boxHeight >= 100 ? 4 : 3;
        PixelCreatureSprite.render(graphics, boxX + boxWidth / 2, boxY + boxHeight / 2, pixelSize, occupied);
    }

    private void drawStatusChip(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                                String text, boolean active) {
        MenuTheme.fullRect(graphics, x + 2, y + 3, width, height, MenuTheme.SHADOW);
        MenuTheme.fullRect(graphics, x, y, width, height, MenuTheme.OUTLINE);
        int fill = active ? 0xFF226B45 : 0xFF3C4554;
        int highlight = active ? 0xFF5BD68A : 0xFF6D7B90;
        MenuTheme.fullRect(graphics, x + 2, y + 2, width - 4, height - 4, fill);
        MenuTheme.fullRect(graphics, x + 2, y + 2, width - 4, 2, highlight);
        MenuTheme.fullRect(graphics, x + 2, y + height - 4, width - 4, 2, active ? 0xFF104027 : 0xFF222832);
        float scale = 1.0f;
        int tw = Math.round(font.width(text) * scale);
        MenuTheme.shadowedScaledText(graphics, font, text,
            x + (width - tw) / 2.0f, y + (height - 9) / 2.0f + 0.5f, scale,
            MenuTheme.TEXT, active ? 0xFF0D2B1B : MenuTheme.TEXT_SHADOW, 1.0f, 1.5f);
    }

    private void drawStat(GuiGraphicsExtractor graphics, int x, int y, int width, int barHeight,
                          String label, int value, int max,
                          int fill, int highlight, int shadow) {
        // Small pixel icon square.
        MenuTheme.fullRect(graphics, x, y + 1, 8, 8, MenuTheme.OUTLINE);
        MenuTheme.fullRect(graphics, x + 1, y + 2, 6, 6, fill);
        MenuTheme.fullRect(graphics, x + 1, y + 2, 6, 2, highlight);

        MenuTheme.shadowedScaledText(graphics, font, label, x + 13, y, 0.95f,
            MenuTheme.TEXT, MenuTheme.TEXT_SHADOW, 1.0f, 1.5f);
        String valueText = max > 0 ? value + " / " + max : "--";
        int valueWidth = Math.round(font.width(valueText) * 0.95f);
        MenuTheme.shadowedScaledText(graphics, font, valueText, x + width - valueWidth, y, 0.95f,
            MenuTheme.TEXT, MenuTheme.TEXT_SHADOW, 1.0f, 1.5f);

        int barY = y + 13;
        int barWidth = Math.max(60, Math.min(width, 220));
        drawPixelBar(graphics, x, barY, barWidth, barHeight, max > 0 ? value / (float) max : 0.0f,
            fill, highlight, shadow);
    }

    private void drawPixelBar(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
                              float ratio, int fill, int highlight, int shadow) {
        MenuTheme.fullRect(graphics, x + 2, y + 3, width, height, 0x80000000);
        MenuTheme.fullRect(graphics, x, y, width, height, MenuTheme.OUTLINE);
        int ix = x + 2;
        int iy = y + 2;
        int iw = width - 4;
        int ih = height - 4;
        MenuTheme.fullRect(graphics, ix, iy, iw, ih, 0xFF0B1018);
        MenuTheme.fullRect(graphics, ix, iy, iw, 1, 0x55000000);
        float clamped = Math.clamp(ratio, 0.0f, 1.0f);
        int fillWidth = Math.round(iw * clamped);
        if (fillWidth > 0) {
            MenuTheme.fullRect(graphics, ix, iy, fillWidth, ih, fill);
            MenuTheme.fullRect(graphics, ix, iy, fillWidth, Math.min(2, ih), highlight);
            MenuTheme.fullRect(graphics, ix, iy + ih - Math.min(2, ih), fillWidth, Math.min(2, ih), shadow);
        }
        // Pixel segment ticks like the event UI bars.
        for (int seg = 12; seg < iw; seg += 12) {
            MenuTheme.fullRect(graphics, ix + seg, iy, 1, ih, 0x33000000);
        }
    }

    @Override
    protected boolean handleClick(double mouseX, double mouseY) {
        SessionFlowPayload.SlotView slot = ClientSessionFlowManager.slot();
        syncArmedState(slot);
        Layout l = Layout.of(width, height);
        boolean pending = ClientSessionFlowManager.isPending();

        if (inside(mouseX, mouseY, l.closeX, l.closeY, l.closeSize, l.closeSize)) {
            ClientSessionFlowManager.disconnect();
            return true;
        }
        if (inside(mouseX, mouseY, l.startX, l.buttonY, l.startWidth, l.buttonHeight)) {
            if (slot.present() && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.START);
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.createX, l.buttonY, l.createWidth, l.buttonHeight)) {
            if (!slot.present() && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.CREATE_CREATURE);
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.removeX, l.buttonY, l.removeWidth, l.buttonHeight)) {
            if (slot.present() && !pending) {
                if (!removeArmed) {
                    removeArmed = true;
                    removeArmedUntil = System.currentTimeMillis() + 4000L;
                } else {
                    removeArmed = false;
                    ClientSessionFlowManager.sendAction(SessionActionPayload.Action.DELETE_CREATURE);
                }
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.panelX, l.panelY, l.panelWidth, l.panelHeight)) {
            removeArmed = false;
            return true;
        }
        return false;
    }

    @Override
    protected boolean onConfirmKey() {
        SessionFlowPayload.SlotView slot = ClientSessionFlowManager.slot();
        if (slot.present() && !ClientSessionFlowManager.isPending()) {
            ClientSessionFlowManager.sendAction(SessionActionPayload.Action.START);
            return true;
        }
        return false;
    }
}
