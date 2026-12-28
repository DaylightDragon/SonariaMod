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
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;
import org.daylight.sonariaworld.common.worldgen.RiverField;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the Redwoods forest biome. Terrain, organic ponds, primitive-built mountains and
 * their through-caves/pools come from {@link RedwoodsField}; the shared {@link RiverField} carves long rivers across
 * standalone Redwoods worlds (combined worlds apply the same carver globally).
 */
public final class RedwoodsChunkGenerator extends ChunkGenerator {
    public static final MapCodec<RedwoodsChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(RedwoodsChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState SEAGRASS = Blocks.SEAGRASS.defaultBlockState();
    private static final BlockState LILY_PAD = Blocks.LILY_PAD.defaultBlockState();
    private static final BlockState SHROOMLIGHT = Blocks.SHROOMLIGHT.defaultBlockState();

    private final int borderGrid;
    private final boolean applyRivers;
    private final ConcurrentHashMap<Long, RiverField> riverFields = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[RedwoodsField.MATERIAL_COUNT];
        states[RedwoodsField.AIR] = Blocks.AIR.defaultBlockState();
        states[RedwoodsField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[RedwoodsField.STONE] = Blocks.STONE.defaultBlockState();
        states[RedwoodsField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[RedwoodsField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[RedwoodsField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[RedwoodsField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[RedwoodsField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[RedwoodsField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[RedwoodsField.ROOTED_DIRT] = Blocks.ROOTED_DIRT.defaultBlockState();
        states[RedwoodsField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[RedwoodsField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[RedwoodsField.SAND] = Blocks.SAND.defaultBlockState();
        states[RedwoodsField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[RedwoodsField.WATER] = Blocks.WATER.defaultBlockState();
        states[RedwoodsField.MUD] = Blocks.MUD.defaultBlockState();
        states[RedwoodsField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[RedwoodsField.ANDESITE] = Blocks.ANDESITE.defaultBlockState();
        return states;
    }

    public RedwoodsChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0, true);
    }

    RedwoodsChunkGenerator(BiomeSource biomeSource, int borderGrid, boolean applyRivers) {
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

    /** Picks a calm, dry forest spot near the origin for spawn. */
    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        RedwoodsField field = new RedwoodsField(randomState.seed());
        RiverField rivers = new RiverField(randomState.seed());
        for (int ring = 0; ring <= 6; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int wx = cx * 16 + 8;
                    int wz = cz * 16 + 8;
                    if (rivers.sample(wx, wz) != null) {
                        continue;
                    }
                    RedwoodsField.ColumnPlan plan = field.planColumn(wx, wz);
                    if (plan.mountainTop() || plan.pond() != null || plan.waterLevel() != Integer.MIN_VALUE) {
                        continue;
                    }
                    if (plan.groundTop() >= 67 && plan.groundTop() <= 92) {
                        return new ChunkPos(cx, cz);
                    }
                }
            }
        }
        return ChunkPos.ZERO;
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
            Util.backgroundExecutor().forName("sonariaRedwoods"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        RiverField rivers = this.applyRivers ? this.riverFields.computeIfAbsent(seed, this::createRiverField) : null;
        return buildChunk(chunk, seed, this.borderGrid, rivers);
    }

    private RiverField createRiverField(long seed) {
        RedwoodsField sampler = new RedwoodsField(seed, 0);
        return new RiverField(seed, sampler::baseHeight, (x, z) -> 1.0);
    }

    /** Maps a Redwoods material id to its block state (null for ids that have no dedicated state). */
    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed) {
        RedwoodsField sampler = new RedwoodsField(seed, 0);
        RiverField rivers = new RiverField(seed, sampler::baseHeight, (x, z) -> 1.0);
        return buildChunk(chunk, seed, 0, rivers);
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, RiverField rivers) {
        RedwoodsField field = new RedwoodsField(seed, borderGrid);
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        List<RedwoodsField.ForestPond> ponds = field.pondsNear(minX, minZ, maxX, maxZ);
        List<RedwoodsField.Mountain> mountains = field.mountainsNear(minX, minZ, maxX, maxZ);
        RedwoodsField.ColumnPlan[][] plans = new RedwoodsField.ColumnPlan[16][16];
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
                    RedwoodsField.ColumnPlan plan = field.planColumn(x, z, ponds, mountains);
                    plans[lx][lz] = plan;
                    int top = plan.topSolid();
                    int waterLevel = plan.waterLevel();
                    int fillTo = Math.max(top, waterLevel == Integer.MIN_VALUE ? top : waterLevel);
                    fillTo = Math.min(fillTo, RedwoodsField.MAX_Y);
                    for (int y = RedwoodsField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == RedwoodsField.AIR) {
                            continue;
                        }
                        setBlock(chunk, sections, lx, y, lz, STATES[material], FALLBACK);
                        if (material == RedwoodsField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }
            placeMountainCaveLights(chunk, sections, plans, seed, minX, minZ);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }

        if (rivers != null) {
            RiverCarver.carveChunk(chunk, rivers, RiverCarver.BankStyle.FOREST);
        }
        placePondPlants(chunk, plans, seed, minX, minZ);
        return chunk;
    }

    /**
     * Embeds sparse shroomlight clusters in mountain cave ceilings so cave mouths/tunnels/pools are not pitch dark.
     * Replaces ceiling rock (never surface soil), deterministic hash-based with at most occasional adjacency.
     */
    private static void placeMountainCaveLights(ChunkAccess chunk, LevelChunkSection[] sections,
                                                RedwoodsField.ColumnPlan[][] plans, long seed, int minX, int minZ) {
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                RedwoodsField.ColumnPlan plan = plans[lx][lz];
                if (plan == null || plan.mountains().length == 0) {
                    continue;
                }
                int top = Math.min(RedwoodsField.MAX_Y - 2, plan.topSolid() + 1);
                for (int y = plan.groundTop() + 1; y <= top; y++) {
                    if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                        continue;
                    }
                    BlockState ceil = getBlock(chunk, sections, lx, y + 1, lz);
                    if (!isMountainRock(ceil)) {
                        continue;
                    }
                    BlockState above = getBlock(chunk, sections, lx, y + 2, lz);
                    if (above.isAir() || above.is(Blocks.WATER)) {
                        continue; // keep thin surface roof faces untouched
                    }
                    long h = mix(seed ^ 0x5A17C0DEL, x, y, z);
                    double roll = (h >>> 11) * 0x1.0p-53;
                    if (roll < 0.014) {
                        setBlock(chunk, sections, lx, y + 1, lz, SHROOMLIGHT, FALLBACK);
                    }
                }
            }
        }
    }

    private static boolean isMountainRock(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.TUFF) || state.is(Blocks.DEEPSLATE)
            || state.is(Blocks.ANDESITE) || state.is(Blocks.MOSSY_COBBLESTONE);
    }

    /** Adds seagrass and lily pads to forest pond water after river carving. */
    private static void placePondPlants(ChunkAccess chunk, RedwoodsField.ColumnPlan[][] plans, long seed,
                                        int minX, int minZ) {
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    RedwoodsField.ColumnPlan plan = plans[lx][lz];
                    if (plan == null || plan.pond() == null || plan.waterLevel() == Integer.MIN_VALUE
                        || plan.waterLevel() <= plan.groundTop()) {
                        continue;
                    }
                    int waterY = plan.waterLevel();
                    int x = minX + lx;
                    int z = minZ + lz;
                    if (!getBlock(chunk, sections, lx, waterY, lz).is(Blocks.WATER)) {
                        continue;
                    }
                    long h = mix(seed ^ 0x5EA6A55L, x, z, 0L);
                    double roll = (h >>> 11) * 0x1.0p-53;
                    int bedTop = plan.groundTop();
                    if (roll < 0.11 && waterY - bedTop >= 2
                        && getBlock(chunk, sections, lx, bedTop + 1, lz).is(Blocks.WATER)
                        && !getBlock(chunk, sections, lx, bedTop + 1, lz).isAir()) {
                        setBlock(chunk, sections, lx, bedTop + 1, lz, SEAGRASS, FALLBACK);
                        if (roll < 0.04 && waterY - bedTop >= 4
                            && getBlock(chunk, sections, lx, bedTop + 2, lz).is(Blocks.WATER)) {
                            setBlock(chunk, sections, lx, waterY - 1, lz, SEAGRASS, FALLBACK);
                        }
                    } else if (roll < 0.17 && getBlock(chunk, sections, lx, waterY + 1, lz).isAir()) {
                        setBlock(chunk, sections, lx, waterY + 1, lz, LILY_PAD, FALLBACK);
                    }
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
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
                                 BlockState state, BlockState fallback) {
        if (state == null) {
            state = fallback;
        }
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        LevelChunkSection section = sections[chunk.getSectionIndex(y)];
        section.setBlockState(localX, SectionPos.sectionRelative(y), localZ, state, false);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        RedwoodsField field = new RedwoodsField(randomState.seed(), this.borderGrid);
        RedwoodsField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, RedwoodsField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), RedwoodsField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == RedwoodsField.AIR) {
                continue;
            }
            if (material == RedwoodsField.WATER) {
                column.setFluid(y, STATES[RedwoodsField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return RedwoodsField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return RedwoodsField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return RedwoodsField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 80;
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
        addFact.accept("Sonaria generator", "redwoods (rolling forest, primitive mountains + through-caves, ponds, shared rivers)");
    }

    private static long mix(long seed, long a, long b, long c) {
        long h = seed ^ (a * 0x9E3779B97F4A7C15L);
        h ^= b * 0xC2B2AE3D27D4EB4FL;
        h = Long.rotateLeft(h, 27) * 0x3C79AC492BA7B653L;
        h ^= c * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        return h ^ (h >>> 33);
    }
}
