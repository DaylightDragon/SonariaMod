package org.daylight.sonariaworld.common.movement;

/**
 * Result of a movement controller.
 * moveStrafe/moveForward are in vanilla LocalPlayer space (strafe positive = left).
 * bodyYaw is the actual body facing after this tick.
 */
public record MovementCommand(
    float moveStrafe,
    float moveForward,
    float bodyYaw,
    boolean jump,
    boolean sprint
) {
}
