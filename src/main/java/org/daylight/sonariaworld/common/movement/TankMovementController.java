package org.daylight.sonariaworld.common.movement;

/**
 * Tank controls:
 * - WASD defines a target direction relative to the camera/look yaw.
 * - The actual body yaw rotates toward that target along the shortest path.
 * - The camera is never rotated by this controller.
 * - While any movement key is held, walking happens along the current actual body facing.
 *
 * Turn speed is a smooth function of the remaining angle (0..180 degrees):
 * {@code step(angle) = maxStep * tanh(angle / easeDistance) / tanh(180 / easeDistance)}.
 * Near the target this behaves like a lerp/ease-out (~angle * factor); toward 180 degrees
 * it smoothly approaches the constant maximum angular speed.
 */
public final class TankMovementController implements MovementController {
    private static final float MAX_REMAINING_ANGLE = 180.0f;
    /** Larger value = wider easing/lerp region (less "late" easing). */
    private static final float EASE_DISTANCE_DEGREES = 75.0f;
    private static final float SNAP_THRESHOLD_DEGREES = 0.15f;

    @Override
    public MovementMode mode() {
        return MovementMode.TANK;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        float forward = input.forwardAxis();
        float left = input.leftAxis() * context.strafeSign();
        if (forward == 0.0f && left == 0.0f) {
            return new MovementCommand(0.0f, 0.0f, context.bodyYaw(), input.jump(), input.sprint());
        }

        // Target world yaw derived from WASD relative to the camera look yaw.
        float targetYaw = context.cameraYaw() - (float) Math.toDegrees(Math.atan2(left, forward));
        float delta = wrapDegrees(targetYaw - context.bodyYaw());
        float angle = Math.abs(delta);

        float stepMagnitude;
        if (angle <= SNAP_THRESHOLD_DEGREES) {
            stepMagnitude = angle;
        } else {
            float maxStep = context.turnSpeedDegreesPerTick();
            // Normalized smooth curve on the 0..180 degree scale.
            float denominator = (float) Math.tanh(MAX_REMAINING_ANGLE / EASE_DISTANCE_DEGREES);
            float curve = (float) (Math.tanh(angle / EASE_DISTANCE_DEGREES) / denominator);
            stepMagnitude = maxStep * curve;
            // Never overshoot the target.
            stepMagnitude = Math.min(stepMagnitude, angle);
        }

        float step = Math.copySign(stepMagnitude, delta);
        float newBodyYaw = wrapDegrees(context.bodyYaw() + step);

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
