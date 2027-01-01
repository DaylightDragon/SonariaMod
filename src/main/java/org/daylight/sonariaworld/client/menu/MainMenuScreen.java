package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;
import org.daylight.sonariaworld.common.network.payload.SessionFlowPayload;

import java.util.Locale;
import java.util.UUID;

/** Compact dark-utility lobby screen: slot summary, vitals strip, status line and three actions. */
public final class MainMenuScreen extends AbstractSonariaMenuScreen {
    private static final int HEADER_HEIGHT = 28;

    private boolean removeArmed;
    private UUID armedSlotId;
    private long removeArmedUntil;

    private record Layout(
        int windowX, int windowY, int windowWidth, int windowHeight,
        int innerX, int innerWidth,
        int slotY, int slotHeight,
        int statsY, int statsHeight,
        int statusY, int statusHeight,
        int createX, int removeX, int startX,
        int buttonY, int createWidth, int removeWidth, int startWidth, int buttonHeight,
        int closeX, int closeY, int closeSize
    ) {
        static Layout of(int width, int height, boolean occupied) {
            int margin = MenuTheme.margin(width, height);
            int windowWidth = Math.min(680, width - margin * 2);
            int windowHeight = Math.min(238, height - margin * 2);
            int windowX = (width - windowWidth) / 2;
            int windowY = (height - windowHeight) / 2;
            int pad = 12;
            int innerX = windowX + pad;
            int innerWidth = windowWidth - pad * 2;
            int contentTop = windowY + HEADER_HEIGHT + pad;

            int slotHeight = 48;
            int slotY = contentTop;
            int statsHeight = occupied ? 42 : 28;
            int statsY = slotY + slotHeight + 8;

            int buttonHeight = 25;
            int buttonY = windowY + windowHeight - pad - buttonHeight;
            int statusHeight = 22;
            int statusY = buttonY - 8 - statusHeight;

            int gap = 6;
            int startWidth = Math.clamp(innerWidth / 4, 106, 168);
            int rest = innerWidth - startWidth - gap * 2;
            int createWidth = Math.max(96, rest / 2);
            int removeWidth = Math.max(96, rest - createWidth);
            int createX = innerX;
            int removeX = createX + createWidth + gap;
            int startX = innerX + innerWidth - startWidth;

            int closeSize = 16;
            int closeX = windowX + windowWidth - pad - closeSize;
            int closeY = windowY + (HEADER_HEIGHT - closeSize) / 2 + 1;

            return new Layout(windowX, windowY, windowWidth, windowHeight,
                innerX, innerWidth, slotY, slotHeight, statsY, statsHeight,
                statusY, statusHeight,
                createX, removeX, startX, buttonY, createWidth, removeWidth, startWidth, buttonHeight,
                closeX, closeY, closeSize);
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
        boolean occupied = slot.present();
        Layout l = Layout.of(width, height, occupied);
        boolean pending = ClientSessionFlowManager.isPending();
        SessionActionPayload.Action pendingAction = ClientSessionFlowManager.pendingAction();

        // Window chrome / header.
        MenuTheme.window(graphics, l.windowX, l.windowY, l.windowWidth, l.windowHeight);
        int textY = l.windowY + (HEADER_HEIGHT - 11) / 2;
        MenuTheme.scaledText(graphics, font, "Sonaria", l.windowX + 12, textY - 1, 1.15f, MenuTheme.TEXT);
        int titleWidth = Math.round(font.width("Sonaria") * 1.15f);
        MenuTheme.text(graphics, font, "/ Lobby", l.windowX + 12 + titleWidth + 5, textY + 1, MenuTheme.MUTED);
        MenuTheme.textRight(graphics, font, "MC 26.4", l.closeX - 10, textY + 1, MenuTheme.DIM);
        MenuTheme.divider(graphics, l.windowX + 1, l.windowY + HEADER_HEIGHT, l.windowWidth - 2,
            MenuTheme.HEADER_SEPARATOR);
        boolean closeHovered = inside(graphics.mouseX(), graphics.mouseY(),
            l.closeX, l.closeY, l.closeSize, l.closeSize);
        MenuTheme.iconButton(graphics, font, l.closeX, l.closeY, l.closeSize, "x", closeHovered);

        // Slot summary row.
        MenuTheme.row(graphics, l.innerX, l.slotY, l.innerWidth, l.slotHeight,
            occupied ? MenuTheme.GREEN : 0);
        int left = l.innerX + 14;
        int right = l.innerX + l.innerWidth - 12;
        MenuTheme.text(graphics, font, "SLOT 01", left, l.slotY + 8, MenuTheme.MUTED);
        MenuTheme.textRight(graphics, font, occupied ? "ACTIVE" : "EMPTY", right, l.slotY + 8,
            occupied ? MenuTheme.GREEN : MenuTheme.DIM);
        if (occupied) {
            String species = capitalize(slot.species());
            MenuTheme.scaledText(graphics, font, species, left, l.slotY + 21, 1.12f, MenuTheme.TEXT);
            String shortId = "#" + slot.id().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            MenuTheme.textRight(graphics, font, shortId, right, l.slotY + 24, MenuTheme.DIM);
        } else {
            MenuTheme.scaledText(graphics, font, "No instance stored", left, l.slotY + 21, 1.05f, MenuTheme.TEXT_SOFT);
        }

        // Vitals strip.
        if (occupied) {
            MenuTheme.row(graphics, l.innerX, l.statsY, l.innerWidth, l.statsHeight, 0);
            int half = l.innerWidth / 2;
            graphics.fill(l.innerX + half, l.statsY + 8, l.innerX + half + 1, l.statsY + l.statsHeight - 8,
                MenuTheme.HEADER_SEPARATOR);
            drawStatCell(graphics, l.innerX + 14, l.statsY, half - 28, "VITAL",
                slot.health(), slot.maxHealth(), MenuTheme.GREEN);
            drawStatCell(graphics, l.innerX + half + 14, l.statsY, l.innerWidth - half - 28, "STAMINA",
                slot.stamina(), slot.maxStamina(), MenuTheme.BLUE);
        } else {
            MenuTheme.row(graphics, l.innerX, l.statsY, l.innerWidth, l.statsHeight, 0);
            MenuTheme.textCentered(graphics, font, "No stored vitals — create a creature instance first.",
                l.innerX + l.innerWidth / 2, l.statsY + (l.statsHeight - 9) / 2 + 1, MenuTheme.DIM);
        }

        // Status line (like the reference footer link strip).
        String serverMessage = ClientSessionFlowManager.currentMessage();
        String statusText;
        int statusColor;
        if (!serverMessage.isEmpty()) {
            statusText = serverMessage;
            statusColor = MenuTheme.AMBER;
        } else if (removeArmed) {
            statusText = "Click REMOVE again to confirm.";
            statusColor = MenuTheme.AMBER;
        } else if (pending) {
            statusText = pendingAction == SessionActionPayload.Action.START ? "Entering world..."
                : pendingAction == SessionActionPayload.Action.DELETE_CREATURE ? "Removing instance..."
                : "Creating instance...";
            statusColor = MenuTheme.BLUE;
        } else if (occupied) {
            statusText = "Instance ready. Press START or Enter.";
            statusColor = MenuTheme.BLUE;
        } else {
            statusText = "Create a Lissiceous instance to start.";
            statusColor = MenuTheme.BLUE;
        }
        MenuTheme.row(graphics, l.innerX, l.statusY, l.innerWidth, l.statusHeight, 0);
        MenuTheme.textCentered(graphics, font, MenuTheme.ellipsize(font, statusText, l.innerWidth - 16),
            l.innerX + l.innerWidth / 2, l.statusY + (l.statusHeight - 9) / 2 + 1, statusColor);

        // Footer button row.
        boolean createEnabled = !occupied && !pending;
        boolean createHovered = createEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.createX, l.buttonY, l.createWidth, l.buttonHeight);
        String createLabel = pendingAction == SessionActionPayload.Action.CREATE_CREATURE
            ? "Creating..." : "Create Lissiceous";
        MenuTheme.button(graphics, font, l.createX, l.buttonY, l.createWidth, l.buttonHeight,
            MenuTheme.ButtonKind.CREATE, createLabel, createHovered, createEnabled, false);

        boolean removeEnabled = occupied && !pending;
        boolean removeHovered = removeEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.removeX, l.buttonY, l.removeWidth, l.buttonHeight);
        String removeLabel = pendingAction == SessionActionPayload.Action.DELETE_CREATURE
            ? "Removing..." : (removeArmed ? "Confirm remove" : "Remove instance");
        MenuTheme.button(graphics, font, l.removeX, l.buttonY, l.removeWidth, l.buttonHeight,
            MenuTheme.ButtonKind.REMOVE, removeLabel, removeHovered, removeEnabled, removeArmed);

        boolean startEnabled = occupied && !pending;
        boolean startHovered = startEnabled && inside(graphics.mouseX(), graphics.mouseY(),
            l.startX, l.buttonY, l.startWidth, l.buttonHeight);
        String startLabel = pendingAction == SessionActionPayload.Action.START ? "Starting..." : "START";
        MenuTheme.button(graphics, font, l.startX, l.buttonY, l.startWidth, l.buttonHeight,
            MenuTheme.ButtonKind.START, startLabel, startHovered, startEnabled, false);
    }

    private void drawStatCell(GuiGraphicsExtractor graphics, int x, int y, int width,
                              String label, int value, int max, int color) {
        MenuTheme.text(graphics, font, label, x, y + 9, MenuTheme.MUTED);
        String valueText = max > 0 ? value + " / " + max : "--";
        MenuTheme.textRight(graphics, font, valueText, x + width, y + 9, MenuTheme.TEXT_SOFT);
        float ratio = max > 0 ? value / (float) max : 0.0f;
        MenuTheme.progressBar(graphics, x, y + 25, width, 6, ratio, color);
    }

    private static String capitalize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    @Override
    protected boolean handleClick(double mouseX, double mouseY) {
        SessionFlowPayload.SlotView slot = ClientSessionFlowManager.slot();
        syncArmedState(slot);
        boolean occupied = slot.present();
        Layout l = Layout.of(width, height, occupied);
        boolean pending = ClientSessionFlowManager.isPending();

        if (inside(mouseX, mouseY, l.closeX, l.closeY, l.closeSize, l.closeSize)) {
            ClientSessionFlowManager.disconnect();
            return true;
        }
        if (inside(mouseX, mouseY, l.startX, l.buttonY, l.startWidth, l.buttonHeight)) {
            if (occupied && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.START);
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.createX, l.buttonY, l.createWidth, l.buttonHeight)) {
            if (!occupied && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.CREATE_CREATURE);
            }
            return true;
        }
        if (inside(mouseX, mouseY, l.removeX, l.buttonY, l.removeWidth, l.buttonHeight)) {
            if (occupied && !pending) {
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
        return inside(mouseX, mouseY, l.windowX, l.windowY, l.windowWidth, l.windowHeight);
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
