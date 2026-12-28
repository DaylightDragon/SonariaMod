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
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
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
import org.daylight.sonariaworld.common.worldgen.SwampField;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the Swamp biome. Slightly raised mossy islands cut by tangled shallow winding
 * channels and pools, glowing crystal clusters, lily pads/seagrass, an underground worm-tunnel network with small
 * lit crystal chambers, and the shared river carver with mud/root bank materials. Trees/mushrooms/bushes are placed
 * as datapack features on dry swamp ground.
 */
public final class SwampChunkGenerator extends ChunkGenerator {
    public static final MapCodec<SwampChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(SwampChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();
    private static final BlockState SEAGRASS = Blocks.SEAGRASS.defaultBlockState();
    private static final BlockState LILY_PAD = Blocks.LILY_PAD.defaultBlockState();
    private static final BlockState SLAB_STONE = Blocks.STONE_SLAB.defaultBlockState()
        .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState SLAB_MOSSY = Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState()
        .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState SLAB_TUFF = Blocks.TUFF_SLAB.defaultBlockState()
        .setValue(SlabBlock.TYPE, SlabType.BOTTOM);

    private final int borderGrid;
    private final boolean applyRivers;
    private final ConcurrentHashMap<Long, RiverField> riverFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, SwampField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[SwampField.MATERIAL_COUNT];
        states[SwampField.AIR] = null;
        states[SwampField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[SwampField.STONE] = Blocks.STONE.defaultBlockState();
        states[SwampField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[SwampField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[SwampField.MUD] = Blocks.MUD.defaultBlockState();
        states[SwampField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[SwampField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[SwampField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[SwampField.ROOTED_DIRT] = Blocks.ROOTED_DIRT.defaultBlockState();
        states[SwampField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[SwampField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[SwampField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[SwampField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[SwampField.SAND] = Blocks.SAND.defaultBlockState();
        states[SwampField.WATER] = Blocks.WATER.defaultBlockState();
        states[SwampField.CRYSTAL_CORE] = Blocks.SHROOMLIGHT.defaultBlockState();
        states[SwampField.CRYSTAL_TIP] = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
        states[SwampField.CRYSTAL_BAND] = Blocks.MAGMA_BLOCK.defaultBlockState();
        states[SwampField.GLOWSTONE] = Blocks.GLOWSTONE.defaultBlockState();
        states[SwampField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[SwampField.CRYSTAL_RESIN] = Blocks.RESIN_BLOCK.defaultBlockState();
        states[SwampField.CRYSTAL_GLASS] = Blocks.STAINED_GLASS.orange().defaultBlockState();
        states[SwampField.CRYSTAL_GLASS_PALE] = Blocks.STAINED_GLASS.yellow().defaultBlockState();
        return states;
    }

    /** Maps a Swamp material id to its block state (null for air / invalid ids). */
    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public SwampChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0, true);
    }

    SwampChunkGenerator(BiomeSource biomeSource, int borderGrid, boolean applyRivers) {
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

    /** Picks a calm dry island spot near the origin for spawn. */
    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        SwampField field = new SwampField(randomState.seed());
        for (int ring = 0; ring <= 6; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int wx = cx * 16 + 8;
                    int wz = cz * 16 + 8;
                    SwampField.ColumnPlan plan = field.planColumn(wx, wz);
                    if (!plan.water() && plan.crystalTop() == 0 && !plan.inCave(plan.groundTop())
                        && plan.groundTop() >= SwampField.WATER_Y + 1
                        && plan.groundTop() <= SwampField.WATER_Y + 4) {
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
            Util.backgroundExecutor().forName("sonariaSwamp"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        RiverField rivers = this.applyRivers ? this.riverField(seed) : null;
        return buildChunk(chunk, seed, this.borderGrid, rivers, this.field(seed));
    }

    SwampField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new SwampField(s, this.borderGrid));
    }

    private RiverField riverField(long seed) {
        return this.riverFields.computeIfAbsent(seed, s -> {
            SwampField field = this.field(s);
            return new RiverField(s, field::baseHeight, (x, z) -> 0.45);
        });
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, RiverField rivers) {
        return buildChunk(chunk, seed, borderGrid, rivers, new SwampField(seed, borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, RiverField rivers, SwampField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        SwampField.ColumnPlan[][] plans = new SwampField.ColumnPlan[16][16];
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
                    SwampField.ColumnPlan plan = field.planColumn(x, z);
                    plans[lx][lz] = plan;
                    int fillTo = Math.max(plan.topSolid(),
                        plan.waterLevel() == Integer.MIN_VALUE ? plan.topSolid() : plan.waterLevel());
                    fillTo = Math.min(fillTo, SwampField.MAX_Y);
                    for (int y = SwampField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == SwampField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                        if (material == SwampField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        if (rivers != null) {
            RiverCarver.carveChunk(chunk, rivers, RiverCarver.BankStyle.SWAMP);
        }
        placeCaveLights(chunk, sections, field, minX, minZ, maxX, maxZ);
        placeRampSlabs(chunk, sections, field, minX, minZ, maxX, maxZ);
        placeWaterPlants(chunk, sections, plans, seed, minX, minZ);
        return chunk;
    }

    /**
     * Turns the half-block step positions of spiral cave entrances into bottom slabs on top of solid ramp floors,
     * giving a gentle 0.5-block-step path that is comfortable to walk both down and up in Minecraft.
     */
    private static void placeRampSlabs(ChunkAccess chunk, LevelChunkSection[] sections, SwampField field,
                                       int minX, int minZ, int maxX, int maxZ) {
        List<SwampField.RampSlab> slabs = field.rampSlabsNear(minX, minZ, maxX, maxZ);
        if (slabs.isEmpty()) {
            return;
        }
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (SwampField.RampSlab slab : slabs) {
                int lx = slab.x() - minX;
                int lz = slab.z() - minZ;
                if (lx < 0 || lx > 15 || lz < 0 || lz > 15) {
                    continue;
                }
                int y = slab.y();
                if (chunk.isOutsideBuildHeight(y) || y - 1 <= SwampField.MIN_Y) {
                    continue;
                }
                if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                    continue;
                }
                BlockState below = getBlock(chunk, sections, lx, y - 1, lz);
                if (below.isAir() || below.is(Blocks.WATER) || below.getBlock() instanceof SlabBlock) {
                    continue;
                }
                long h = mix(0x5AB5A17L, slab.x(), y, slab.z());
                int pick = (int) (h & 15L);
                BlockState state = pick < 10 ? SLAB_STONE : (pick < 13 ? SLAB_MOSSY : SLAB_TUFF);
                setBlock(chunk, sections, lx, y, lz, state);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /**
     * Places lit-chamber decor after terrain/river carving: floor crystal clusters (only where the spot is still air
     * with support below) and embedded ceiling glowstone (only in actual cave ceilings). Validation keeps every
     * light/decoration block inside the generated cave spaces.
     */
    private static void placeCaveLights(ChunkAccess chunk, LevelChunkSection[] sections, SwampField field,
                                        int minX, int minZ, int maxX, int maxZ) {
        List<SwampField.LightSpot> spots = field.caveLightsNear(minX, minZ, maxX, maxZ);
        if (spots.isEmpty()) {
            return;
        }
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (SwampField.LightSpot spot : spots) {
                int lx = spot.x() - minX;
                int lz = spot.z() - minZ;
                if (lx < 0 || lx > 15 || lz < 0 || lz > 15) {
                    continue;
                }
                int y = spot.y();
                if (chunk.isOutsideBuildHeight(y) || y - 1 <= SwampField.MIN_Y) {
                    continue;
                }
                BlockState current = getBlock(chunk, sections, lx, y, lz);
                if (spot.material() == SwampField.GLOWSTONE) {
                    // Chamber/tunnel spans can merge into a taller ceiling than the room's nominal height, so scan
                    // upward to the first real solid ceiling block with air directly below it.
                    for (int yy = y; yy <= y + 6 && yy <= SwampField.MAX_Y; yy++) {
                        BlockState at = getBlock(chunk, sections, lx, yy, lz);
                        if (at.is(Blocks.WATER)) {
                            break;
                        }
                        if (at.isAir()) {
                            continue;
                        }
                        BlockState below = getBlock(chunk, sections, lx, yy - 1, lz);
                        if (below.isAir()) {
                            setBlock(chunk, sections, lx, yy, lz, GLOWSTONE);
                            break;
                        }
                    }
                } else {
                    if (current.isAir()) {
                        BlockState below = getBlock(chunk, sections, lx, y - 1, lz);
                        if (!below.isAir() && !below.is(Blocks.WATER)) {
                            BlockState state = blockState(spot.material());
                            if (state != null) {
                                setBlock(chunk, sections, lx, y, lz, state);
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

    /** Sparse lily pads and submerged seagrass in swamp channels after river carving. */
    private static void placeWaterPlants(ChunkAccess chunk, LevelChunkSection[] sections,
                                         SwampField.ColumnPlan[][] plans, long seed, int minX, int minZ) {
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    SwampField.ColumnPlan plan = plans[lx][lz];
                    if (plan == null || !plan.water()) {
                        continue;
                    }
                    int surface = SwampField.WATER_Y;
                    while (surface < SwampField.WATER_Y + 4
                        && getBlock(chunk, sections, lx, surface + 1, lz).is(Blocks.WATER)) {
                        surface++;
                    }
                    if (!getBlock(chunk, sections, lx, surface, lz).is(Blocks.WATER)) {
                        continue;
                    }
                    long h = mix(seed ^ 0x5EA6A55L, x, z, 0L);
                    double roll = (h >>> 11) * 0x1.0p-53;
                    if (roll < 0.085) {
                        if (getBlock(chunk, sections, lx, surface + 1, lz).isAir()) {
                            setBlock(chunk, sections, lx, surface + 1, lz, LILY_PAD);
                        }
                    } else if (roll < 0.24) {
                        int bed = surface;
                        while (bed > SwampField.MIN_Y + 1 && getBlock(chunk, sections, lx, bed, lz).is(Blocks.WATER)) {
                            bed--;
                        }
                        if (surface - bed >= 2 && getBlock(chunk, sections, lx, bed + 1, lz).is(Blocks.WATER)) {
                            setBlock(chunk, sections, lx, bed + 1, lz, SEAGRASS);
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

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        SwampField field = this.field(randomState.seed());
        SwampField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, SwampField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), SwampField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == SwampField.AIR) {
                continue;
            }
            if (material == SwampField.WATER) {
                column.setFluid(y, STATES[SwampField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return SwampField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return SwampField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return SwampField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SwampField.WATER_Y + 10;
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
        addFact.accept("Sonaria generator", "swamp (raised mossy islands, tangled shallow channels, glowing crystals, lit cave chambers)");
    }
}
