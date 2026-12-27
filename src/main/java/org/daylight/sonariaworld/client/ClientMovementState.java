package org.daylight.sonariaworld.client;

import org.daylight.sonariaworld.common.movement.MovementMode;

public final class ClientMovementState {
    private static volatile MovementMode mode = MovementMode.VANILLA_LIKE;
    private static float bodyYaw;
    private static int bodyYawPlayerId = Integer.MIN_VALUE;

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
        }
        return bodyYaw;
    }

    public static void setBodyYaw(int playerId, float yaw) {
        if (bodyYawPlayerId != playerId) {
            bodyYawPlayerId = playerId;
        }
        bodyYaw = yaw;
    }

    public static void reset() {
        bodyYaw = 0.0f;
        bodyYawPlayerId = Integer.MIN_VALUE;
    }
}
