package org.daylight.sonariaworld.common.creature.pose;

/**
 * Global default limits, weights and speeds for the automatic procedural pose layer.
 *
 * <p>No per-creature numbers are required: the rig is derived from the model's rest skeleton.
 * Edit these constants only when tuning the feel of all creatures; per-creature overrides can be
 * added later without touching the rig math.</p>
 */
public final class ProceduralPoseController {
    /** Bend angle in degrees at a bone whose steer weight magnitude is 1 when steer input is 1 (tail tip / head). */
    public static final float MAX_STEER_BEND_DEGREES = 30.0f;
    /**
     * Actual body turn speed (degrees/second) at which turn-rate steering reaches magnitude 1.
     * 120 deg/s equals the default 6 deg/tick creature turn speed.
     */
    public static final float STEER_FULL_TURN_SPEED_DEG_PER_SEC = 120.0f;
    /**
     * Maximum steer magnitude. Values above 1 let turn speeds above {@link #STEER_FULL_TURN_SPEED_DEG_PER_SEC}
     * bend the body further: effective max angle = MAX_STEER_BEND_DEGREES * MAX_STEER_INPUT
     * (default 4.0 -> 120 degrees at 480+ deg/s; 20 deg/tick = 400 deg/s gives steer ~3.33 -> ~100 degrees
     * during a sustained spin). Raise/lower this to taste.
     */
    public static final float MAX_STEER_INPUT = 4.0f;
    public static final float MAX_LOOK_YAW_DEGREES = 65.0f;
    public static final float MAX_LOOK_PITCH_DEGREES = 40.0f;

    /**
     * Steer bend weight curve from tail tip to head tip.
     *
     * <p>Flat pairs of {@code {longitudinal s, weight}}: {@code s = -1} is the tail tip, {@code s = 0}
     * the torso anchor (always straight) and {@code s = +1} the head end. The weight is a signed
     * multiplier of {@link #MAX_STEER_BEND_DEGREES}; negative values keep the tail on the opposite
     * side of the bend, positive values bend the front. Values between control points are blended with
     * smoothstep, so editing any pair retunes that body region (tail tip, mid tail, tail base, hips,
     * chest, neck, head) without touching the rig code.</p>
     */
    public static final float[] STEER_WEIGHT_CURVE = {
        -1.00f, -1.00f, // tail tip
        -0.70f, -0.78f, // middle tail
        -0.40f, -0.58f, // tail base
        -0.32f, -0.48f, // tail root
        -0.26f, -0.42f, // pre-tail body
        -0.19f, -0.34f, // end body
        -0.11f, -0.24f, // middle body
         0.00f,  0.00f, // torso anchor
         0.45f,  0.30f, // front body / neck base
         0.70f,  0.68f, // neck
         1.00f,  1.00f, // head end
    };

    /** Look-at starts blending in from this longitudinal coordinate (0 = torso, 1 = head end). */
    public static final float LOOK_START = 0.30f;

    /**
     * When steering, look-at yaw would pull the head opposite to the body bend in TANK (the body turns
     * away from the camera). 1 = fully suppress camera yaw look-at while steering, 0 = independent.
     */
    public static final float STEER_LOOK_YAW_SUPPRESSION = 1.0f;
    /** Steer magnitude above which yaw look-at is fully suppressed (when suppression is 1). */
    public static final float STEER_LOOK_SUPPRESS_FULL = 0.25f;

    /** Exponential response rates (1/s); input-build is faster than idle relaxation. */
    public static final float STEER_IN_RATE = 12.0f;
    public static final float STEER_RETURN_RATE = 5.0f;
    public static final float LOOK_IN_RATE = 9.0f;
    public static final float LOOK_RETURN_RATE = 5.0f;

    private ProceduralPoseController() {
    }

    /** Signed steer field weight for longitudinal coordinate {@code s} in [-1, 1]. */
    public static float steerWeight(float s) {
        int points = STEER_WEIGHT_CURVE.length / 2;
        if (points <= 0) {
            return 0.0f;
        }
        float clamped = clamp(s, -1.0f, 1.0f);
        if (clamped <= STEER_WEIGHT_CURVE[0]) {
            return STEER_WEIGHT_CURVE[1];
        }
        for (int i = 1; i < points; i++) {
            float s0 = STEER_WEIGHT_CURVE[(i - 1) * 2];
            float s1 = STEER_WEIGHT_CURVE[i * 2];
            if (clamped <= s1) {
                float span = s1 - s0;
                float w0 = STEER_WEIGHT_CURVE[(i - 1) * 2 + 1];
                float w1 = STEER_WEIGHT_CURVE[i * 2 + 1];
                if (span <= 1.0e-6f) {
                    return w1;
                }
                float t = (clamped - s0) / span;
                t = t * t * (3.0f - 2.0f * t);
                return w0 + (w1 - w0) * t;
            }
        }
        return STEER_WEIGHT_CURVE[(points - 1) * 2 + 1];
    }

    public static ProceduralPoseState tick(ProceduralPoseState current, ProceduralPoseInput input, float deltaSeconds) {
        ProceduralPoseState from = current == null ? ProceduralPoseState.ZERO : current;
        ProceduralPoseInput target = input == null ? ProceduralPoseInput.ZERO : input;
        float dt = Math.max(0.0f, Math.min(deltaSeconds, 0.25f));
        if (dt <= 0.0f) {
            return from;
        }

        float steerTarget = clamp(target.steerTarget(), -MAX_STEER_INPUT, MAX_STEER_INPUT);
        float yawTarget = clamp(target.lookYawDeg(), -MAX_LOOK_YAW_DEGREES, MAX_LOOK_YAW_DEGREES);
        float pitchTarget = clamp(target.lookPitchDeg(), -MAX_LOOK_PITCH_DEGREES, MAX_LOOK_PITCH_DEGREES);

        // While steering, suppress camera-yaw look-at so it cannot cancel the body bend.
        float suppression = clamp(STEER_LOOK_YAW_SUPPRESSION, 0.0f, 1.0f)
            * smoothstep(0.0f, Math.max(0.02f, STEER_LOOK_SUPPRESS_FULL), Math.abs(steerTarget));
        yawTarget *= 1.0f - suppression;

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

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
