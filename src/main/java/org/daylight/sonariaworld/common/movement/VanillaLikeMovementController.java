package org.daylight.sonariaworld.common.movement;

public final class VanillaLikeMovementController implements MovementController {
    @Override
    public MovementMode mode() {
        return MovementMode.VANILLA_LIKE;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        // Positive xxa = left, positive zza = forward. Always camera-relative, regardless of
        // which side of the creature the third-person camera is looking from.
        float forward = input.forwardAxis();
        float left = input.leftAxis();
        float length = (float) Math.sqrt(forward * forward + left * left);
        if (length > 1.0f) {
            forward /= length;
            left /= length;
        }
        return new MovementCommand(left, forward, context.cameraYaw(), input.jump(), input.sprint());
    }
}
