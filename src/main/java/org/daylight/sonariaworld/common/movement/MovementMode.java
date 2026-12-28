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
    /** Vanilla input untouched. Also the launch default until a mode is chosen explicitly. */
    UNCHANGED;

    /** Mode active at game launch and after client reset: vanilla controls until set otherwise. */
    public static final MovementMode DEFAULT = UNCHANGED;

    /** Modes where the creature body has its own yaw independent from the camera yaw. */
    public boolean hasIndependentBodyYaw() {
        return this == TANK || this == HYBRID;
    }
}
