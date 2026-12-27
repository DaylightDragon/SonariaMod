package org.daylight.sonariaworld.common.movement;

/**
 * World/camera context for movement controllers.
 * cameraYaw is the player's look yaw; bodyYaw is the actual creature facing.
 */
public record MovementContext(
    float cameraYaw,
    float bodyYaw,
    CreatureMovementStats stats,
    MovementInputModifiers inputModifiers
) {
    public float turnSpeedDegreesPerTick() {
        return stats.turnSpeedDegreesPerTick();
    }

    public static MovementContext of(float cameraYaw, float bodyYaw, CreatureMovementStats stats) {
        return new MovementContext(cameraYaw, bodyYaw, stats, MovementInputModifiers.NONE);
    }
}
