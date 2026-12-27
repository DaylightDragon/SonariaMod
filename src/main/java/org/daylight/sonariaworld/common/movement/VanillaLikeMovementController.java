package org.daylight.sonariaworld.common.movement;

public final class VanillaLikeMovementController implements MovementController {
    @Override
    public MovementMode mode() {
        return MovementMode.VANILLA_LIKE;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        // Positive xxa = left, positive zza = forward.
        // In third-person from the front (camera looking opposite body facing), flip left/right.
        float forward = input.forwardAxis();
        float left = input.leftAxis() * context.strafeSign();
        float length = (float) Math.sqrt(forward * forward + left * left);
        if (length > 1.0f) {
            forward /= length;
            left /= length;
        }
        return new MovementCommand(left, forward, context.cameraYaw(), input.jump(), input.sprint());
    }
}
