package org.daylight.sonariaworld.common.creature.pose;

/**
 * Global default limits and speeds for the automatic procedural pose layer.
 *
 * <p>No per-creature numbers are required: the rig is derived from the model's rest skeleton.
 * Edit these constants only when tuning the feel of all creatures; per-creature overrides can be
 * added later without touching the rig math.</p>
 */
public final class ProceduralPoseController {
    /** Total lateral bend angle at the front/tail ends at full steer. */
    public static final float MAX_STEER_BEND_DEGREES = 32.0f;
    public static final float MAX_LOOK_YAW_DEGREES = 65.0f;
    public static final float MAX_LOOK_PITCH_DEGREES = 40.0f;

    /** Exponential response rates (1/s); input-build is faster than idle relaxation. */
    public static final float STEER_IN_RATE = 6.0f;
    public static final float STEER_RETURN_RATE = 3.5f;
    public static final float LOOK_IN_RATE = 9.0f;
    public static final float LOOK_RETURN_RATE = 5.0f;

    private ProceduralPoseController() {
    }

    public static ProceduralPoseState tick(ProceduralPoseState current, ProceduralPoseInput input, float deltaSeconds) {
        ProceduralPoseState from = current == null ? ProceduralPoseState.ZERO : current;
        ProceduralPoseInput target = input == null ? ProceduralPoseInput.ZERO : input;
        float dt = Math.max(0.0f, Math.min(deltaSeconds, 0.25f));
        if (dt <= 0.0f) {
            return from;
        }

        float steerTarget = clamp(target.steerTarget(), -1.0f, 1.0f);
        float yawTarget = clamp(target.lookYawDeg(), -MAX_LOOK_YAW_DEGREES, MAX_LOOK_YAW_DEGREES);
        float pitchTarget = clamp(target.lookPitchDeg(), -MAX_LOOK_PITCH_DEGREES, MAX_LOOK_PITCH_DEGREES);

        float steer = approach(from.steer(), steerTarget, rate(from.steer(), steerTarget, STEER_IN_RATE, STEER_RETURN_RATE), dt);
        float yaw = approach(from.lookYawDeg(), yawTarget, rate(from.lookYawDeg(), yawTarget, LOOK_IN_RATE, LOOK_RETURN_RATE), dt);
        float pitch = approach(from.lookPitchDeg(), pitchTarget, rate(from.lookPitchDeg(), pitchTarget, LOOK_IN_RATE, LOOK_RETURN_RATE), dt);
        return new ProceduralPoseState(steer, yaw, pitch);
    }

    private static float rate(float current, float target, float inRate, float returnRate) {
        boolean returning = Math.abs(target) < Math.abs(current) || Math.signum(target) != Math.signum(current);
        return returning ? returnRate : inRate;
    }

    private static float approach(float current, float target, float rate, float dt) {
        float alpha = 1.0f - (float) Math.exp(-rate * dt);
        float next = current + (target - current) * alpha;
        return Math.abs(next - target) < 1.0e-4f ? target : next;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
