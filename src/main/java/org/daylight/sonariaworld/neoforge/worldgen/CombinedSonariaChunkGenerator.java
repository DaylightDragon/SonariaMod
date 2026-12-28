package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.daylight.sonariaworld.common.worldgen.ArchDesertField;
import org.daylight.sonariaworld.common.worldgen.BiomeBorderField;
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
    private static final double SURFACE_TRANSITION_WIDTH = 28.0;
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
        String spawnBiome = biomePathAt(8, 8, randomState);
        if (spawnBiome.equals("arch_desert")) {
            return this.archDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("layered_plateau_desert")) {
            return this.layeredDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("redwoods")) {
            return this.redwoodsDelegate.getOrigin(randomState);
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
                this.applyBorderSurfaceOverride(built, biomePath);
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

    /**
     * Continuous biome borders cut through chunks; when a chunk was terrain-generated with the neighbouring biome's
     * palette (desert sand vs Redwoods soil), convert the surface cap column-by-column to the continuous biome at
     * that column. This makes the ground-material / grass-tint border organic instead of following chunk edges.
     */
    private void applyBorderSurfaceOverride(ChunkAccess chunk, String chunkBiomePath) {
        boolean chunkForest = chunkBiomePath.equals("redwoods");
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    boolean colForest = this.biomePathAtBlock(x, z).equals("redwoods");
                    boolean targetForest = colForest;
                    double borderDistance = BiomeBorderField.borderDistanceWarped(x, z,
                        AllModBiomesBiomeSource.REGION_BLOCKS);
                    if (borderDistance < SURFACE_TRANSITION_WIDTH) {
                        double p = Math.max(0.0, Math.min(1.0, borderDistance / SURFACE_TRANSITION_WIDTH));
                        if (BiomeBorderField.patchNoise(x, z) > p * p) {
                            targetForest = !targetForest;
                        }
                    }
                    if (targetForest == chunkForest) {
                        continue;
                    }
                    int top = -1;
                    for (int y = RedwoodsField.MAX_Y; y > RedwoodsField.MIN_Y; y--) {
                        BlockState state = getSectionState(chunk, sections, lx, y, lz);
                        if (!state.isAir() && !state.is(Blocks.WATER) && !state.is(Blocks.LAVA)) {
                            top = y;
                            break;
                        }
                    }
                    if (top < 0 || getSectionState(chunk, sections, lx, top + 1, lz).is(Blocks.WATER)) {
                        continue;
                    }
                    BlockState topState = getSectionState(chunk, sections, lx, top, lz);
                    int h = Math.floorMod((x * 73856093) ^ (z * 19349663), 100);
                    if (targetForest) {
                        if (!(topState.is(Blocks.SAND) || topState.is(Blocks.RED_SAND)
                            || topState.is(Blocks.SANDSTONE) || topState.is(Blocks.RED_SANDSTONE))) {
                            continue;
                        }
                        BlockState forestTop = h < 46 ? Blocks.GRASS_BLOCK.defaultBlockState()
                            : (h < 68 ? Blocks.PODZOL.defaultBlockState()
                                : (h < 83 ? Blocks.MOSS_BLOCK.defaultBlockState()
                                    : (h < 93 ? Blocks.COARSE_DIRT.defaultBlockState()
                                        : Blocks.ROOTED_DIRT.defaultBlockState())));
                        setSectionState(chunk, sections, lx, top, lz, forestTop);
                        for (int d = 1; d <= 3; d++) {
                            BlockState below = getSectionState(chunk, sections, lx, top - d, lz);
                            if (below.is(Blocks.SAND) || below.is(Blocks.RED_SAND) || below.is(Blocks.SANDSTONE)
                                || below.is(Blocks.RED_SANDSTONE) || below.is(Blocks.SMOOTH_SANDSTONE)
                                || below.is(Blocks.CUT_SANDSTONE) || below.is(Blocks.SMOOTH_RED_SANDSTONE)
                                || below.is(Blocks.CUT_RED_SANDSTONE)) {
                                setSectionState(chunk, sections, lx, top - d, lz,
                                    (d == 2 && h > 60 ? Blocks.PODZOL.defaultBlockState()
                                        : Blocks.DIRT.defaultBlockState()));
                            }
                        }
                    } else {
                        if (!(topState.is(Blocks.GRASS_BLOCK) || topState.is(Blocks.PODZOL)
                            || topState.is(Blocks.MOSS_BLOCK) || topState.is(Blocks.COARSE_DIRT)
                            || topState.is(Blocks.ROOTED_DIRT) || topState.is(Blocks.DIRT))) {
                            continue;
                        }
                        BlockState sandTop = h < 56 ? Blocks.SAND.defaultBlockState()
                            : (h < 86 ? Blocks.RED_SAND.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState());
                        setSectionState(chunk, sections, lx, top, lz, sandTop);
                        for (int d = 1; d <= 3; d++) {
                            BlockState below = getSectionState(chunk, sections, lx, top - d, lz);
                            if (below.is(Blocks.GRASS_BLOCK) || below.is(Blocks.PODZOL) || below.is(Blocks.MOSS_BLOCK)
                                || below.is(Blocks.COARSE_DIRT) || below.is(Blocks.ROOTED_DIRT)
                                || below.is(Blocks.DIRT)) {
                                setSectionState(chunk, sections, lx, top - d, lz,
                                    (d == 1 ? Blocks.SAND.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState()));
                            }
                        }
                    }
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    private static BlockState getSectionState(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return Blocks.AIR.defaultBlockState();
        }
        return sections[chunk.getSectionIndex(y)].getBlockState(lx, SectionPos.sectionRelative(y), lz);
    }

    private static void setSectionState(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz,
                                        BlockState state) {
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        sections[chunk.getSectionIndex(y)].setBlockState(lx, SectionPos.sectionRelative(y), lz, state, false);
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
