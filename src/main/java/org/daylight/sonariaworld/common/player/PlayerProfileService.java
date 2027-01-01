package org.daylight.sonariaworld.common.player;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

public final class PlayerProfileService {
    private static final Map<PlayerId, PlayerProfile> PROFILES = new HashMap<>();

    private PlayerProfileService() {
    }

    public static PlayerProfile get(Player player) {
        return get(PlayerId.of(player));
    }

    public static PlayerProfile get(PlayerId playerId) {
        return PROFILES.computeIfAbsent(playerId, id -> new PlayerProfile());
    }

    public static void clear() {
        PROFILES.clear();
    }
}
