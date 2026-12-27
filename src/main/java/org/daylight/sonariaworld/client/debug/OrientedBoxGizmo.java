package org.daylight.sonariaworld.client.debug;

import net.minecraft.util.ARGB;
import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public record OrientedBoxGizmo(
    Vec3 center,
    Vector3f halfSize,
    Quaternionf rotation,
    GizmoStyle style
) implements Gizmo {
    @Override
    public void emit(GizmoPrimitives p, float tickDelta) {
        Vector3f[] corners = new Vector3f[]{
            new Vector3f(-halfSize.x, -halfSize.y, -halfSize.z),
            new Vector3f(halfSize.x, -halfSize.y, -halfSize.z),
            new Vector3f(halfSize.x, halfSize.y, -halfSize.z),
            new Vector3f(-halfSize.x, halfSize.y, -halfSize.z),
            new Vector3f(-halfSize.x, -halfSize.y, halfSize.z),
            new Vector3f(halfSize.x, -halfSize.y, halfSize.z),
            new Vector3f(halfSize.x, halfSize.y, halfSize.z),
            new Vector3f(-halfSize.x, halfSize.y, halfSize.z),
        };
        Vector3f[] world = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            Vector3f v = new Vector3f(corners[i]);
            v.rotate(rotation);
            v.add((float) center.x, (float) center.y, (float) center.z);
            world[i] = v;
        }
        edge(p, world, 0, 1);
        edge(p, world, 1, 2);
        edge(p, world, 2, 3);
        edge(p, world, 3, 0);
        edge(p, world, 4, 5);
        edge(p, world, 5, 6);
        edge(p, world, 6, 7);
        edge(p, world, 7, 4);
        edge(p, world, 0, 4);
        edge(p, world, 1, 5);
        edge(p, world, 2, 6);
        edge(p, world, 3, 7);
    }

    private void edge(GizmoPrimitives p, Vector3f[] w, int a, int b) {
        p.addLine(new Vec3(w[a]), new Vec3(w[b]), style.multipliedStroke(1.0f), style.strokeWidth());
    }

    public static int hurtColor(boolean active) {
        return ARGB.colorFromFloat(active ? 1.0f : 0.75f, 0.25f, 0.85f, 0.45f);
    }

    public static int attackColor(boolean active) {
        return active
            ? ARGB.colorFromFloat(1.0f, 1.0f, 0.25f, 0.15f)
            : ARGB.colorFromFloat(0.55f, 1.0f, 0.55f, 0.15f);
    }
}
