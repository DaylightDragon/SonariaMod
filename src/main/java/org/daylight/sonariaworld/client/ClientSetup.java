package org.daylight.sonariaworld.client;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import net.neoforged.neoforge.common.NeoForge;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.client.debug.HitboxDebugRenderer;
import org.daylight.sonariaworld.client.render.LissiceousEntityRenderer;
import org.daylight.sonariaworld.client.render.OlatuaEntityRenderer;
import org.daylight.sonariaworld.common.registry.EntityRegistry;

/**
 * Client-only bootstrap. Only referenced from the server-guarded branch in the main mod class.
 */
public final class ClientSetup {
    private ClientSetup() {
    }

    public static void register(IEventBus modEventBus) {
        DependentDeferredRegister.EntityRenderers renderers =
            DependentDeferredRegister.createEntityRenderers(SonariaWorldCommon.MOD_ID);
        renderers.registerRenderer(EntityRegistry.OLATUA, OlatuaEntityRenderer::new);
        renderers.registerRenderer(EntityRegistry.LISSICEOUS, LissiceousEntityRenderer::new);
        renderers.register(modEventBus);

        NeoForge.EVENT_BUS.addListener(ClientEvents::onEntitySize);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(HitboxDebugRenderer::onRenderLevelStage);
    }
}
