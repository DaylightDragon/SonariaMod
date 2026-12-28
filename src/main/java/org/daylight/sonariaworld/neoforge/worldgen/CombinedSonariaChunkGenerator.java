package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.daylight.sonariaworld.common.worldgen.ArchDesertField;
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;
import org.daylight.sonariaworld.common.worldgen.RiverField;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Combined Sonaria world generator: uses every mod biome through {@link AllModBiomesBiomeSource} and routes each
 * chunk / column to the matching code-driven terrain generator. Regions are chunk-aligned, so one chunk never mixes
 * two biome generators. Unknown future mod biomes fall back to the Arch Desert mountain-free/landscape generator until
 * a dedicated route is added here.
 */
public final class CombinedSonariaChunkGenerator extends ChunkGenerator {
    public static final MapCodec<CombinedSonariaChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(CombinedSonariaChunkGenerator::new))
    );

    private final ArchDesertChunkGenerator archDelegate;
    private final LayeredPlateauChunkGenerator layeredDelegate;
    private final RedwoodsChunkGenerator redwoodsDelegate;
    private final ConcurrentHashMap<Long, RiverField> riverFields = new ConcurrentHashMap<>();

    public CombinedSonariaChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        int borderGrid = AllModBiomesBiomeSource.REGION_BLOCKS;
        this.archDelegate = new ArchDesertChunkGenerator(biomeSource, borderGrid);
        this.layeredDelegate = new LayeredPlateauChunkGenerator(biomeSource, borderGrid);
        this.redwoodsDelegate = new RedwoodsChunkGenerator(biomeSource, borderGrid, false);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets, RandomState randomState,
                                                    long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(randomState, legacyLevelSeed, this.getOrigin(randomState),
            this.biomeSource, Stream.empty());
    }

    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        // Spawn uses the first (alphabetically oldest/newest route) region: call the Arch calm-spawn search when that
        // biome occupies region (0,0), otherwise use the zero chunk inside that same region.
        if (biomePathAt(8, 8, randomState).equals("arch_desert")) {
            return this.archDelegate.getOrigin(randomState);
        }
        return new ChunkPos(8, 8);
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(
        ChunkAccess chunk,
        Blender blender,
        RandomState randomState,
        StructureManager structureManager,
        @Nullable WorldGenRegion carverBiomeRegion,
        Set<Holder<Biome>> possibleBiomes
    ) {
        long seed = randomState.seed();
        ChunkPos pos = chunk.getPos();
        int centerX = pos.getMinBlockX() + 8;
        int centerZ = pos.getMinBlockZ() + 8;
        String biomePath = biomePathAt(centerX, centerZ, randomState);
        boolean layered = biomePath.equals("layered_plateau_desert");
        boolean redwoods = biomePath.equals("redwoods");
        return CompletableFuture.supplyAsync(
            () -> {
                ChunkAccess built = redwoods ? this.redwoodsDelegate.buildOwnChunk(chunk, seed)
                    : (layered ? this.layeredDelegate.buildOwnChunk(chunk, seed)
                        : this.archDelegate.buildOwnChunk(chunk, seed));
                RiverField rivers = this.riverFields.computeIfAbsent(seed, this::createRiverField);
                RiverCarver.carveChunk(built, rivers,
                    redwoods ? RiverCarver.BankStyle.FOREST : RiverCarver.BankStyle.DESERT);
                return built;
            },
            Util.backgroundExecutor().forName("sonariaCombined")
        );
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        String biomePath = biomePathAt(x, z, randomState);
        if (biomePath.equals("layered_plateau_desert")) {
            return this.layeredDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (biomePath.equals("redwoods")) {
            return this.redwoodsDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        return this.archDelegate.getBaseColumn(x, z, heightAccessor, randomState);
    }

    private RiverField createRiverField(long seed) {
        ArchDesertField arch = new ArchDesertField(seed);
        RedwoodsField forest = new RedwoodsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        RiverField.TerrainHeight terrain = (x, z) -> {
            String path = this.biomePathAtBlock(x, z);
            return path.equals("redwoods") ? forest.baseHeight(x, z) : arch.baseHeight(x, z);
        };
        RiverField.Density density = (x, z) -> this.biomePathAtBlock(x, z).equals("redwoods") ? 1.0 : 0.25;
        return new RiverField(seed, terrain, density);
    }

    private String biomePathAtBlock(int blockX, int blockZ) {
        if (this.biomeSource instanceof AllModBiomesBiomeSource all) {
            return all.biomeAtBlock(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse("");
        }
        return "arch_desert";
    }

    private String biomePathAt(int blockX, int blockZ, RandomState randomState) {
        Holder<Biome> biome;
        if (this.biomeSource instanceof AllModBiomesBiomeSource all) {
            biome = all.biomeAtBlock(blockX, blockZ);
        } else {
            NoiseBiomeResolver resolver = this.biomeSource.createResolver(
                randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED));
            biome = resolver.getNoiseBiome(QuartPos.fromBlock(blockX), QuartPos.fromBlock(64),
                QuartPos.fromBlock(blockZ));
        }
        return biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
    }

    @Override
    public int getSeaLevel() {
        return org.daylight.sonariaworld.common.worldgen.ArchDesertField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return org.daylight.sonariaworld.common.worldgen.ArchDesertField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return org.daylight.sonariaworld.common.worldgen.ArchDesertField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 76;
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        ChunkPos center = region.getCenter();
        BlockPos sourcePos = center.getWorldPosition().atY(region.getMaxY());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(region.getSeed(), center.getMinBlockX(), center.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(region, sourcePos, center, random);
    }

    @Override
    public void addDebugScreenInfo(BiConsumer<String, String> addFact, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        addFact.accept("Sonaria generator", "combined all-mod-biomes (" + biomePathAt(feetPos.getX(), feetPos.getZ(), randomState)
            + ")");
    }
}
