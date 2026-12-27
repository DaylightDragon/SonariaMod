package org.daylight.sonariaworld.client.debug;

import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.Vec3;
import org.daylight.sonariaworld.common.network.payload.DebugHitboxPayload;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientHitboxDebugState {
    /** Server sends hitbox snapshots once per server tick (20 TPS). */
    private static final float SERVER_TICK_NANOS = 50_000_000.0f;

    private static final Map<Integer, OwnerState> OWNERS = new ConcurrentHashMap<>();

    private ClientHitboxDebugState() {
    }

    public static void update(DebugHitboxPayload payload) {
        if (payload.ownerId() < 0 || payload.clear()) {
            if (payload.ownerId() < 0) {
                OWNERS.clear();
            } else {
                OWNERS.remove(payload.ownerId());
            }
            return;
        }
        List<DebugHitboxPayload.DebugBox> boxes = List.copyOf(payload.boxes());
        long now = System.nanoTime();
        OWNERS.compute(payload.ownerId(), (id, existing) -> {
            if (existing == null) {
                return new OwnerState(boxes, boxes, now);
            }
            existing.previous = existing.current;
            existing.current = boxes;
            existing.lastUpdateNanos = now;
            return existing;
        });
    }

    public static void clear() {
        OWNERS.clear();
    }

    public static boolean isEmpty() {
        return OWNERS.isEmpty();
    }

    /**
     * Adds a single per-tick gizmo that reads the latest snapshots and interpolates them on every
     * rendered frame, so the boxes are smooth even though the server sends 20 updates per second.
     */
    public static void renderAll() {
        if (OWNERS.isEmpty()) {
            return;
        }
        Gizmos.addGizmo(new HitboxDebugGizmo());
    }

    static void emitAll(GizmoPrimitives primitives, float alphaMultiplier) {
        if (OWNERS.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        for (OwnerState owner : OWNERS.values()) {
            List<DebugHitboxPayload.DebugBox> current = owner.current;
            if (current.isEmpty()) {
                continue;
            }

            float alpha = Math.clamp((now - owner.lastUpdateNanos) / SERVER_TICK_NANOS, 0.0f, 1.0f);
            Map<String, DebugHitboxPayload.DebugBox> previousById = null;
            if (owner.previous != current && alpha < 1.0f && !owner.previous.isEmpty()) {
                previousById = new HashMap<>(owner.previous.size());
                for (DebugHitboxPayload.DebugBox box : owner.previous) {
                    previousById.put(box.id(), box);
                }
            }

            for (DebugHitboxPayload.DebugBox box : current) {
                Vector3f center = new Vector3f(box.center());
                Vector3f halfExtents = new Vector3f(box.halfExtents());
                Quaternionf rotation = new Quaternionf(box.rotation());

                DebugHitboxPayload.DebugBox previous = previousById == null ? null : previousById.get(box.id());
                if (previous != null) {
                    center = new Vector3f(previous.center()).lerp(box.center(), alpha);
                    halfExtents = new Vector3f(previous.halfExtents()).lerp(box.halfExtents(), alpha);
                    rotation = new Quaternionf(previous.rotation()).slerp(box.rotation(), alpha);
                }

                int color = box.kind() == 1
                    ? OrientedBoxGizmo.attackColor(box.active())
                    : OrientedBoxGizmo.hurtColor(box.active());
                OrientedBoxGizmo gizmo = new OrientedBoxGizmo(
                    new Vec3(center.x, center.y, center.z),
                    halfExtents,
                    rotation,
                    GizmoStyle.stroke(color, 2.0f)
                );
                gizmo.emit(primitives, alphaMultiplier);
            }
        }
    }

    private static final class OwnerState {
        private List<DebugHitboxPayload.DebugBox> previous;
        private List<DebugHitboxPayload.DebugBox> current;
        private long lastUpdateNanos;

        private OwnerState(List<DebugHitboxPayload.DebugBox> previous,
                           List<DebugHitboxPayload.DebugBox> current,
                           long lastUpdateNanos) {
            this.previous = previous;
            this.current = current;
            this.lastUpdateNanos = lastUpdateNanos;
        }
    }
}
