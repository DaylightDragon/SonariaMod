package org.daylight.sonariaworld.client.debug;

import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.Vec3;
import org.daylight.sonariaworld.common.network.payload.DebugHitboxPayload;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientHitboxDebugState {
    private static final Map<Integer, List<DebugHitboxPayload.DebugBox>> BOXES = new ConcurrentHashMap<>();

    private ClientHitboxDebugState() {
    }

    public static void update(DebugHitboxPayload payload) {
        if (payload.ownerId() < 0 || payload.clear()) {
            if (payload.ownerId() < 0) {
                BOXES.clear();
            } else {
                BOXES.remove(payload.ownerId());
            }
            return;
        }
        BOXES.put(payload.ownerId(), List.copyOf(payload.boxes()));
    }

    public static void clear() {
        BOXES.clear();
    }

    public static boolean isEmpty() {
        return BOXES.isEmpty();
    }

    public static void renderAll() {
        if (BOXES.isEmpty()) {
            return;
        }
        for (List<DebugHitboxPayload.DebugBox> boxes : BOXES.values()) {
            for (DebugHitboxPayload.DebugBox box : boxes) {
                int color = box.kind() == 1
                    ? OrientedBoxGizmo.attackColor(box.active())
                    : OrientedBoxGizmo.hurtColor(box.active());
                Gizmos.addGizmo(new OrientedBoxGizmo(
                    new Vec3(box.center().x, box.center().y, box.center().z),
                    box.halfExtents(),
                    box.rotation(),
                    GizmoStyle.stroke(color, 2.0f)
                ));
            }
        }
    }
}
