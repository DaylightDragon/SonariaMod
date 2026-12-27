package org.daylight.sonariaworld.client;

import org.daylight.sonariaworld.common.movement.MovementMode;

public final class ClientMovementState {
    private static final float STRAFE_OPPOSITE_THRESHOLD_DEGREES = 100.0f;
    private static final float STRAFE_ALIGNED_THRESHOLD_DEGREES = 80.0f;

    private static volatile MovementMode mode = MovementMode.VANILLA_LIKE;
    private static float bodyYaw;
    private static int bodyYawPlayerId = Integer.MIN_VALUE;
    private static float strafeSign = 1.0f;

    private ClientMovementState() {
    }

    public static MovementMode mode() {
        return mode;
    }

    public static void setMode(MovementMode newMode) {
        mode = newMode == null ? MovementMode.VANILLA_LIKE : newMode;
    }

    public static float currentBodyYaw() {
        return bodyYaw;
    }

    public static float getOrInitBodyYaw(int playerId, float fallbackYaw) {
        if (bodyYawPlayerId != playerId) {
            bodyYawPlayerId = playerId;
            bodyYaw = fallbackYaw;
            strafeSign = 1.0f;
        }
        return bodyYaw;
    }

    public static void setBodyYaw(int playerId, float yaw) {
        if (bodyYawPlayerId != playerId) {
            bodyYawPlayerId = playerId;
            strafeSign = 1.0f;
        }
        bodyYaw = yaw;
    }

    /**
     * Decides whether third-person left/right should stay camera-relative (+1) or be mirrored (-1)
     * because the camera view direction is no longer close to the creature's forward direction.
     * Uses a dead-band around 90 degrees: the sign only flips past 100 degrees and returns below 80,
     * otherwise a pure strafe turn (which settles at exactly 90 degrees) would flip back and forth.
     */
    public static float updateStrafeSign(float cameraYaw, float bodyYaw) {
        float diff = cameraYaw - bodyYaw;
        diff %= 360.0f;
        if (diff >= 180.0f) {
            diff -= 360.0f;
        }
        if (diff < -180.0f) {
            diff += 360.0f;
        }
        float abs = Math.abs(diff);
        if (strafeSign > 0.0f) {
            if (abs > STRAFE_OPPOSITE_THRESHOLD_DEGREES) {
                strafeSign = -1.0f;
            }
        } else if (abs < STRAFE_ALIGNED_THRESHOLD_DEGREES) {
            strafeSign = 1.0f;
        }
        return strafeSign;
    }

    public static void resetStrafeSign() {
        strafeSign = 1.0f;
    }

    public static void reset() {
        bodyYaw = 0.0f;
        bodyYawPlayerId = Integer.MIN_VALUE;
        strafeSign = 1.0f;
    }
}
