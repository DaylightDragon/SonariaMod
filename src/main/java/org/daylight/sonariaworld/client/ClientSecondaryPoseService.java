package org.daylight.sonariaworld.client;

import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import org.daylight.sonariaworld.common.creature.pose.ProceduralPoseState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side interpolated mirror of the server's smoothed procedural pose state.
 * Rendering reads {@link #get(int)} and GeckoLib receives it through {@link #RENDER_POSE_TICKET}.
 */
public final class ClientSecondaryPoseService {
    /** How long a received server pose is interpolated over; server updates at 20 Hz. */
    private static final long INTERPOLATION_NANOS = 50_000_000L;

    public static final DataTicket<ProceduralPoseState> RENDER_POSE_TICKET =
        DataTickets.create("sonaria_secondary_pose", ProceduralPoseState.class);

    private static final Map<Integer, Entry> ENTRIES = new ConcurrentHashMap<>();

    private ClientSecondaryPoseService() {
    }

    public static void set(int entityId, ProceduralPoseState target) {
        long now = System.nanoTime();
        ProceduralPoseState safe = target == null ? ProceduralPoseState.ZERO : target;
        ENTRIES.compute(entityId, (id, existing) -> {
            ProceduralPoseState from = existing == null ? safe : existing.sample(now);
            return new Entry(from, safe, now);
        });
    }

    public static ProceduralPoseState get(int entityId) {
        Entry entry = ENTRIES.get(entityId);
        return entry == null ? ProceduralPoseState.ZERO : entry.sample(System.nanoTime());
    }

    public static void remove(int entityId) {
        ENTRIES.remove(entityId);
    }

    public static void clear() {
        ENTRIES.clear();
    }

    private record Entry(ProceduralPoseState from, ProceduralPoseState to, long startNanos) {
        ProceduralPoseState sample(long now) {
            float t = (float) ((now - startNanos) / (double) INTERPOLATION_NANOS);
            if (t <= 0.0f) {
                return from;
            }
            if (t >= 1.0f) {
                return to;
            }
            return from.lerp(to, t);
        }
    }
}
