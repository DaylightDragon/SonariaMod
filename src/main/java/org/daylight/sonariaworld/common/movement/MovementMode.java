package org.daylight.sonariaworld.common.movement;

public enum MovementMode {
    /** Default: tank controls, WASD steers the body yaw and movement follows the actual body facing. */
    TANK,
    /**
     * Hybrid: vanilla-style WASD relative to the creature body, while the body automatically turns
     * toward the look direction at its available turn speed.
     */
    HYBRID,
    /**
     * Technical fallback: pure vanilla-style camera-relative movement, body instantly follows the look
     * direction and the creature turn speed is ignored.
     */
    FALLBACK,
    /** Debug-only: bypasses custom input entirely and leaves vanilla player input untouched. */
    UNCHANGED;

    /** Modes where the creature body has its own yaw independent from the camera yaw. */
    public boolean hasIndependentBodyYaw() {
        return this == TANK || this == HYBRID;
    }
}
