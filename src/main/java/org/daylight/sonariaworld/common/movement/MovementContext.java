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
    /**
     * Camera is behind the creature when its view direction is roughly the same as the body facing.
     * When the camera instead sees the creature from the front, left/right should behave like the old
     * second-person (front view) controls.
     */
    public float strafeSign() {
        float diff = cameraYaw - bodyYaw;
        diff = diff % 360.0f;
        if (diff >= 180.0f) {
            diff -= 360.0f;
        }
        if (diff < -180.0f) {
            diff += 360.0f;
        }
        return Math.abs(diff) <= 90.0f ? 1.0f : -1.0f;
    }
}
