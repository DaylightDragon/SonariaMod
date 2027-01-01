package org.daylight.sonariaworld.client.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Base class for opaque, input-capturing front-end screens. */
public abstract class AbstractSonariaMenuScreen extends Screen {
    protected AbstractSonariaMenuScreen() {
        super(Component.literal("Sonaria"));
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        MenuBackdrop.render(graphics);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        renderMenu(graphics);
    }

    protected abstract void renderMenu(GuiGraphicsExtractor graphics);

    protected boolean onConfirmKey() {
        return false;
    }

    protected abstract boolean handleClick(double mouseX, double mouseY);

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            // Lobby is modal; use the explicit DISCONNECT action instead.
            return true;
        }
        if (event.isConfirmation() && onConfirmKey()) {
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.isLeftMouse() && handleClick(event.x(), event.y())) {
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    protected static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
    }
}
