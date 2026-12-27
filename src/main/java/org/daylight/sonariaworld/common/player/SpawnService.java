package org.daylight.sonariaworld.common.player;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent-able spawn point per player. Menu/map flow can call setSavedPoint/spawn later
 * without touching creature, morph or rendering code.
 */
public final class SpawnService {
    public record SpawnPoint(Identifier dimension, double x, double y, double z, float yaw, float pitch) {
    }

    private static final Map<UUID, SpawnPoint> SAVED_POINTS = new HashMap<>();

    private SpawnService() {
    }

    public static SpawnPoint getOrCreate(ServerPlayer player) {
        return SAVED_POINTS.computeIfAbsent(player.getUUID(), id -> new SpawnPoint(
            player.level().dimension().identifier(),
            player.getX(), player.getY(), player.getZ(),
            player.getYRot(), player.getXRot()
        ));
    }

    public static void setSavedPoint(ServerPlayer player, SpawnPoint point) {
        SAVED_POINTS.put(player.getUUID(), point);
    }

    public static boolean spawnAtSavedPoint(ServerPlayer player) {
        SpawnPoint point = getOrCreate(player);
        var server = player.level().getServer();
        if (server == null) {
            return false;
        }
        ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
            net.minecraft.core.registries.Registries.DIMENSION, point.dimension()
        ));
        if (level == null) {
            return false;
        }
        player.teleportTo(level, point.x(), point.y(), point.z(), java.util.Set.of(), point.yaw(), point.pitch(), false);
        return true;
    }

    public static void clear() {
        SAVED_POINTS.clear();
    }
}
