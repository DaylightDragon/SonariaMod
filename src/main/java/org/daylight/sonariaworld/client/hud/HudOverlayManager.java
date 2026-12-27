package org.daylight.sonariaworld.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central client HUD overlay layer. Components registered here can live in different anchors
 * (corners, edges, center) and be extended independently in the future.
 */
public final class HudOverlayManager {
    private static final List<HudComponent> COMPONENTS = new CopyOnWriteArrayList<>();

    private HudOverlayManager() {
    }

    public static void register(HudComponent component) {
        COMPONENTS.add(component);
    }

    public static void render(GuiGraphicsExtractor graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.gui.hud.isHidden()) {
            return;
        }

        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        for (HudComponent component : COMPONENTS) {
            if (!component.visible()) {
                continue;
            }
            int x = component.anchor().alignX(screenWidth, component.width(), component.margin()) + component.offsetX();
            int y = component.anchor().alignY(screenHeight, component.height(), component.margin()) + component.offsetY();
            graphics.pose().pushMatrix();
            try {
                component.render(graphics, x, y);
            } finally {
                graphics.pose().popMatrix();
            }
        }
    }
}
