package org.daylight.sonariaworld.client;

import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientMorphService {
    private static final Map<Integer, ClientMorphState> STATES = new ConcurrentHashMap<>();

    private ClientMorphService() {
    }

    public static void set(int entityId, boolean morphed, String species, int variant) {
        if (!morphed || species == null || species.isEmpty()) {
            STATES.remove(entityId);
        } else {
            STATES.put(entityId, new ClientMorphState(true, species, variant));
        }
    }

    public static ClientMorphState get(Player player) {
        if (!player.isAddedToLevel()) {
            return ClientMorphState.NONE;
        }
        return STATES.getOrDefault(player.getId(), ClientMorphState.NONE);
    }

    public static ClientMorphState get(int entityId) {
        return STATES.getOrDefault(entityId, ClientMorphState.NONE);
    }

    public static void clear() {
        STATES.clear();
    }
}
