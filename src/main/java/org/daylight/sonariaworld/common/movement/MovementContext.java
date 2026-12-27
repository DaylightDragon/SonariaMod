package org.daylight.sonariaworld.common.movement;

/**
 * World/camera context for movement controllers.
 * cameraYaw is the player's look yaw; bodyYaw is the actual creature facing.
 */
public record MovementContext(
    float cameraYaw,
    float bodyYaw,
    float turnSpeedDegreesPerTick
) {
}
