package org.daylight.sonariaworld.common.player;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PlayerProfileService {
    private static final Map<UUID, PlayerProfile> PROFILES = new HashMap<>();

    private PlayerProfileService() {
    }

    public static PlayerProfile get(Player player) {
        return get(player.getUUID());
    }

    public static PlayerProfile get(UUID playerId) {
        return PROFILES.computeIfAbsent(playerId, id -> new PlayerProfile());
    }

    public static void clear() {
        PROFILES.clear();
    }
}
