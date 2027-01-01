package org.daylight.sonariaworld.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import net.neoforged.neoforge.common.NeoForge;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.client.hud.BodyOrientationHudComponent;
import org.daylight.sonariaworld.client.hud.HudOverlayManager;
import org.daylight.sonariaworld.client.render.LissiceousEntityRenderer;
import org.daylight.sonariaworld.client.render.OlatuaEntityRenderer;
import org.daylight.sonariaworld.common.registry.EntityRegistry;

/**
 * Client-only bootstrap. Only referenced from the server-guarded branch in the main mod class.
 */
public final class ClientSetup {
    public static final KeyMapping TOGGLE_MOVEMENT_MODE = new KeyMapping(
        "key.sonaria.toggle_movement_mode",
        InputConstants.KEY_GRAVE,
        KeyMapping.Category.MOVEMENT
    );
    public static final KeyMapping OPEN_MENU = new KeyMapping(
        "key.sonaria.open_menu",
        InputConstants.KEY_M,
        KeyMapping.Category.MOVEMENT
    );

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
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
            ClientSessionFlowManager.onLoggingOut());

        HudOverlayManager.register(new BodyOrientationHudComponent());
        modEventBus.addListener(ClientSetup::registerHudLayers);
        modEventBus.addListener(ClientSetup::registerKeyMappings);
    }

    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_MOVEMENT_MODE);
        event.register(OPEN_MENU);
    }

    private static void registerHudLayers(RegisterHudLayersEvent event) {
        event.registerAboveAll(
            Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, "hud_overlays"),
            HudOverlayManager::render
        );
    }
}
