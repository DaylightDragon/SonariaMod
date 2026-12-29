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
import org.daylight.sonariaworld.common.worldgen.FloatingIslandsField;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the Floating Islands ocean biome: sea floor and ocean water with primitive-built
 * floating island clusters (lush grass/moss plateaus, hanging rock bodies, caves, ponds, waterfalls), plank bridges
 * with lantern lamp posts, and rare prismarine/coral reefs.
 */
public final class FloatingIslandsChunkGenerator extends ChunkGenerator {
    public static final MapCodec<FloatingIslandsChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(FloatingIslandsChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();
    private static final BlockState HANGING_ROOTS = Blocks.HANGING_ROOTS.defaultBlockState();
    private static final BlockState SHROOMLIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState SEAGRASS = Blocks.SEAGRASS.defaultBlockState();
    private static final BlockState OAK_FENCE = Blocks.OAK_FENCE.defaultBlockState();
    private static final BlockState LANTERN = Blocks.LANTERN.defaultBlockState();

    private final int borderGrid;
    private final ConcurrentHashMap<Long, FloatingIslandsField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[FloatingIslandsField.MATERIAL_COUNT];
        states[FloatingIslandsField.AIR] = null;
        states[FloatingIslandsField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[FloatingIslandsField.STONE] = Blocks.STONE.defaultBlockState();
        states[FloatingIslandsField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[FloatingIslandsField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[FloatingIslandsField.ANDESITE] = Blocks.ANDESITE.defaultBlockState();
        states[FloatingIslandsField.GRANITE] = Blocks.GRANITE.defaultBlockState();
        states[FloatingIslandsField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[FloatingIslandsField.COBBLE] = Blocks.COBBLESTONE.defaultBlockState();
        states[FloatingIslandsField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[FloatingIslandsField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[FloatingIslandsField.SAND] = Blocks.SAND.defaultBlockState();
        states[FloatingIslandsField.MUD] = Blocks.MUD.defaultBlockState();
        states[FloatingIslandsField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[FloatingIslandsField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[FloatingIslandsField.ROOTED_DIRT] = Blocks.ROOTED_DIRT.defaultBlockState();
        states[FloatingIslandsField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[FloatingIslandsField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[FloatingIslandsField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[FloatingIslandsField.WATER] = Blocks.WATER.defaultBlockState();
        states[FloatingIslandsField.PRISMARINE] = Blocks.PRISMARINE.defaultBlockState();
        states[FloatingIslandsField.PRISMARINE_BRICKS] = Blocks.PRISMARINE_BRICKS.defaultBlockState();
        states[FloatingIslandsField.SEA_LANTERN] = Blocks.SEA_LANTERN.defaultBlockState();
        states[FloatingIslandsField.CORAL_PINK] = Blocks.BRAIN_CORAL_BLOCK.defaultBlockState();
        states[FloatingIslandsField.CORAL_PURPLE] = Blocks.BUBBLE_CORAL_BLOCK.defaultBlockState();
        states[FloatingIslandsField.CORAL_RED] = Blocks.FIRE_CORAL_BLOCK.defaultBlockState();
        states[FloatingIslandsField.CORAL_YELLOW] = Blocks.HORN_CORAL_BLOCK.defaultBlockState();
        states[FloatingIslandsField.CORAL_BLUE] = Blocks.TUBE_CORAL_BLOCK.defaultBlockState();
        states[FloatingIslandsField.PLANKS] = Blocks.SPRUCE_PLANKS.defaultBlockState();
        states[FloatingIslandsField.PLANKS_DARK] = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        states[FloatingIslandsField.STONE_BRICKS] = Blocks.STONE_BRICKS.defaultBlockState();
        states[FloatingIslandsField.SANDSTONE] = Blocks.SANDSTONE.defaultBlockState();
        states[FloatingIslandsField.DARK_PRISMARINE] = Blocks.DARK_PRISMARINE.defaultBlockState();
        states[FloatingIslandsField.RED_SAND] = Blocks.RED_SAND.defaultBlockState();
        states[FloatingIslandsField.RED_SANDSTONE] = Blocks.RED_SANDSTONE.defaultBlockState();
        states[FloatingIslandsField.SMOOTH_SANDSTONE] = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
        states[FloatingIslandsField.SMOOTH_RED_SANDSTONE] = Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState();
        states[FloatingIslandsField.CUT_SANDSTONE] = Blocks.CUT_SANDSTONE.defaultBlockState();
        states[FloatingIslandsField.CUT_RED_SANDSTONE] = Blocks.CUT_RED_SANDSTONE.defaultBlockState();
        return states;
    }

    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public FloatingIslandsChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0);
    }

    FloatingIslandsChunkGenerator(BiomeSource biomeSource, int borderGrid) {
        super(biomeSource);
        this.borderGrid = borderGrid;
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
        FloatingIslandsField field = this.field(randomState.seed());
        FloatingIslandsField.Cluster cluster = field.nearestCluster(0, 0, 12);
        if (cluster != null) {
            return new ChunkPos((int) Math.floor(cluster.centerX) >> 4, (int) Math.floor(cluster.centerZ) >> 4);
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
            Util.backgroundExecutor().forName("sonariaFloatingIslands"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.field(seed));
    }

    FloatingIslandsField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new FloatingIslandsField(s, this.borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, FloatingIslandsField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();
        LevelChunkSection[] sections = chunk.getSections();
        FloatingIslandsField.ColumnPlan[][] plans = new FloatingIslandsField.ColumnPlan[16][16];
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    FloatingIslandsField.ColumnPlan plan = field.planColumn(x, z);
                    plans[lx][lz] = plan;
                    int fillTo = Math.min(plan.topSolid(), FloatingIslandsField.MAX_Y);
                    for (int y = FloatingIslandsField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == FloatingIslandsField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                        if (material == FloatingIslandsField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }
            decorateChunk(chunk, sections, plans, field, seed, minX, minZ);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        return chunk;
    }

    /**
     * Shared combined-world ocean pass for chunks owned by other biome delegates whose global terrain height sinks
     * below the sea surface inside the smooth ocean border blend. Floods air up to {@link FloatingIslandsField#WATER_Y}
     * and converts submerged soil/rock into a smooth sandy/gravelly sea floor. Floating-islands delegate chunks already
     * build their own ocean and skip this pass.
     */
    public static void applyCombinedOceanFill(ChunkAccess chunk, long seed) {
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    int waterLevel = FloatingIslandsField.combinedWaterLevel(seed, x, z);
                    if (waterLevel == Integer.MIN_VALUE) {
                        continue;
                    }
                    int top = -1;
                    for (int y = waterLevel; y > FloatingIslandsField.MIN_Y; y--) {
                        BlockState st = getBlock(chunk, sections, lx, y, lz);
                        if (!st.isAir() && !st.is(Blocks.WATER) && !st.is(Blocks.LAVA)) {
                            top = y;
                            break;
                        }
                    }
                    int fromY = Math.max(top + 1, FloatingIslandsField.MIN_Y + 1);
                    for (int y = fromY; y <= waterLevel; y++) {
                        BlockState st = getBlock(chunk, sections, lx, y, lz);
                        if (st.isAir()) {
                            setBlock(chunk, sections, lx, y, lz, STATES[FloatingIslandsField.WATER]);
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                    if (top > FloatingIslandsField.MIN_Y + 3) {
                        for (int d = 0; d <= 2; d++) {
                            int y = top - d;
                            if (y <= FloatingIslandsField.MIN_Y + 3) {
                                break;
                            }
                            BlockState st = getBlock(chunk, sections, lx, y, lz);
                            if (!isOceanRecolorable(st)) {
                                break;
                            }
                            BlockState target = oceanFloorState(seed, x, z, d);
                            if (!st.equals(target)) {
                                setBlock(chunk, sections, lx, y, lz, target);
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

    private static boolean isOceanRecolorable(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT)
            || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.PODZOL) || state.is(Blocks.MOSS_BLOCK)
            || state.is(Blocks.SAND) || state.is(Blocks.RED_SAND) || state.is(Blocks.SANDSTONE)
            || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.SMOOTH_SANDSTONE)
            || state.is(Blocks.SMOOTH_RED_SANDSTONE) || state.is(Blocks.CUT_SANDSTONE)
            || state.is(Blocks.CUT_RED_SANDSTONE) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
            || state.is(Blocks.MUD) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.SNOW)
            || state.is(Blocks.STONE) || state.is(Blocks.ANDESITE) || state.is(Blocks.GRANITE)
            || state.is(Blocks.TUFF) || state.is(Blocks.DEEPSLATE) || state.is(Blocks.COBBLESTONE)
            || state.is(Blocks.MOSSY_COBBLESTONE) || state.is(Blocks.SOUL_SOIL);
    }

    private static BlockState oceanFloorState(long seed, int x, int z, int depth) {
        long h = seed ^ 0x0CEA4F100D5L ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL)
            ^ ((long) depth * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        double r = (h >>> 11) * 0x1.0p-53;
        if (depth == 0) {
            return r < 0.46 ? STATES[FloatingIslandsField.SAND]
                : (r < 0.78 ? STATES[FloatingIslandsField.GRAVEL] : STATES[FloatingIslandsField.CLAY]);
        }
        if (depth == 1) {
            return r < 0.5 ? STATES[FloatingIslandsField.GRAVEL]
                : (r < 0.8 ? STATES[FloatingIslandsField.CLAY] : STATES[FloatingIslandsField.SAND]);
        }
        return r < 0.55 ? STATES[FloatingIslandsField.STONE]
            : (r < 0.82 ? STATES[FloatingIslandsField.GRAVEL] : STATES[FloatingIslandsField.TUFF]);
    }

    private static void decorateChunk(ChunkAccess chunk, LevelChunkSection[] sections,
                                      FloatingIslandsField.ColumnPlan[][] plans, FloatingIslandsField field,
                                      long seed, int minX, int minZ) {
        // Bridge lamp posts.
        int ccx = Math.floorDiv(minX, FloatingIslandsField.ISLAND_CELL);
        int ccz = Math.floorDiv(minZ, FloatingIslandsField.ISLAND_CELL);
        for (int cx = ccx - 1; cx <= ccx + 1; cx++) {
            for (int cz = ccz - 1; cz <= ccz + 1; cz++) {
                FloatingIslandsField.Cluster cluster = field.clusterAt(cx, cz);
                if (cluster == null) {
                    continue;
                }
                for (FloatingIslandsField.Bridge bridge : cluster.bridges) {
                    for (FloatingIslandsField.Post post : bridge.posts) {
                        int lx = post.x - minX;
                        int lz = post.z - minZ;
                        if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
                            continue;
                        }
                        if (post.yDeck + 2 > FloatingIslandsField.MAX_Y) {
                            continue;
                        }
                        if (getBlock(chunk, sections, lx, post.yDeck + 1, lz).isAir()) {
                            setBlock(chunk, sections, lx, post.yDeck + 1, lz, OAK_FENCE);
                        }
                        if (getBlock(chunk, sections, lx, post.yDeck + 2, lz).isAir()) {
                            setBlock(chunk, sections, lx, post.yDeck + 2, lz, LANTERN);
                        }
                    }
                }
            }
        }
        // Hanging roots / glowing underside patches and sparse sea grass.
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                FloatingIslandsField.ColumnPlan plan = plans[lx][lz];
                if (plan == null) {
                    continue;
                }
                if (!plan.hasSpans()) {
                    if (plan.waterLevel() != Integer.MIN_VALUE && plan.groundTop() <= FloatingIslandsField.WATER_Y - 2) {
                        BlockState floor = getBlock(chunk, sections, lx, plan.groundTop(), lz);
                        if (isSeaFloorPlantable(floor)
                            && getBlock(chunk, sections, lx, plan.groundTop() + 1, lz).is(Blocks.WATER)
                            && roll(seed ^ 0x5EA61A55L, x, plan.groundTop(), z) < 0.085) {
                            setBlock(chunk, sections, lx, plan.groundTop() + 1, lz, SEAGRASS);
                        }
                    }
                    continue;
                }
                int top = Math.min(FloatingIslandsField.MAX_Y - 2, plan.topSolid());
                for (int y = FloatingIslandsField.WATER_Y + 1; y < top; y++) {
                    if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                        continue;
                    }
                    BlockState above = getBlock(chunk, sections, lx, y + 1, lz);
                    if (above.isAir() || above.is(Blocks.WATER) || !isIslandRock(above)) {
                        continue;
                    }
                    double r = roll(seed ^ 0x4C4F4F5453L, x, y, z);
                    if (r < 0.085) {
                        setBlock(chunk, sections, lx, y, lz, HANGING_ROOTS);
                    } else if (r < 0.125) {
                        BlockState above2 = getBlock(chunk, sections, lx, y + 2, lz);
                        if (!above2.isAir() && !above2.is(Blocks.WATER)) {
                            setBlock(chunk, sections, lx, y + 1, lz, SHROOMLIGHT);
                        }
                    }
                }
            }
        }
    }

    private static boolean isSeaFloorPlantable(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
            || state.is(Blocks.MUD) || state.is(Blocks.DIRT);
    }

    private static boolean isIslandRock(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE) || state.is(Blocks.TUFF)
            || state.is(Blocks.ANDESITE) || state.is(Blocks.GRANITE) || state.is(Blocks.COBBLESTONE)
            || state.is(Blocks.MOSSY_COBBLESTONE) || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT)
            || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK)
            || state.is(Blocks.PODZOL) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY);
    }

    private static double roll(long salt, int x, int y, int z) {
        long h = salt ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    private static BlockState getBlock(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return Blocks.AIR.defaultBlockState();
        }
        return sections[chunk.getSectionIndex(y)].getBlockState(lx, SectionPos.sectionRelative(y), lz);
    }

    private static void setBlock(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz,
                                 BlockState state) {
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        sections[chunk.getSectionIndex(y)].setBlockState(lx, SectionPos.sectionRelative(y), lz, state, false);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        FloatingIslandsField field = this.field(randomState.seed());
        FloatingIslandsField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, FloatingIslandsField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), FloatingIslandsField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == FloatingIslandsField.AIR) {
                continue;
            }
            if (material == FloatingIslandsField.WATER) {
                column.setFluid(y, STATES[FloatingIslandsField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return FloatingIslandsField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return FloatingIslandsField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return FloatingIslandsField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 112;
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
        addFact.accept("Sonaria generator", "floating_islands (ocean with floating primitive islands, bridges, reefs)");
    }
}
