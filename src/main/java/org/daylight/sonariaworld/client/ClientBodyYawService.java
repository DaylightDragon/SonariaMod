package org.daylight.sonariaworld.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientBodyYawService {
    private static final Map<Integer, Float> BODY_YAW = new ConcurrentHashMap<>();

    private ClientBodyYawService() {
    }

    public static void set(int entityId, float bodyYaw) {
        BODY_YAW.put(entityId, bodyYaw);
    }

    public static float get(int entityId, float fallback) {
        return BODY_YAW.getOrDefault(entityId, fallback);
    }

    public static void clear() {
        BODY_YAW.clear();
    }
}
