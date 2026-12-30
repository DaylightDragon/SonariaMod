package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.daylight.sonariaworld.SonariaWorldCommon;

/**
 * Codec / feature type registrations used by the code-driven worldgen (datapack JSON refers to these ids).
 */
public final class WorldgenRegistry {
    public static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
        DeferredRegister.create(Registries.CHUNK_GENERATOR, SonariaWorldCommon.MOD_ID);
    public static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
        DeferredRegister.create(Registries.BIOME_SOURCE, SonariaWorldCommon.MOD_ID);
    public static final DeferredRegister<MapCodec<? extends Feature>> FEATURE_TYPES =
        DeferredRegister.create(Registries.FEATURE_TYPE, SonariaWorldCommon.MOD_ID);

    static {
        CHUNK_GENERATORS.register("arch_desert", () -> ArchDesertChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("oasis", () -> OasisChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("layered_plateau_desert", () -> LayeredPlateauChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("redwoods", () -> RedwoodsChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("tundra", () -> TundraChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("swamp", () -> SwampChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("extinct_volcano", () -> VolcanoChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("plains", () -> PlainsChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("mountains", () -> MountainsChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("flower_cave", () -> FlowerCaveChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("floating_islands", () -> FloatingIslandsChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("all_biomes", () -> CombinedSonariaChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("anchors", () -> AnchorSonariaChunkGenerator.CODEC);
        BIOME_SOURCES.register("all_mod_biomes", () -> AllModBiomesBiomeSource.CODEC);
        BIOME_SOURCES.register("anchor_biomes", () -> AnchorBiomeSource.CODEC);
        FEATURE_TYPES.register("palm_tree", () -> PalmTreeFeature.CODEC);
        FEATURE_TYPES.register("redwood_tree", () -> RedwoodTreeFeature.CODEC);
        FEATURE_TYPES.register("redwood_bush", () -> RedwoodBushFeature.CODEC);
        FEATURE_TYPES.register("tundra_tree", () -> TundraTreeFeature.CODEC);
        FEATURE_TYPES.register("swamp_tree", () -> SwampTreeFeature.CODEC);
        FEATURE_TYPES.register("swamp_mushroom", () -> SwampMushroomFeature.CODEC);
        FEATURE_TYPES.register("swamp_bush", () -> SwampBushFeature.CODEC);
        FEATURE_TYPES.register("plains_tree", () -> PlainsTreeFeature.CODEC);
    }

    private WorldgenRegistry() {
    }

    public static void register(IEventBus modEventBus) {
        CHUNK_GENERATORS.register(modEventBus);
        BIOME_SOURCES.register(modEventBus);
        FEATURE_TYPES.register(modEventBus);
    }
}
