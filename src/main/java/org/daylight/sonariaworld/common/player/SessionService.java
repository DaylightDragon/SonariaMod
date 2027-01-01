package org.daylight.sonariaworld.common.player;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * Minimal session phase service, easily extended by the future menu/map flow.
 */
public final class SessionService {
    private static final Map<PlayerId, SessionPhase> PHASES = new HashMap<>();

    private SessionService() {
    }

    public static SessionPhase phase(Player player) {
        return PHASES.getOrDefault(PlayerId.of(player), SessionPhase.PLAYING);
    }

    public static void setPhase(Player player, SessionPhase phase) {
        PHASES.put(PlayerId.of(player), phase);
    }

    public static void clearPlayer(Player player) {
        PHASES.remove(PlayerId.of(player));
    }

    public static void clear() {
        PHASES.clear();
    }
}
