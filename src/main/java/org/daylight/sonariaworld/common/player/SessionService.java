package org.daylight.sonariaworld.common.player;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Minimal session phase service, easily extended by the future menu/map flow.
 */
public final class SessionService {
    private static final Map<UUID, SessionPhase> PHASES = new HashMap<>();

    private SessionService() {
    }

    public static SessionPhase phase(Player player) {
        return PHASES.getOrDefault(player.getUUID(), SessionPhase.PLAYING);
    }

    public static void setPhase(Player player, SessionPhase phase) {
        PHASES.put(player.getUUID(), phase);
    }

    public static void clear() {
        PHASES.clear();
    }
}
