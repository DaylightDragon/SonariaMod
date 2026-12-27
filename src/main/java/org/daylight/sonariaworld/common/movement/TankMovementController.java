package org.daylight.sonariaworld.common.movement;

/**
 * Tank controls:
 * - WASD defines a target direction relative to the camera/look yaw.
 * - The actual body yaw rotates toward that target along the shortest path with limited speed.
 * - The camera is never rotated by this controller.
 * - While any movement key is held, walking happens along the current actual body facing.
 */
public final class TankMovementController implements MovementController {
    /**
     * Inside the last part of the turn the remaining angle is multiplied by this factor each tick
     * (which produces an ease-out), while outside that zone rotation uses the full configured speed.
     */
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

        // Constant angular speed for most of the turn, then a lerp-like ease-out near the target.
        float maxStep = context.turnSpeedDegreesPerTick();
        float step = delta * APPROACH_LERP_FACTOR;
        step = Math.clamp(step, -maxStep, maxStep);
        if (Math.abs(delta) <= SNAP_THRESHOLD_DEGREES) {
            step = delta;
        }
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
