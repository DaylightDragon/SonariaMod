package org.daylight.sonariaworld.common.movement;

public enum MovementMode {
    /** Vanilla-style controls using the creature's movement stats (default). */
    CREATURE,
    /**
     * Vanilla-style WASD relative to the creature body, while the body automatically turns
     * toward the look direction at its available turn speed.
     */
    ASSISTED,
    /** Tank controls: WASD steers the body yaw, movement follows the actual body facing. */
    TANK,
    /** Debug-only: bypasses custom input entirely and leaves vanilla player input untouched. */
    UNCHANGED;

    /** Modes where the creature body has its own yaw independent from the camera yaw. */
    public boolean hasIndependentBodyYaw() {
        return this == ASSISTED || this == TANK;
    }
}
