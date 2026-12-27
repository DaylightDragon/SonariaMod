package org.daylight.sonariaworld.common.movement;

public enum MovementMode {
    /** Vanilla-style controls using the creature's movement stats (default). */
    CREATURE,
    /** Tank controls: WASD steers the body yaw, movement follows the actual body facing. */
    TANK,
    /** Debug-only: bypasses custom input entirely and leaves vanilla player input untouched. */
    UNCHANGED
}
