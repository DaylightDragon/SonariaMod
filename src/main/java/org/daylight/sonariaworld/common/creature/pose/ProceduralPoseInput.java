package org.daylight.sonariaworld.common.creature.pose;

/**
 * Per-tick target inputs for {@link ProceduralPoseController}. Kept separate from
 * {@link ProceduralPoseState} so input providers (camera, steering, future pointer look-at/flight)
 * do not need to know limits or smoothing.
 */
public record ProceduralPoseInput(float steerTarget, float lookYawDeg, float lookPitchDeg) {
    public static final ProceduralPoseInput ZERO = new ProceduralPoseInput(0.0f, 0.0f, 0.0f);
}
