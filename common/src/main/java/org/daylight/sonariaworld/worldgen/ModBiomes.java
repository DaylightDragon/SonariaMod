package org.daylight.sonariaworld.worldgen;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.*;
import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.SonariaWorld;

public class ModBiomes {
    public static final ResourceKey<Biome> MY_BIOME =
            ResourceKey.create(
                    Registries.BIOME,
                    Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "my_biome")
            );

    public static void bootstrap(BootstrapContext<Biome> context) {
        context.register(MY_BIOME, createBiome(context));
//        HolderGetter<Biome> holdergetter = context.lookup(Registries.BIOME);
//        Holder.Reference<Biome> a = holdergetter.getOrThrow(Biomes.PLAINS);
    }

    private static Biome createBiome(BootstrapContext<Biome> context) {
        MobSpawnSettings mobSpawnSettings = new MobSpawnSettings.Builder().build();
        BiomeGenerationSettings generationSettings = new BiomeGenerationSettings.PlainBuilder().build();

        return new Biome.BiomeBuilder()
                .temperature(0.8F)
                .downfall(0.4F)
                .specialEffects(new BiomeSpecialEffects.Builder()
                        .waterColor(0x3F76E4)
//                        .waterFogColor(0x050533)
//                        .fogColor(0xC0D8FF)
//                        .skyColor(0x78A7FF)
                        .build())
                .mobSpawnSettings(mobSpawnSettings)
                .generationSettings(generationSettings)
                .build();
    }
}
