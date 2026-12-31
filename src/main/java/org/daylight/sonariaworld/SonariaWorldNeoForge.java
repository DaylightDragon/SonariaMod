package org.daylight.sonariaworld;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.common.NeoForge;
import org.daylight.sonariaworld.client.ClientSetup;
import org.daylight.sonariaworld.common.config.SonariaConfig;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.registry.EntityRegistry;
import org.daylight.sonariaworld.neoforge.commands.SonariaCommands;
import org.daylight.sonariaworld.neoforge.events.ServerEvents;
import org.daylight.sonariaworld.neoforge.network.NeoForgeNetwork;
import org.daylight.sonariaworld.neoforge.worldgen.WorldgenRegistry;

@Mod(SonariaWorldCommon.MOD_ID)
public final class SonariaWorldNeoForge {
    public SonariaWorldNeoForge(IEventBus modEventBus, ModContainer modContainer) {
        SonariaWorldCommon.LOGGER.info("Initializing {} on NeoForge", SonariaWorldCommon.MOD_ID);

        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.STARTUP, SonariaConfig.SPEC);
        CreatureDefinitions.init();
        EntityRegistry.ENTITY_TYPES.register(modEventBus);
        WorldgenRegistry.register(modEventBus);
        modEventBus.addListener(NeoForgeNetwork::register);
        modEventBus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) ->
            EntityRegistry.registerAttributes(event::put));

        NeoForge.EVENT_BUS.register(ServerEvents.class);
        NeoForge.EVENT_BUS.addListener(SonariaCommands::register);

        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            ClientSetup.register(modEventBus);
        }
    }
}
