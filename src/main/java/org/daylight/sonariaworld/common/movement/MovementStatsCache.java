package org.daylight.sonariaworld.common.movement;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Active creature movement stats per entity id, used by the Player#getSpeed mixin on both sides.
 * Keeping the speed separate from the vanilla MOVEMENT_SPEED attribute avoids side effects such as
 * the vanilla FOV modifier scaling with the movement speed attribute.
 */
public final class MovementStatsCache {
    private static final Map<Integer, CreatureMovementStats> ACTIVE = new ConcurrentHashMap<>();

    private MovementStatsCache() {
    }

    public static void set(int entityId, CreatureMovementStats stats) {
        ACTIVE.put(entityId, stats);
    }

    public static void remove(int entityId) {
        ACTIVE.remove(entityId);
    }

    public static CreatureMovementStats get(int entityId) {
        return ACTIVE.get(entityId);
    }

    public static void clear() {
        ACTIVE.clear();
    }
}
