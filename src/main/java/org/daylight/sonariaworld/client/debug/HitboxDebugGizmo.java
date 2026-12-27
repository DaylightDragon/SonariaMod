package org.daylight.sonariaworld.client.debug;

import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;

/**
 * One gizmo per client tick; {@link #emit} is evaluated every rendered frame and draws the
 * currently interpolated server hitbox snapshots.
 */
public final class HitboxDebugGizmo implements Gizmo {
    @Override
    public void emit(GizmoPrimitives primitives, float alphaMultiplier) {
        ClientHitboxDebugState.emitAll(primitives, alphaMultiplier);
    }
}
