package org.daylight.sonariaworld.common.movement;

/**
 * World/camera context for movement controllers.
 * cameraYaw is the player's look yaw; bodyYaw is the actual creature facing.
 *
 * strafeSign is +1 when camera view is roughly aligned with the body forward (normal third-person
 * controls, left = camera-left) and -1 when the camera looks at the creature from the front/side
 * (mirrored left/right, like the old front-view / second-person controls). The sign is maintained
 * with a hysteresis dead-band on the client so pure strafing at ~90 degrees does not oscillate.
 */
public record MovementContext(
    float cameraYaw,
    float bodyYaw,
    float turnSpeedDegreesPerTick,
    float strafeSign
) {
}
