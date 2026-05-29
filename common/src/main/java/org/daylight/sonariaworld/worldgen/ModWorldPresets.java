package org.daylight.sonariaworld.worldgen;

import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.daylight.sonariaworld.SonariaWorld;
import net.minecraft.core.Holder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

import java.util.Map;

public class ModWorldPresets {
//    public static final ResourceKey<WorldPreset> SONARIA_WORLD = ResourceKey.create(
//            Registries.WORLD_PRESET,
//            Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "sonaria_world")
//    );
//
//    public static void bootstrap(BootstrapContext<WorldPreset> context) {
//        // Получаем необходимые лукапы
//        var dimensionTypeLookup = context.lookup(Registries.DIMENSION_TYPE);
//        var noiseSettingsLookup = context.lookup(Registries.NOISE_SETTINGS);
//        var biomeLookup = context.lookup(Registries.BIOME);
//        var multiNoiseLookup = context.lookup(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
//
//        // Получаем холдеры для типов измерений
//        Holder<DimensionType> overworldDimensionType = dimensionTypeLookup
//                .getOrThrow(BuiltinDimensionTypes.OVERWORLD);
//        Holder<DimensionType> netherDimensionType = dimensionTypeLookup
//                .getOrThrow(BuiltinDimensionTypes.NETHER);
//        Holder<DimensionType> endDimensionType = dimensionTypeLookup
//                .getOrThrow(BuiltinDimensionTypes.END);
//
//        // Создаём кастомный BiomeSource для Overworld
//        ImageBiomeSource customBiomeSource = new ImageBiomeSource(
//                biomeLookup.getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS),
//                biomeLookup.getOrThrow(net.minecraft.world.level.biome.Biomes.DESERT),
//                biomeLookup.getOrThrow(net.minecraft.world.level.biome.Biomes.FOREST),
//                biomeLookup.getOrThrow(net.minecraft.world.level.biome.Biomes.OCEAN)
//        );
//
//        // Получаем настройки шума для Overworld
//        Holder<NoiseGeneratorSettings> overworldNoise = noiseSettingsLookup
//                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
//
//        // Создаём кастомный Overworld с вашим генератором биомов
//        LevelStem customOverworld = new LevelStem(
//                overworldDimensionType,
//                new NoiseBasedChunkGenerator(customBiomeSource, overworldNoise)
//        );
//
//        // Создаём стандартный Nether
//        Holder<MultiNoiseBiomeSourceParameterList> netherPreset = multiNoiseLookup
//                .getOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER);
//        MultiNoiseBiomeSource netherBiomeSource = MultiNoiseBiomeSource.createFromPreset(netherPreset);
//        Holder<NoiseGeneratorSettings> netherNoise = noiseSettingsLookup
//                .getOrThrow(NoiseGeneratorSettings.NETHER);
//        LevelStem nether = new LevelStem(
//                netherDimensionType,
//                new NoiseBasedChunkGenerator(netherBiomeSource, netherNoise)
//        );
//
//        // Создаём стандартный End
//        var endBiomeSource = new FixedBiomeSource(biomeLookup.getOrThrow(net.minecraft.world.level.biome.Biomes.THE_END));
//        Holder<NoiseGeneratorSettings> endNoise = noiseSettingsLookup
//                .getOrThrow(NoiseGeneratorSettings.END);
//        LevelStem end = new LevelStem(
//                endDimensionType,
//                new NoiseBasedChunkGenerator(endBiomeSource, endNoise)
//        );
//
//        // Регистрируем пресет
//        WorldPreset preset = new WorldPreset(Map.of(
//                LevelStem.OVERWORLD, customOverworld,
//                LevelStem.NETHER, nether,
//                LevelStem.END, end
//        ));
//
//        System.out.println("Registering a preset");
//        context.register(SONARIA_WORLD, preset);
//    }
}
