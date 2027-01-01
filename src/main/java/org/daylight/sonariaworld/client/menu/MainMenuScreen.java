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
        int panelX, int panelY, int panelWidth, int panelHeight,
        int createX, int createY, int createWidth,
        int removeX, int removeWidth,
        int startX, int startWidth,
        int buttonY, int buttonHeight,
        int disconnectX, int disconnectY, int disconnectWidth, int disconnectHeight
    ) {
    }

    private Layout layout(int screenWidth, int screenHeight) {
        int margin = MenuTheme.margin(screenWidth, screenHeight);
        float titleScale = screenWidth >= 640 ? 2.25f : 1.85f;
        int titleHeight = Math.round(9 * titleScale);
        int bottomHeight = screenHeight < 300 ? 36 : 42;
        int bottomY = screenHeight - margin - bottomHeight;
        int panelY = margin + titleHeight + 30;
        int panelX = margin;
        int panelWidth = Math.min(520, screenWidth - margin * 2);
        int maxPanelHeight = Math.max(108, bottomY - 18 - panelY);
        int panelHeight = Math.min(186, maxPanelHeight);

        int total = screenWidth - margin * 2;
        int gap = 8;
        int startWidth = Math.clamp(total / 3, 136, 220);
        int leftAvailable = Math.max(220, total - startWidth - 24);
        int createWidth = Math.clamp(leftAvailable / 2, 112, 182);
        int removeWidth = Math.clamp(leftAvailable - createWidth - gap, 104, 168);
        int startX = screenWidth - margin - startWidth;
        int createX = margin;
        int removeX = createX + createWidth + gap;

        int disconnectWidth = 108;
        int disconnectHeight = 24;
        int disconnectX = screenWidth - margin - disconnectWidth;
        int disconnectY = margin;

        return new Layout(
            margin,
            panelX, panelY, panelWidth, panelHeight,
            createX, bottomY, createWidth,
            removeX, removeWidth,
            startX, startWidth,
            bottomY, bottomHeight,
            disconnectX, disconnectY, disconnectWidth, disconnectHeight
        );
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
        Layout l = layout(width, height);
        boolean pending = ClientSessionFlowManager.isPending();
        SessionActionPayload.Action pendingAction = ClientSessionFlowManager.pendingAction();

        // Brand block.
        float titleScale = width >= 640 ? 2.25f : 1.85f;
        MenuTheme.scaledText(graphics, font, "SONARIA", l.margin, l.margin - 3, titleScale, MenuTheme.TEXT);
        int titleHeight = Math.round(9 * titleScale);
        MenuTheme.spacedText(graphics, font, "CREATURE LOBBY", l.margin, l.margin + titleHeight + 3, MenuTheme.CYAN, 1);
        graphics.fill(l.margin, l.margin + titleHeight + 14, l.margin + 74, l.margin + titleHeight + 15, MenuTheme.CYAN);

        // Disconnect ghost button top-right.
        boolean disconnectHovered = inside(graphics.mouseX(), graphics.mouseY(),
            l.disconnectX, l.disconnectY, l.disconnectWidth, l.disconnectHeight);
        MenuTheme.panel(graphics, l.disconnectX, l.disconnectY, l.disconnectWidth, l.disconnectHeight, 4, 4,
            disconnectHovered ? MenuTheme.PANEL_HOVER : MenuTheme.PANEL_SOFT,
            disconnectHovered ? MenuTheme.BORDER : MenuTheme.BORDER_SOFT);
        MenuTheme.spacedText(graphics, font, "DISCONNECT",
            l.disconnectX + (l.disconnectWidth - MenuTheme.spacedWidth(font, "DISCONNECT", 1)) / 2,
            l.disconnectY + 8, disconnectHovered ? MenuTheme.TEXT : MenuTheme.MUTED, 1);

        drawSlotCard(graphics, l, slot);

        // Large quiet typographic anchor on wide screens (asymmetric right side).
        int rightSpaceStart = l.panelX + l.panelWidth + l.margin;
        if (width - l.margin - rightSpaceStart > 140) {
            String giant = "01";
            float giantScale = Math.min(3.8f, height / 115.0f);
            int giantWidth = Math.round(font.width(giant) * giantScale);
            int giantX = width - l.margin - giantWidth;
            int giantY = l.panelY + 6;
            MenuTheme.scaledText(graphics, font, giant, giantX, giantY, giantScale,
                MenuTheme.withAlpha(MenuTheme.TEXT, 0x22));
            int lineY = giantY + Math.round(9 * giantScale) + 10;
            graphics.fill(rightSpaceStart, lineY, width - l.margin, lineY + 1,
                MenuTheme.withAlpha(MenuTheme.BORDER, 0x55));
            MenuTheme.spacedText(graphics, font, "LOBBY / ACTIVE RECORD",
                rightSpaceStart, lineY + 8, MenuTheme.withAlpha(MenuTheme.CYAN_SOFT, 0xBB), 1);
            MenuTheme.text(graphics, font, "A stored creature instance anchors your position.",
                rightSpaceStart, lineY + 22, MenuTheme.withAlpha(MenuTheme.MUTED, 0xCC));
        }

        String message = ClientSessionFlowManager.currentMessage();
        if (!message.isEmpty()) {
            int messageWidth = Math.max(120, l.startX - l.margin - 12);
            MenuTheme.text(graphics, font, MenuTheme.ellipsize(font, message, messageWidth),
                l.margin, l.panelY + l.panelHeight + 5, MenuTheme.WARN);
        }

        // Create button (slot interaction).
        boolean createEnabled = !slot.present() && !pending;
        boolean createHovered = createEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.createX, l.createY, l.createWidth, l.buttonHeight);
        MenuTheme.panel(graphics, l.createX, l.createY, l.createWidth, l.buttonHeight, 6, 6,
            createHovered ? 0xE8182B3A : MenuTheme.PANEL,
            createHovered ? MenuTheme.CYAN : (createEnabled ? MenuTheme.BORDER : MenuTheme.BORDER_SOFT));
        String createLabel = pendingAction == SessionActionPayload.Action.CREATE_CREATURE
            ? "CREATING..." : "CREATE LISSICEOUS";
        int createColor = createEnabled ? (createHovered ? MenuTheme.CYAN : MenuTheme.TEXT_SOFT) : MenuTheme.DIM;
        drawButtonLabel(graphics, createLabel, l.createX, l.createY, l.createWidth, l.buttonHeight, createColor, 1.0f);

        // Remove button with confirm step.
        boolean removeEnabled = slot.present() && !pending;
        boolean removeHovered = removeEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.removeX, l.createY, l.removeWidth, l.buttonHeight);
        int removeBorder = !removeEnabled ? MenuTheme.BORDER_SOFT
            : (removeArmed ? MenuTheme.WARN : (removeHovered ? MenuTheme.BORDER : MenuTheme.BORDER_SOFT));
        MenuTheme.panel(graphics, l.removeX, l.createY, l.removeWidth, l.buttonHeight, 6, 6,
            removeHovered ? MenuTheme.PANEL_HOVER : MenuTheme.PANEL, removeBorder);
        String removeLabel = pendingAction == SessionActionPayload.Action.DELETE_CREATURE
            ? "REMOVING..." : (removeArmed ? "CONFIRM REMOVE" : "REMOVE INSTANCE");
        int removeColor = !removeEnabled ? MenuTheme.DIM
            : (removeArmed ? MenuTheme.WARN : (removeHovered ? MenuTheme.TEXT : MenuTheme.MUTED));
        drawButtonLabel(graphics, removeLabel, l.removeX, l.createY, l.removeWidth, l.buttonHeight, removeColor, 0.95f);

        // Primary green Start button.
        boolean startEnabled = slot.present() && !pending;
        boolean startHovered = startEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.startX, l.buttonY, l.startWidth, l.buttonHeight);
        int startFill = !startEnabled ? MenuTheme.GREEN_DISABLED
            : (startHovered ? MenuTheme.GREEN_HOVER : MenuTheme.GREEN);
        MenuTheme.fillCut(graphics, l.startX, l.buttonY, l.startWidth, l.buttonHeight, 8, 8, startFill);
        graphics.fill(l.startX + 1, l.buttonY + 1, l.startX + 2, l.buttonY + l.buttonHeight - 8,
            MenuTheme.withAlpha(0xFFFFFFFF, startEnabled ? 0x55 : 0x18));
        String startLabel = pendingAction == SessionActionPayload.Action.START ? "STARTING..." : "START";
        int startColor = startEnabled ? MenuTheme.GREEN_DARK : MenuTheme.DIM;
        float startScale = startLabel.length() > 7 ? 1.1f : 1.45f;
        int startLabelWidth = Math.round(font.width(startLabel) * startScale);
        MenuTheme.scaledText(graphics, font, startLabel,
            l.startX + (l.startWidth - startLabelWidth) / 2.0f - (startEnabled ? 12 : 0),
            l.buttonY + (l.buttonHeight - 9 * startScale) / 2.0f,
            startScale, startColor);
        if (startEnabled) {
            String enter = "ENTER";
            int hintW = MenuTheme.spacedWidth(font, enter, 1);
            MenuTheme.spacedText(graphics, font, enter,
                l.startX + l.startWidth - hintW - 14, l.buttonY + l.buttonHeight - 14,
                MenuTheme.withAlpha(MenuTheme.GREEN_DARK, 0xB8), 1);
        }
    }

    private void drawButtonLabel(GuiGraphicsExtractor graphics, String label,
                                 int x, int y, int width, int height, int color, float scale) {
        int labelWidth = Math.round(font.width(label) * scale);
        float tx = x + (width - labelWidth) / 2.0f;
        float ty = y + (height - 9 * scale) / 2.0f + 0.5f;
        if (scale == 1.0f) {
            MenuTheme.text(graphics, font, label, Math.round(tx), Math.round(ty), color);
        } else {
            MenuTheme.scaledText(graphics, font, label, tx, ty, scale, color);
        }
    }

    private void drawSlotCard(GuiGraphicsExtractor graphics, Layout l, SessionFlowPayload.SlotView slot) {
        boolean occupied = slot.present();
        MenuTheme.panel(graphics, l.panelX, l.panelY, l.panelWidth, l.panelHeight, 14, 14,
            MenuTheme.PANEL, MenuTheme.BORDER);
        graphics.fill(l.panelX + 1, l.panelY + 26, l.panelX + 3, l.panelY + l.panelHeight - 26,
            occupied ? MenuTheme.GREEN : MenuTheme.withAlpha(MenuTheme.CYAN, 0x88));

        int pad = Math.clamp(l.panelWidth / 24, 14, 22);
        int left = l.panelX + pad;
        int top = l.panelY + Math.max(10, pad - 4);
        int right = l.panelX + l.panelWidth - pad;

        MenuTheme.spacedText(graphics, font, "SLOT 01", left, top, MenuTheme.CYAN, 1);
        String chip = occupied ? "ACTIVE" : "EMPTY";
        int chipWidth = MenuTheme.spacedWidth(font, chip, 1) + 14;
        int chipX = right - chipWidth;
        int chipY = top - 3;
        MenuTheme.fillCut(graphics, chipX, chipY, chipWidth, 15, 3, 3,
            occupied ? MenuTheme.withAlpha(MenuTheme.GREEN, 0x33) : MenuTheme.withAlpha(MenuTheme.MUTED, 0x22));
        MenuTheme.spacedText(graphics, font, chip, chipX + 7, chipY + 3,
            occupied ? MenuTheme.GREEN : MenuTheme.MUTED, 1);

        float titleScale = l.panelWidth >= 400 ? 1.45f : 1.25f;
        int titleY = top + 18;
        if (occupied) {
            String species = slot.species().toUpperCase(Locale.ROOT);
            MenuTheme.scaledText(graphics, font, species, left, titleY, titleScale, MenuTheme.TEXT);
            int speciesHeight = Math.round(9 * titleScale);
            String shortId = slot.id().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            MenuTheme.spacedText(graphics, font, "INSTANCE " + shortId,
                left, titleY + speciesHeight + 4, MenuTheme.DIM, 1);

            int glyphSpace = l.panelWidth >= 360 ? 118 : 0;
            int statsWidth = Math.max(104, right - left - glyphSpace);
            int statsTop = titleY + speciesHeight + 21;
            drawStat(graphics, left, statsTop, statsWidth, "VITAL", slot.health(), slot.maxHealth(),
                MenuTheme.CYAN, 0xFF6EC7DD);
            drawStat(graphics, left, statsTop + 25, statsWidth, "STAMINA", slot.stamina(), slot.maxStamina(),
                MenuTheme.GREEN, 0xFF58C99A);

            if (glyphSpace > 0) {
                int dividerX = right - glyphSpace + 6;
                graphics.fill(dividerX, top + 18, dividerX + 1, l.panelY + l.panelHeight - 14,
                    MenuTheme.withAlpha(MenuTheme.BORDER, 0x55));
                int cx = right - 54;
                int cy = l.panelY + l.panelHeight / 2 + 4;
                float glyphScale = Math.clamp((l.panelHeight - 34) / 155.0f, 0.42f, 0.78f);
                drawCreatureGlyph(graphics, cx, cy, glyphScale, MenuTheme.withAlpha(MenuTheme.CYAN, 0xE0), true);
            }
        } else {
            MenuTheme.scaledText(graphics, font, "NO INSTANCE", left, titleY, titleScale, MenuTheme.TEXT_SOFT);
            int titleH = Math.round(9 * titleScale);
            MenuTheme.text(graphics, font, "Slot 01 is empty. Create a Lissiceous instance.",
                left, titleY + titleH + 10, MenuTheme.MUTED);
            MenuTheme.text(graphics, font, "The stored instance provides position and appearance.",
                left, titleY + titleH + 22, MenuTheme.DIM);
            if (l.panelWidth >= 360) {
                int cx = right - 54;
                int cy = l.panelY + l.panelHeight / 2 + 4;
                float glyphScale = Math.clamp((l.panelHeight - 34) / 155.0f, 0.42f, 0.78f);
                drawCreatureGlyph(graphics, cx, cy, glyphScale, MenuTheme.withAlpha(MenuTheme.DIM, 0xCC), false);
            }
        }
    }

    private void drawStat(GuiGraphicsExtractor graphics, int x, int y, int width,
                          String label, int value, int max, int labelColor, int barColor) {
        MenuTheme.spacedText(graphics, font, label, x, y, labelColor, 1);
        String valueText = max > 0 ? value + " / " + max : "--";
        int valueWidth = font.width(valueText);
        int valueX = x + width - valueWidth;
        if (valueX > x + MenuTheme.spacedWidth(font, label, 1) + 6) {
            MenuTheme.text(graphics, font, valueText, valueX, y - 1, MenuTheme.TEXT_SOFT);
        }
        int barY = y + 11;
        int barWidth = Math.max(42, Math.min(width, 180));
        graphics.fill(x, barY, x + barWidth, barY + 4, MenuTheme.TRACK);
        if (max > 0) {
            float ratio = Math.clamp(value / (float) max, 0.0f, 1.0f);
            int fillWidth = Math.round((barWidth - 2) * ratio);
            if (fillWidth > 0) {
                graphics.fill(x + 1, barY + 1, x + 1 + fillWidth, barY + 3, barColor);
            }
        }
    }

    private void drawCreatureGlyph(GuiGraphicsExtractor graphics, int cx, int cy, float scale, int color, boolean occupied) {
        int bright = color;
        int mid = MenuTheme.withAlpha(color, occupied ? 0xB8 : 0x66);
        int dim = MenuTheme.withAlpha(color, occupied ? 0x80 : 0x55);
        int light = MenuTheme.withAlpha(MenuTheme.TEXT, occupied ? 0xD8 : 0x55);
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(cx, cy);
            graphics.pose().scale(scale, scale);
            if (!occupied) {
                // Restrained angular slot frame for an empty card.
                drawRotatedBar(graphics, 0, 0, 78, 2, 45, dim);
                drawRotatedBar(graphics, 0, 0, 78, 2, -45, dim);
                drawRotatedBar(graphics, 0, 0, 44, 2, 45, mid);
                drawRotatedBar(graphics, 0, 0, 44, 2, -45, mid);
                drawRotatedBar(graphics, 0, 0, 18, 2, 0, mid);
                drawRotatedBar(graphics, 0, 0, 2, 18, 0, mid);
            } else {
                // Stylised angular saurian profile (tail -> body -> neck -> head -> snout).
                // Tail segments (behind body).
                drawRotatedBar(graphics, -78, 24, 24, 2.6f, 22, dim);
                drawRotatedBar(graphics, -58, 19, 28, 4.2f, 18, dim);
                drawRotatedBar(graphics, -36, 11, 32, 7, 13, mid);
                // Hind/front legs with small feet.
                drawRotatedBar(graphics, -19, 17, 7, 20, -18, dim);
                drawRotatedBar(graphics, -24, 26, 11, 4, 4, dim);
                drawRotatedBar(graphics, 10, 16, 6, 18, -12, dim);
                drawRotatedBar(graphics, 7, 24, 12, 4, 4, dim);
                // Dorsal fins/wing plates.
                drawRotatedBar(graphics, -22, -4, 24, 4, -38, dim);
                drawRotatedBar(graphics, -7, -10, 30, 5, -28, mid);
                // Torso and hips.
                drawRotatedBar(graphics, -4, 2, 44, 15, -10, bright);
                drawRotatedBar(graphics, -24, 7, 26, 10, -4, bright);
                drawRotatedBar(graphics, -4, 7, 28, 2, -10, light);
                // Neck, head, snout and crest.
                drawRotatedBar(graphics, 23, -5, 25, 11, -30, bright);
                drawRotatedBar(graphics, 40, -15, 22, 10, -22, bright);
                drawRotatedBar(graphics, 51, -20, 14, 6, -22, mid);
                drawRotatedBar(graphics, 58, -22, 6, 5, -22, bright);
                drawRotatedBar(graphics, 34, -22, 15, 3, -52, dim);
                // Eye slit.
                drawRotatedBar(graphics, 44, -16, 3.6f, 2.2f, -22, MenuTheme.withAlpha(MenuTheme.GREEN_DARK, 0xF0));
                // Small highlight plate on the head.
                drawRotatedBar(graphics, 47, -18, 7, 1.4f, -22, light);
            }
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private static void drawRotatedBar(GuiGraphicsExtractor graphics,
                                       float x, float y, float width, float height,
                                       float angleDegrees, int color) {
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(x, y);
            graphics.pose().rotate((float) Math.toRadians(angleDegrees));
            int x0 = Math.round(-width / 2.0f);
            int y0 = Math.round(-height / 2.0f);
            int x1 = Math.round(width / 2.0f);
            int y1 = Math.round(height / 2.0f);
            graphics.fill(x0, y0, Math.max(x1, x0 + 1), Math.max(y1, y0 + 1), color);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    @Override
    protected boolean handleClick(double mouseX, double mouseY) {
        SessionFlowPayload.SlotView slot = ClientSessionFlowManager.slot();
        syncArmedState(slot);
        Layout l = layout(width, height);
        boolean pending = ClientSessionFlowManager.isPending();

        if (inside(mouseX, mouseY, l.disconnectX, l.disconnectY, l.disconnectWidth, l.disconnectHeight)) {
            ClientSessionFlowManager.disconnect();
            return true;
        }
        if (inside(mouseX, mouseY, l.startX, l.buttonY, l.startWidth, l.buttonHeight)) {
            if (slot.present() && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.START);
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.createX, l.createY, l.createWidth, l.buttonHeight)) {
            if (!slot.present() && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.CREATE_CREATURE);
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.removeX, l.createY, l.removeWidth, l.buttonHeight)) {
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

