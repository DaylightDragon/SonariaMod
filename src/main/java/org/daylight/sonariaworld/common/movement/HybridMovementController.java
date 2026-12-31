package org.daylight.sonariaworld.common.movement;

import org.daylight.sonariaworld.common.config.SonariaConfig;

/**
 * Hybrid movement mode:
 * - The creature body automatically turns toward the camera look direction at its available
 *   turn speed, even while standing still (turning in place). Hybrid turn speed is scaled by the
 *   global config value {@code movement.hybrid_turn_speed_multiplier} in
 *   {@code config/sonariaworld-startup.toml} (default 0.65, closer to TANK's eased turn).
 * - WASD uses vanilla input shaping (strafe/backward/forward, sneak, item use, square movement),
 *   but the input axes are relative to the creature's actual body facing instead of the camera.
 *   While the body is still catching up to the camera, moving "forward" follows the body forward,
 *   and strafing follows the body's left/right; once aligned it matches vanilla movement.
 * - The final turn is fixed quickly: the remaining angle is consumed in a single tick as soon as it
 *   fits into the creature's turn speed.
 */
public final class HybridMovementController implements MovementController {
    @Override
    public MovementMode mode() {
        return MovementMode.HYBRID;
    }

    @Override
    public MovementCommand evaluate(InputState input, MovementContext context) {
        float deltaYaw = wrapDegrees(context.cameraYaw() - context.bodyYaw());
        float angle = Math.abs(deltaYaw);
        float maxTurnStep = context.turnSpeedDegreesPerTick() * SonariaConfig.hybridTurnSpeedMultiplier();
        float step = Math.min(angle, maxTurnStep);
        float newBodyYaw = wrapDegrees(context.bodyYaw() + Math.copySign(step, deltaYaw));

        float[] shaped = FallbackMovementController.shapeVanillaInput(input, context.inputModifiers());
        float strafe = shaped[0];
        float forward = shaped[1];
        if (strafe != 0.0f || forward != 0.0f) {
            // Minecraft applies xxa/zza relative to player yRot (camera yaw), so rotate the
            // body-relative input into camera-relative input by (bodyYaw - cameraYaw).
            float relative = (float) Math.toRadians(newBodyYaw - context.cameraYaw());
            float cos = (float) Math.cos(relative);
            float sin = (float) Math.sin(relative);
            float rotatedStrafe = strafe * cos - forward * sin;
            float rotatedForward = strafe * sin + forward * cos;
            strafe = rotatedStrafe;
            forward = rotatedForward;
        }

        return new MovementCommand(strafe, forward, newBodyYaw, input.jump(), input.sprint());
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
