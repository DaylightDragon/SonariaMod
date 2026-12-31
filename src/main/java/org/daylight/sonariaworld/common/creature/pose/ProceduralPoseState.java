package org.daylight.sonariaworld.common.creature.pose;

/**
 * Smoothed procedural pose parameters shared by the server pose/hitbox evaluator and client rendering.
 *
 * <p>All angles are in degrees and describe the creature-local intent:
 * steer {@code [-MAX_STEER_INPUT..MAX_STEER_INPUT]} (positive = bend right; 1 = one full
 * {@code MAX_STEER_BEND_DEGREES} bend, higher values at high turn speeds), look yaw (positive = look
 * right), look pitch (positive = look down, matching Minecraft camera pitch).</p>
 */
public record ProceduralPoseState(float steer, float lookYawDeg, float lookPitchDeg) {
    public static final ProceduralPoseState ZERO = new ProceduralPoseState(0.0f, 0.0f, 0.0f);

    public boolean isZero() {
        return Math.abs(steer) < 1.0e-4f
            && Math.abs(lookYawDeg) < 1.0e-3f
            && Math.abs(lookPitchDeg) < 1.0e-3f;
    }

    public ProceduralPoseState lerp(ProceduralPoseState target, float t) {
        if (t <= 0.0f) {
            return this;
        }
        if (t >= 1.0f) {
            return target;
        }
        return new ProceduralPoseState(
            steer + (target.steer - steer) * t,
            lookYawDeg + (target.lookYawDeg - lookYawDeg) * t,
            lookPitchDeg + (target.lookPitchDeg - lookPitchDeg) * t
        );
    }
}
