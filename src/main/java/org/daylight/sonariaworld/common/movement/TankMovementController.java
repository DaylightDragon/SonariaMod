package org.daylight.sonariaworld.common.movement;

/**
 * Tank controls:
 * - WASD defines a target direction relative to the camera/look yaw.
 * - The actual body yaw rotates toward that target along the shortest path.
 * - The camera is never rotated by this controller.
 * - While any movement key is held, walking happens along the current actual body facing.
 *
 * Turn speed is derived from the remaining angle (0..180 degrees):
 * near the target it behaves like a lerp/exponential ease-out, while for large angles
 * it uses the constant maximum angular speed. The blend is a smoothstep over the 0..180 scale.
 */
public final class TankMovementController implements MovementController {
    private static final float MAX_REMAINING_ANGLE = 180.0f;
    /** Multiplier of the remaining angle in the lerp/ease-out part. */
    private static final float APPROACH_LERP_FACTOR = 0.25f;
    private static final float SNAP_THRESHOLD_DEGREES = 0.15f;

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
        float angle = Math.abs(delta);

        float stepMagnitude;
        if (angle <= SNAP_THRESHOLD_DEGREES) {
            stepMagnitude = angle;
        } else {
            float maxStep = context.turnSpeedDegreesPerTick();

            // Normalize the remaining angle to the 0..180 degree scale.
            float t = Math.clamp(angle / MAX_REMAINING_ANGLE, 0.0f, 1.0f);
            // Smooth blend: 0 -> lerp-like easing near target, 1 -> constant angular speed.
            float staticWeight = t * t * (3.0f - 2.0f * t);
            float lerpStep = angle * APPROACH_LERP_FACTOR;
            stepMagnitude = lerpStep + (maxStep - lerpStep) * staticWeight;

            // Never exceed max angular speed and never overshoot the target.
            stepMagnitude = Math.min(stepMagnitude, maxStep);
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
