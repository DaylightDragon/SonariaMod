package org.daylight.sonariaworld.client;

import net.minecraft.util.Mth;
import org.daylight.sonariaworld.common.movement.CreatureMovementStats;
import org.daylight.sonariaworld.common.movement.MovementMode;

public final class ClientMovementState {
    private static volatile MovementMode mode = MovementMode.DEFAULT;
    private static volatile CreatureMovementStats stats = CreatureMovementStats.DEFAULT;
    private static float bodyYaw;
    private static float bodyYawO;
    private static int bodyYawPlayerId = Integer.MIN_VALUE;

    private ClientMovementState() {
    }

    public static MovementMode mode() {
        return mode;
    }

    public static void setMode(MovementMode newMode) {
        mode = newMode == null ? MovementMode.DEFAULT : newMode;
    }

    public static CreatureMovementStats stats() {
        return stats;
    }

    public static void setStats(CreatureMovementStats newStats) {
        stats = newStats == null ? CreatureMovementStats.DEFAULT : newStats;
    }

    public static float currentBodyYaw() {
        return bodyYaw;
    }

    public static float interpolatedBodyYaw(float partialTick) {
        return Mth.rotLerp(partialTick, bodyYawO, bodyYaw);
    }

    public static float getOrInitBodyYaw(int playerId, float fallbackYaw) {
        if (bodyYawPlayerId != playerId) {
            bodyYawPlayerId = playerId;
            bodyYaw = fallbackYaw;
            bodyYawO = fallbackYaw;
        }
        return bodyYaw;
    }

    public static void setBodyYaw(int playerId, float yaw) {
        if (bodyYawPlayerId != playerId) {
            bodyYawPlayerId = playerId;
            bodyYaw = yaw;
            bodyYawO = yaw;
        } else {
            bodyYawO = bodyYaw;
            bodyYaw = yaw;
        }
    }

    public static void reset() {
        mode = MovementMode.DEFAULT;
        stats = CreatureMovementStats.DEFAULT;
        bodyYaw = 0.0f;
        bodyYawO = 0.0f;
        bodyYawPlayerId = Integer.MIN_VALUE;
    }
}
