package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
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
import org.daylight.sonariaworld.common.worldgen.RiverField;
import org.daylight.sonariaworld.common.worldgen.TundraField;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the Tundra biome: cold olive hills, long layered shelf mountains with overhang gaps,
 * flat-floored under-shelf shelters, organic tundra ponds, sparse snow caps and gray-green strata.
 */
public final class TundraChunkGenerator extends ChunkGenerator {
    public static final MapCodec<TundraChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(TundraChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();

    private final int borderGrid;
    private final boolean applyRivers;
    private final ConcurrentHashMap<Long, RiverField> riverFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, TundraField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[TundraField.MATERIAL_COUNT];
        states[TundraField.AIR] = null;
        states[TundraField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[TundraField.STONE] = Blocks.STONE.defaultBlockState();
        states[TundraField.ANDESITE] = Blocks.ANDESITE.defaultBlockState();
        states[TundraField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[TundraField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[TundraField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[TundraField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[TundraField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[TundraField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[TundraField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[TundraField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[TundraField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[TundraField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[TundraField.SNOW_BLOCK] = Blocks.SNOW_BLOCK.defaultBlockState();
        states[TundraField.WATER] = Blocks.WATER.defaultBlockState();
        return states;
    }

    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public TundraChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0, true);
    }

    TundraChunkGenerator(BiomeSource biomeSource, int borderGrid, boolean applyRivers) {
        super(biomeSource);
        this.borderGrid = borderGrid;
        this.applyRivers = applyRivers;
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
        TundraField field = new TundraField(randomState.seed());
        for (int ring = 0; ring <= 4; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int wx = cx * 16 + 8;
                    int wz = cz * 16 + 8;
                    TundraField.ColumnPlan plan = field.planColumn(wx, wz);
                    if (plan.ridges().length == 0 && plan.pond() == null
                        && plan.topSolid() == plan.groundTop()) {
                        return new ChunkPos(cx, cz);
                    }
                }
            }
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
        return CompletableFuture.supplyAsync(() -> this.buildOwnChunk(chunk, seed),
            Util.backgroundExecutor().forName("sonariaTundra"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.applyRivers ? this.riverField(seed) : null,
            this.field(seed));
    }

    TundraField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new TundraField(s, this.borderGrid));
    }

    private RiverField riverField(long seed) {
        return this.riverFields.computeIfAbsent(seed, s -> {
            TundraField field = this.field(s);
            return new RiverField(s, field::baseHeight, (x, z) -> 0.65);
        });
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, RiverField rivers) {
        return buildChunk(chunk, seed, borderGrid, rivers, new TundraField(seed, borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, RiverField rivers,
                                  TundraField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        List<TundraField.TundraPond> ponds = field.pondsNear(minX, minZ, maxX, maxZ);
        List<TundraField.LayeredRidge> ridges = field.ridgesNear(minX - 4, minZ - 4, maxX + 4, maxZ + 4);
        TundraField.ColumnPlan[][] plans = new TundraField.ColumnPlan[16][16];
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();

        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    TundraField.ColumnPlan plan = field.planColumn(x, z, ponds, ridges);
                    plans[lx][lz] = plan;
                    int top = plan.topSolid();
                    int waterLevel = plan.waterLevel();
                    int fillTo = Math.max(top, waterLevel == Integer.MIN_VALUE ? top : waterLevel);
                    fillTo = Math.min(fillTo, TundraField.MAX_Y);
                    for (int y = TundraField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == TundraField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                        if (material == TundraField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }
            placeOverhangLights(chunk, sections, plans, seed, minX, minZ);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        if (rivers != null) {
            RiverCarver.carveChunk(chunk, rivers, RiverCarver.BankStyle.TUNDRA);
        }
        return chunk;
    }

    /** Sparse glowstone embedded in overhang/cave ceilings under layered tundra shelves. */
    private static void placeOverhangLights(ChunkAccess chunk, LevelChunkSection[] sections,
                                            TundraField.ColumnPlan[][] plans, long seed, int minX, int minZ) {
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                TundraField.ColumnPlan plan = plans[lx][lz];
                if (plan == null || plan.ridges().length == 0) {
                    continue;
                }
                int top = Math.min(TundraField.MAX_Y - 2, plan.topSolid());
                for (int y = plan.groundTop() + 1; y <= top; y++) {
                    if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                        continue;
                    }
                    BlockState ceil = getBlock(chunk, sections, lx, y + 1, lz);
                    if (ceil.isAir() || ceil.is(Blocks.WATER)) {
                        continue;
                    }
                    BlockState above = getBlock(chunk, sections, lx, y + 2, lz);
                    if (above.isAir() || above.is(Blocks.WATER)) {
                        continue;
                    }
                    if (lightRoll(seed ^ 0x7A4D2A11L, x, y, z) < 0.016) {
                        setBlock(chunk, sections, lx, y + 1, lz, GLOWSTONE);
                    }
                }
            }
        }
    }

    private static BlockState getBlock(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return AIR;
        }
        return sections[chunk.getSectionIndex(y)].getBlockState(lx, SectionPos.sectionRelative(y), lz);
    }

    private static void setBlock(ChunkAccess chunk, LevelChunkSection[] sections, int localX, int y, int localZ,
                                 BlockState state) {
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        sections[chunk.getSectionIndex(y)].setBlockState(localX, SectionPos.sectionRelative(y), localZ, state, false);
    }

    private static double lightRoll(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        TundraField field = this.field(randomState.seed());
        List<TundraField.TundraPond> ponds = field.pondsNear(x, z, x, z);
        List<TundraField.LayeredRidge> ridges = field.ridgesNear(x, z, x, z);
        TundraField.ColumnPlan plan = field.planColumn(x, z, ponds, ridges);
        int fromY = Math.max(minY, TundraField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), TundraField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == TundraField.AIR) {
                continue;
            }
            if (material == TundraField.WATER) {
                column.setFluid(y, STATES[TundraField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return TundraField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return TundraField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return TundraField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 86;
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
        addFact.accept("Sonaria generator", "tundra (olive hills, layered shelf mountains with overhangs, ponds, snow patches)");
    }
}
