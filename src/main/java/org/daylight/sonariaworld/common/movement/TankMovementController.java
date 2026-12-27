package org.daylight.sonariaworld.common.movement;

/**
 * Tank controls:
 * - WASD defines a target direction relative to the camera/look yaw.
 * - The actual body yaw rotates toward that target along the shortest path with limited speed.
 * - The camera is never rotated by this controller.
 * - While any movement key is held, walking happens along the current actual body facing.
 */
public final class TankMovementController implements MovementController {
    @Override
    public MovementMode mode() {
        return MovementMode.TANK;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        float forward = input.forwardAxis();
        float left = input.leftAxis();
        if (forward == 0.0f && left == 0.0f) {
            return new MovementCommand(0.0f, 0.0f, context.bodyYaw(), input.jump(), input.sprint());
        }

        // Target world yaw derived from WASD relative to the camera look yaw.
        float targetYaw = context.cameraYaw() - (float) Math.toDegrees(Math.atan2(left, forward));
        float delta = wrapDegrees(targetYaw - context.bodyYaw());
        float turnStep = Math.clamp(delta, -context.turnSpeedDegreesPerTick(), context.turnSpeedDegreesPerTick());
        float newBodyYaw = wrapDegrees(context.bodyYaw() + turnStep);

        // Walk along the current actual body facing direction.
        float relative = (float) Math.toRadians(newBodyYaw - context.cameraYaw());
        float localStrafe = -(float) Math.sin(relative);
        float localForward = (float) Math.cos(relative);
        return new MovementCommand(localStrafe, localForward, newBodyYaw, input.jump(), input.sprint());
    }

    private static float wrapDegrees(float angle) {
        float wrapped = angle % 360.0f;
        if (wrapped >= 180.0f) {
            wrapped -= 360.0f;
        }
        if (wrapped < -180.0f) {
            wrapped += 360.0f;
        }
        return wrapped;
    }
}
