package org.daylight.sonariaworld.client.debug;

import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class HitboxDebugRenderer {
    private HitboxDebugRenderer() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent.AfterOpaqueFeatures event) {
        ClientHitboxDebugState.renderAll();
    }
}
