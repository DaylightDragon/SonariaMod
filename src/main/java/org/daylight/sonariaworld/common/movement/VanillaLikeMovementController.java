package org.daylight.sonariaworld.common.movement;

public final class VanillaLikeMovementController implements MovementController {
    @Override
    public MovementMode mode() {
        return MovementMode.VANILLA_LIKE;
    }

    @Override
    public MovementCommand evaluate(InputState input, float turnSpeedDegreesPerTick) {
        float forward = input.forwardAxis();
        float strafe = input.strafeAxis();
        float length = (float) Math.sqrt(forward * forward + strafe * strafe);
        if (length > 1.0f) {
            forward /= length;
            strafe /= length;
        }
        return new MovementCommand(forward, strafe, 0, 0, input.jump(), input.sprint(), false);
    }
}
