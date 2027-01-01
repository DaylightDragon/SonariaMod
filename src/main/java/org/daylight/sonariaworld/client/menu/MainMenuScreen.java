package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.daylight.sonariaworld.client.ClientSessionFlowManager;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;
import org.daylight.sonariaworld.common.network.payload.SessionFlowPayload;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

/**
 * Free-floating lobby layout: the animated backdrop stays visible across the whole screen, with a
 * compact creature sidebar on the left, a centered showcase card for the selected creature, and a
 * detached status chip near the bottom edge (no covering main window).
 */
public final class MainMenuScreen extends AbstractSonariaMenuScreen {
    private static final int TOP_ROW_HEIGHT = 20;
    private static final int VERSION_CHIP_WIDTH = 56;

    private boolean removeArmed;
    private UUID armedSlotId;
    private long removeArmedUntil;

    private record Layout(
        int topY,
        int versionX, int closeX, int closeY, int closeSize,
        int sidebarX, int sidebarY, int sidebarWidth, int sidebarHeight,
        int sidebarPad, int createX, int createY, int createWidth, int createHeight,
        int rowX, int rowY, int rowWidth, int rowHeight,
        int cardX, int cardY, int cardWidth, int cardHeight,
        int cardPad, int playX, int playY, int playWidth, int removeX, int removeWidth, int cardButtonHeight,
        int statusY, int statusHeight
    ) {
        static Layout of(int width, int height, boolean occupied) {
            int margin = MenuTheme.margin(width, height);
            int topY = margin;

            int closeSize = 20;
            int closeX = width - margin - closeSize;
            int closeY = topY;
            int versionX = closeX - 6 - VERSION_CHIP_WIDTH;

            int sidebarW = Math.clamp(Math.round(width * 0.21f), 124, 196);
            int sidebarX = margin;
            int sidebarY = topY + TOP_ROW_HEIGHT + 10;
            int sidebarPad = 8;
            int createH = 22;
            int rowH = occupied ? 42 : 30;
            int headerH = 10;
            int sidebarH = sidebarPad + headerH + 7 + createH + 7 + rowH + sidebarPad;
            int createX = sidebarX + sidebarPad;
            int createY = sidebarY + sidebarPad + headerH + 7;
            int createW = sidebarW - sidebarPad * 2;
            int rowX = createX;
            int rowY = createY + createH + 7;
            int rowW = createW;

            int cardPad = 10;
            int buttonHeight = 22;
            int statusHeight = MenuTheme.chipHeight();
            int statusY = height - margin - statusHeight;

            int cardW = occupied
                ? Math.clamp(Math.round(width * 0.32f), 186, 300)
                : Math.clamp(Math.round(width * 0.30f), 170, 260);
            int minCardX = sidebarX + sidebarW + 10;
            int rightEdge = width - margin;
            int available = Math.max(110, rightEdge - minCardX);
            if (cardW > available) {
                cardW = Math.max(110, available);
            }
            int centeredCardX = (width - cardW) / 2;
            int cardX;
            if (centeredCardX >= minCardX) {
                cardX = Math.min(centeredCardX, rightEdge - cardW);
            } else {
                cardX = minCardX + Math.max(0, (available - cardW) / 2);
            }

            int topLimit = topY + TOP_ROW_HEIGHT + 8;
            int maxCardBottom = statusY - 8;
            int cardH = occupied ? Math.clamp(Math.round(height * 0.47f), 166, 232) : 112;
            int freeHeight = maxCardBottom - topLimit;
            if (cardH > freeHeight) {
                cardH = Math.max(124, freeHeight);
            }
            int cardY = Math.max(topLimit, (height - cardH) / 2);
            if (cardY + cardH > maxCardBottom) {
                cardY = Math.max(topLimit, maxCardBottom - cardH);
            }

            int innerW = cardW - cardPad * 2;
            int cardButtonY = cardY + cardH - cardPad - buttonHeight;
            int gap = 6;
            int removeW = Math.clamp(Math.round(innerW * 0.34f), 52, 84);
            int playW = Math.max(40, innerW - gap - removeW);
            int playX = cardX + cardPad;
            int removeX = playX + playW + gap;

            return new Layout(topY, versionX, closeX, closeY, closeSize,
                sidebarX, sidebarY, sidebarW, sidebarH, sidebarPad,
                createX, createY, createW, createH,
                rowX, rowY, rowW, rowH,
                cardX, cardY, cardW, cardH, cardPad,
                playX, cardButtonY, playW, removeX, removeW, buttonHeight,
                statusY, statusHeight);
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
        int margin = MenuTheme.margin(width, height);
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();

        // Top bar sits directly on the backdrop (no covering window).
        MenuTheme.brand(graphics, font, margin + 1, l.topY + 2, "LOBBY");
        MenuTheme.chipAt(graphics, font, "MC 26.4", l.versionX, l.topY + 2, MenuTheme.MUTED);
        boolean closeHovered = inside(mouseX, mouseY, l.closeX, l.closeY, l.closeSize, l.closeSize);
        MenuTheme.iconButton(graphics, font, l.closeX, l.closeY, l.closeSize, "x", closeHovered);

        drawSidebar(graphics, l, slot, occupied, pending, pendingAction, mouseX, mouseY);
        if (occupied) {
            drawShowcase(graphics, l, slot, pending, pendingAction, removeArmed, mouseX, mouseY);
        } else {
            drawEmptyShowcase(graphics, l);
        }

        // Detached status chip near the bottom edge.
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
            statusText = "Ready. Press Play or Enter to enter the world.";
            statusColor = MenuTheme.TEXT_SOFT;
        } else {
            statusText = "Create a Lissiceous instance to start.";
            statusColor = MenuTheme.TEXT_SOFT;
        }
        String shownStatus = MenuTheme.ellipsize(font, statusText, Math.max(90, width - margin * 2 - 24));
        MenuTheme.statusChip(graphics, font, shownStatus, width / 2, l.statusY, statusColor);
    }

    private void drawSidebar(GuiGraphicsExtractor graphics, Layout l, SessionFlowPayload.SlotView slot,
                             boolean occupied, boolean pending, SessionActionPayload.Action pendingAction,
                             int mouseX, int mouseY) {
        MenuTheme.panel(graphics, l.sidebarX, l.sidebarY, l.sidebarWidth, l.sidebarHeight, MenuTheme.PANEL_BG);
        int headerY = l.sidebarY + l.sidebarPad;
        MenuTheme.text(graphics, font, "CREATURES", l.sidebarX + l.sidebarPad, headerY, MenuTheme.TEXT_SOFT);
        MenuTheme.textRight(graphics, font, (occupied ? "1" : "0") + "/1",
            l.sidebarX + l.sidebarWidth - l.sidebarPad, headerY,
            occupied ? MenuTheme.GREEN : MenuTheme.DIM);

        boolean createEnabled = !occupied && !pending;
        boolean createHovered = createEnabled && inside(mouseX, mouseY, l.createX, l.createY,
            l.createWidth, l.createHeight);
        String createLabel;
        if (pending && pendingAction == SessionActionPayload.Action.CREATE_CREATURE) {
            createLabel = "Creating...";
        } else if (occupied) {
            createLabel = "Slot Full";
        } else {
            createLabel = "Create Creature";
        }
        MenuTheme.button(graphics, font, l.createX, l.createY, l.createWidth, l.createHeight,
            MenuTheme.ButtonKind.PRIMARY, createLabel, createHovered, createEnabled);

        MenuTheme.slotRow(graphics, l.rowX, l.rowY, l.rowWidth, l.rowHeight, occupied,
            occupied ? MenuTheme.GREEN : 0);
        if (occupied) {
            int textX = l.rowX + 11;
            MenuTheme.text(graphics, font, capitalize(slot.species()), textX, l.rowY + 8, MenuTheme.TEXT);
            MenuTheme.text(graphics, font, shortId(slot), textX, l.rowY + 22, MenuTheme.DIM);
            int dotSize = 5;
            int dotX = l.rowX + l.rowWidth - 10 - dotSize;
            int dotY = l.rowY + (l.rowHeight - dotSize) / 2;
            graphics.fill(dotX, dotY, dotX + dotSize, dotY + dotSize, MenuTheme.GREEN);
        } else {
            MenuTheme.textCentered(graphics, font, "No stored creature",
                l.rowX + l.rowWidth / 2, l.rowY + (l.rowHeight - 8) / 2 + 1, MenuTheme.MUTED);
        }
    }

    private void drawShowcase(GuiGraphicsExtractor graphics, Layout l, SessionFlowPayload.SlotView slot,
                              boolean pending, SessionActionPayload.Action pendingAction,
                              boolean armed, int mouseX, int mouseY) {
        MenuTheme.panel(graphics, l.cardX, l.cardY, l.cardWidth, l.cardHeight, MenuTheme.CARD_BG);
        int innerX = l.cardX + l.cardPad;
        int innerW = l.cardWidth - l.cardPad * 2;
        int centerX = l.cardX + l.cardWidth / 2;

        // Species title.
        String species = capitalize(slot.species());
        float titleScale = 1.55f;
        if (font.width(species) * titleScale > l.cardWidth - 20) {
            titleScale = Math.max(1.0f, (l.cardWidth - 20) / (float) Math.max(1, font.width(species)));
        }
        MenuTheme.scaledTextCenteredShadow(graphics, font, species, centerX, l.cardY + 9, titleScale, MenuTheme.TEXT);

        // Gold badge + short id like reference creature cards.
        MenuTheme.badge(graphics, font, "STARTER", l.cardX + l.cardPad, l.cardY + 26, MenuTheme.GOLD);
        MenuTheme.textRight(graphics, font, shortId(slot), l.cardX + l.cardWidth - l.cardPad,
            l.cardY + 28, MenuTheme.DIM);

        // Info rows when the card has enough height.
        if (l.cardHeight >= 158) {
            int infoY = l.cardY + 46;
            drawInfoRow(graphics, innerX, innerW, infoY, "ID", shortId(slot), MenuTheme.TEXT_SOFT);
            drawInfoRow(graphics, innerX, innerW, infoY + 11, "CREATED", createdDate(slot.createdAt()), MenuTheme.TEXT_SOFT);
            drawInfoRow(graphics, innerX, innerW, infoY + 22, "STATUS", "READY", MenuTheme.GREEN);
        }

        // Vitals bars anchored above the card buttons.
        int bar2Y = l.playY - 9;
        int label2Y = bar2Y - 10;
        int bar1Y = label2Y - 6;
        int label1Y = bar1Y - 10;
        drawBar(graphics, innerX, innerW, label1Y, bar1Y, "VITAL",
            slot.health(), slot.maxHealth(), MenuTheme.GREEN);
        drawBar(graphics, innerX, innerW, label2Y, bar2Y, "STAMINA",
            slot.stamina(), slot.maxStamina(), MenuTheme.BLUE);

        // Card actions: green primary Play + red Remove.
        boolean playEnabled = !pending;
        boolean playHovered = playEnabled && inside(mouseX, mouseY, l.playX, l.playY, l.playWidth, l.cardButtonHeight);
        String playLabel = pending && pendingAction == SessionActionPayload.Action.START ? "Starting..." : "Play";
        MenuTheme.button(graphics, font, l.playX, l.playY, l.playWidth, l.cardButtonHeight,
            MenuTheme.ButtonKind.PRIMARY, playLabel, playHovered, playEnabled);

        boolean removeEnabled = !pending;
        boolean removeHovered = removeEnabled && inside(mouseX, mouseY, l.removeX, l.playY,
            l.removeWidth, l.cardButtonHeight);
        String removeLabel;
        if (pending && pendingAction == SessionActionPayload.Action.DELETE_CREATURE) {
            removeLabel = "Removing";
        } else if (armed) {
            removeLabel = "Confirm";
        } else {
            removeLabel = "Remove";
        }
        MenuTheme.button(graphics, font, l.removeX, l.playY, l.removeWidth, l.cardButtonHeight,
            armed ? MenuTheme.ButtonKind.DANGER_ARMED : MenuTheme.ButtonKind.DANGER,
            removeLabel, removeHovered, removeEnabled);
    }

    private void drawEmptyShowcase(GuiGraphicsExtractor graphics, Layout l) {
        MenuTheme.panel(graphics, l.cardX, l.cardY, l.cardWidth, l.cardHeight, MenuTheme.CARD_BG);
        int centerX = l.cardX + l.cardWidth / 2;
        MenuTheme.scaledTextCenteredShadow(graphics, font, "No creature stored", centerX,
            l.cardY + l.cardHeight / 2 - 22, 1.15f, MenuTheme.TEXT_SOFT);
        MenuTheme.textCentered(graphics, font, "Use Create Creature to add an instance.",
            centerX, l.cardY + l.cardHeight / 2 - 2, MenuTheme.MUTED);
    }

    private void drawInfoRow(GuiGraphicsExtractor graphics, int x, int width, int y,
                             String label, String value, int valueColor) {
        MenuTheme.text(graphics, font, label, x, y, MenuTheme.MUTED);
        MenuTheme.textRight(graphics, font, value, x + width, y, valueColor);
    }

    private void drawBar(GuiGraphicsExtractor graphics, int x, int width, int labelY, int barY,
                         String label, int value, int max, int color) {
        MenuTheme.text(graphics, font, label, x, labelY, MenuTheme.MUTED);
        String valueText = max > 0 ? value + " / " + max : "--";
        MenuTheme.textRight(graphics, font, valueText, x + width, labelY, MenuTheme.TEXT_SOFT);
        float ratio = max > 0 ? value / (float) max : 0.0f;
        MenuTheme.progressBar(graphics, x, barY, width, 6, ratio, color);
    }

    private static String shortId(SessionFlowPayload.SlotView slot) {
        if (slot.id() == null) {
            return "#--------";
        }
        return "#" + slot.id().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static String createdDate(long createdAt) {
        if (createdAt <= 0L) {
            return "--";
        }
        return Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDate().toString();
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
        if (inside(mouseX, mouseY, l.createX, l.createY, l.createWidth, l.createHeight)) {
            if (!occupied && !pending) {
                ClientSessionFlowManager.sendAction(SessionActionPayload.Action.CREATE_CREATURE);
            }
            return true;
        }
        if (occupied) {
            if (inside(mouseX, mouseY, l.playX, l.playY, l.playWidth, l.cardButtonHeight)) {
                if (!pending) {
                    ClientSessionFlowManager.sendAction(SessionActionPayload.Action.START);
                }
                return true;
            }
            if (inside(mouseX, mouseY, l.removeX, l.playY, l.removeWidth, l.cardButtonHeight)) {
                if (!pending) {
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
        }
        return inside(mouseX, mouseY, l.sidebarX, l.sidebarY, l.sidebarWidth, l.sidebarHeight)
            || inside(mouseX, mouseY, l.cardX, l.cardY, l.cardWidth, l.cardHeight);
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
