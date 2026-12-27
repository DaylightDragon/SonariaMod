package org.daylight.sonariaworld.client.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * A self-contained HUD widget. The component reports its size and anchor; the manager resolves
 * its screen position (anchor + margin + offset) and calls render with the component's top-left.
 */
public interface HudComponent {
    HudAnchor anchor();

    default int margin() {
        return 8;
    }

    default int offsetX() {
        return 0;
    }

    default int offsetY() {
        return 0;
    }

    int width();

    int height();

    boolean visible();

    void render(GuiGraphicsExtractor graphics, int x, int y);
}
