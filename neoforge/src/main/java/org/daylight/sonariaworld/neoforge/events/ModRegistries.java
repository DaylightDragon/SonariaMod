package org.daylight.sonariaworld.neoforge.events;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.daylight.sonariaworld.SonariaWorld;
import org.daylight.sonariaworld.worldgen.ImageBiomeSource;

@EventBusSubscriber(modid = SonariaWorld.MOD_ID)
public class ModRegistries {
    @SubscribeEvent
    public static void onRegisterBiomeSources(RegisterEvent event) {
        if (event.getRegistryKey().equals(Registries.BIOME_SOURCE)) {
            System.out.println("RegisterEvent BIOME_SOURCE");
            event.register(
                    Registries.BIOME_SOURCE,
                    helper -> helper.register(
                            Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "image_biome_source"),
                            ImageBiomeSource.CODEC
                    )
            );
        }
    }
}
