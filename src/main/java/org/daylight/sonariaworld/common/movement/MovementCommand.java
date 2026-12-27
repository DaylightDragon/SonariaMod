package org.daylight.sonariaworld.common.movement;

/**
 * Result of a movement controller, applied to the player entity by the client input adapter.
 */
public record MovementCommand(
    float moveForward,
    float moveStrafe,
    float turnYawDelta,
    float headPitchDelta,
    boolean jump,
    boolean sprint,
    boolean useVanillaInput
) {
    public static MovementCommand vanilla() {
        return new MovementCommand(0, 0, 0, 0, false, false, true);
    }
}
