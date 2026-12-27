package org.daylight.sonariaworld.client.hud;

/**
 * Anchor point for a HUD component. Additional components can be placed anywhere by choosing
 * an anchor plus pixel offsets, without touching the rendering layer itself.
 */
public enum HudAnchor {
    TOP_LEFT, TOP_CENTER, TOP_RIGHT,
    MIDDLE_LEFT, CENTER, MIDDLE_RIGHT,
    BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT;

    public int alignX(int screenWidth, int componentWidth, int margin) {
        return switch (this) {
            case TOP_LEFT, MIDDLE_LEFT, BOTTOM_LEFT -> margin;
            case TOP_CENTER, CENTER, BOTTOM_CENTER -> (screenWidth - componentWidth) / 2;
            case TOP_RIGHT, MIDDLE_RIGHT, BOTTOM_RIGHT -> screenWidth - margin - componentWidth;
        };
    }

    public int alignY(int screenHeight, int componentHeight, int margin) {
        return switch (this) {
            case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> margin;
            case MIDDLE_LEFT, CENTER, MIDDLE_RIGHT -> (screenHeight - componentHeight) / 2;
            case BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT -> screenHeight - margin - componentHeight;
        };
    }
}
