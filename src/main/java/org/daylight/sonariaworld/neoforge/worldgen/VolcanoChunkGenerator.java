package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SpeleothemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;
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
import org.daylight.sonariaworld.common.worldgen.VolcanoField;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the extinct volcano biome: dark terraced blackstone/basalt cones with closed summit
 * lava lakes, dark lowlands with spires, narrow multi-peaked mini-ridges, cooled magma flow ridges and small ponds.
 * Every large volcano is hollow under the crater floor/lava seal: a large dome cavity with five 1-block-stepped flat
 * floor layers, shallow water pools, interior spires, hanging pale calcite/pointed-dripstone stalactites, glowing
 * embedded ceiling vents, dark curving interior trees and at least one open slab-stepped entrance tunnel from
 * outside. No lava exists outside the closed crater.
 */
public final class VolcanoChunkGenerator extends ChunkGenerator {
    public static final MapCodec<VolcanoChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(VolcanoChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState LAVA = Blocks.LAVA.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState LOG_Y = Blocks.MANGROVE_WOOD.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState LOG_X = Blocks.MANGROVE_WOOD.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    private static final BlockState LOG_Z = Blocks.MANGROVE_WOOD.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
    private static final BlockState LEAF = Blocks.DARK_OAK_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState LEAF_ALT = Blocks.AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState SLAB_BLACKSTONE = Blocks.BLACKSTONE_SLAB.defaultBlockState()
        .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState SLAB_POLISHED = Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState()
        .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState SLAB_TUFF = Blocks.TUFF_SLAB.defaultBlockState()
        .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
    private static final BlockState DRIP_TIP = drip(SpeleothemThickness.TIP);
    private static final BlockState DRIP_FRUSTUM = drip(SpeleothemThickness.FRUSTUM);
    private static final BlockState DRIP_MIDDLE = drip(SpeleothemThickness.MIDDLE);
    private static final BlockState DRIP_BASE = drip(SpeleothemThickness.BASE);

    private final int borderGrid;
    private final ConcurrentHashMap<Long, VolcanoField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState drip(SpeleothemThickness thickness) {
        return Blocks.POINTED_DRIPSTONE.defaultBlockState()
            .setValue(SpeleothemBlock.TIP_DIRECTION, Direction.DOWN)
            .setValue(SpeleothemBlock.THICKNESS, thickness);
    }

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[VolcanoField.MATERIAL_COUNT];
        states[VolcanoField.AIR] = null;
        states[VolcanoField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[VolcanoField.BLACKSTONE] = Blocks.BLACKSTONE.defaultBlockState();
        states[VolcanoField.BASALT] = Blocks.BASALT.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        states[VolcanoField.SMOOTH_BASALT] = Blocks.SMOOTH_BASALT.defaultBlockState();
        states[VolcanoField.POLISHED_BLACKSTONE] = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        states[VolcanoField.POLISHED_BLACKSTONE_BRICKS] = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        states[VolcanoField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[VolcanoField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[VolcanoField.STONE] = Blocks.STONE.defaultBlockState();
        states[VolcanoField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[VolcanoField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[VolcanoField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[VolcanoField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[VolcanoField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[VolcanoField.SOUL_SOIL] = Blocks.SOUL_SOIL.defaultBlockState();
        states[VolcanoField.MAGMA] = Blocks.MAGMA_BLOCK.defaultBlockState();
        states[VolcanoField.OBSIDIAN] = Blocks.OBSIDIAN.defaultBlockState();
        states[VolcanoField.WATER] = Blocks.WATER.defaultBlockState();
        states[VolcanoField.LAVA] = Blocks.LAVA.defaultBlockState();
        states[VolcanoField.CALCITE] = Blocks.CALCITE.defaultBlockState();
        states[VolcanoField.DRIPSTONE] = Blocks.DRIPSTONE_BLOCK.defaultBlockState();
        states[VolcanoField.GLOWSTONE] = Blocks.GLOWSTONE.defaultBlockState();
        states[VolcanoField.MUD] = Blocks.MUD.defaultBlockState();
        return states;
    }

    /** Maps a Volcano material id to its block state (null for air / invalid ids). */
    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public VolcanoChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0);
    }

    VolcanoChunkGenerator(BiomeSource biomeSource, int borderGrid) {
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

    /** Picks a calm lowland spot near the origin for spawn. */
    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        VolcanoField field = new VolcanoField(randomState.seed(), this.borderGrid);
        for (int ring = 0; ring <= 7; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int wx = cx * 16 + 8;
                    int wz = cz * 16 + 8;
                    VolcanoField.ColumnPlan plan = field.planColumn(wx, wz);
                    if (!plan.hollow() && plan.fluidType() == VolcanoField.FLUID_NONE
                        && plan.spireTop() <= plan.exteriorTop()
                        && plan.groundTop() == plan.exteriorTop()
                        && plan.groundTop() >= 66 && plan.groundTop() <= 86) {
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
            Util.backgroundExecutor().forName("sonariaVolcano"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.field(seed));
    }

    VolcanoField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new VolcanoField(s, this.borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, VolcanoField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        VolcanoField.ColumnPlan[][] plans = new VolcanoField.ColumnPlan[16][16];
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
                    VolcanoField.ColumnPlan plan = field.planColumn(x, z);
                    plans[lx][lz] = plan;
                    int fluidLevel = plan.fluidLevel() == Integer.MIN_VALUE ? plan.topSolid() : plan.fluidLevel();
                    int fillTo = Math.min(Math.max(plan.topSolid(), fluidLevel), VolcanoField.MAX_Y);
                    for (int y = VolcanoField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == VolcanoField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                        if (material == VolcanoField.WATER) {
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
        placeEntranceSlabs(chunk, sections, field, minX, minZ, maxX, maxZ);
        placeStalactites(chunk, sections, field, minX, minZ, maxX, maxZ);
        placeGlowSpots(chunk, sections, field, minX, minZ, maxX, maxZ);
        placeInteriorTrees(chunk, sections, field, seed, minX, minZ, maxX, maxZ);
        return chunk;
    }

    /** Bottom slabs for the gentle half-block steps of the volcano entrance tunnels. */
    private static void placeEntranceSlabs(ChunkAccess chunk, LevelChunkSection[] sections, VolcanoField field,
                                           int minX, int minZ, int maxX, int maxZ) {
        List<VolcanoField.EntranceSlab> slabs = field.entranceSlabsNear(minX, minZ, maxX, maxZ);
        if (slabs.isEmpty()) {
            return;
        }
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (VolcanoField.EntranceSlab slab : slabs) {
                int lx = slab.x() - minX;
                int lz = slab.z() - minZ;
                if (lx < 0 || lx > 15 || lz < 0 || lz > 15) {
                    continue;
                }
                int y = slab.y();
                if (chunk.isOutsideBuildHeight(y) || y - 1 <= VolcanoField.MIN_Y) {
                    continue;
                }
                if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                    continue;
                }
                BlockState below = getBlock(chunk, sections, lx, y - 1, lz);
                if (below.isAir() || below.is(Blocks.WATER) || below.is(Blocks.LAVA)
                    || below.getBlock() instanceof SlabBlock) {
                    continue;
                }
                BlockState state = slab.style() == 0 ? SLAB_BLACKSTONE
                    : (slab.style() == 1 ? SLAB_POLISHED : SLAB_TUFF);
                setBlock(chunk, sections, lx, y, lz, state);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /** Hanging pale calcite + pointed-dripstone stalactites inside hollow chambers. */
    private static void placeStalactites(ChunkAccess chunk, LevelChunkSection[] sections, VolcanoField field,
                                         int minX, int minZ, int maxX, int maxZ) {
        List<VolcanoField.StalactiteSpot> spots = field.stalactitesNear(minX, minZ, maxX, maxZ);
        if (spots.isEmpty()) {
            return;
        }
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (VolcanoField.StalactiteSpot spot : spots) {
                int lx = spot.x() - minX;
                int lz = spot.z() - minZ;
                if (lx < 0 || lx > 15 || lz < 0 || lz > 15) {
                    continue;
                }
                VolcanoField.ColumnPlan plan = field.planColumn(spot.x(), spot.z());
                if (!plan.hollow() || plan.airHigh().length == 0) {
                    continue;
                }
                int airTop = Integer.MIN_VALUE;
                for (int i = 0; i < plan.airHigh().length; i++) {
                    airTop = Math.max(airTop, plan.airHigh()[i]);
                }
                if (airTop <= VolcanoField.MIN_Y + 2 || airTop >= plan.topSolid()) {
                    continue;
                }
                int floorLimit = plan.groundTop();
                if (plan.fluidType() == VolcanoField.FLUID_WATER && plan.fluidLevel() > floorLimit) {
                    floorLimit = plan.fluidLevel();
                }
                int available = airTop - floorLimit;
                if (available < 2) {
                    continue;
                }
                int calciteLen = Math.min(spot.calciteLen(), Math.max(0, available - 1));
                int dripLen = Math.min(spot.dripLen(), Math.max(0, available - calciteLen));
                if (calciteLen + dripLen <= 0) {
                    continue;
                }
                // validate air cells first
                boolean ok = true;
                for (int i = 0; i < calciteLen + dripLen; i++) {
                    int y = airTop - i;
                    if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    continue;
                }
                for (int i = 0; i < calciteLen; i++) {
                    setBlock(chunk, sections, lx, airTop - i, lz, CALCITE);
                }
                for (int i = 0; i < dripLen; i++) {
                    int y = airTop - calciteLen - i;
                    BlockState state;
                    if (i == dripLen - 1) {
                        state = DRIP_TIP;
                    } else if (i == 0) {
                        state = dripLen >= 4 ? DRIP_BASE : DRIP_FRUSTUM;
                    } else if (i == dripLen - 2) {
                        state = DRIP_FRUSTUM;
                    } else {
                        state = DRIP_MIDDLE;
                    }
                    setBlock(chunk, sections, lx, y, lz, state);
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /** Embedded glowstone in hollow/entrance ceilings for sparse interior light. */
    private static void placeGlowSpots(ChunkAccess chunk, LevelChunkSection[] sections, VolcanoField field,
                                       int minX, int minZ, int maxX, int maxZ) {
        List<VolcanoField.GlowSpot> spots = field.glowSpotsNear(minX, minZ, maxX, maxZ);
        if (spots.isEmpty()) {
            return;
        }
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (VolcanoField.GlowSpot spot : spots) {
                int lx = spot.x() - minX;
                int lz = spot.z() - minZ;
                if (lx < 0 || lx > 15 || lz < 0 || lz > 15) {
                    continue;
                }
                VolcanoField.ColumnPlan plan = field.planColumn(spot.x(), spot.z());
                if (plan.airHigh().length == 0) {
                    continue;
                }
                int airHigh = Integer.MIN_VALUE;
                for (int i = 0; i < plan.airHigh().length; i++) {
                    airHigh = Math.max(airHigh, plan.airHigh()[i]);
                }
                int y = airHigh + 1;
                if (y <= VolcanoField.MIN_Y + 1 || y > VolcanoField.MAX_Y || chunk.isOutsideBuildHeight(y)
                    || chunk.isOutsideBuildHeight(y - 1)) {
                    continue;
                }
                BlockState at = getBlock(chunk, sections, lx, y, lz);
                BlockState below = getBlock(chunk, sections, lx, y - 1, lz);
                if (!at.isAir() && !at.is(Blocks.WATER) && !at.is(Blocks.LAVA) && below.isAir()) {
                    setBlock(chunk, sections, lx, y, lz, GLOWSTONE);
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /** Builds deterministic dark interior trees from site spots, writing only the part inside this chunk. */
    private static void placeInteriorTrees(ChunkAccess chunk, LevelChunkSection[] sections, VolcanoField field,
                                           long seed, int minX, int minZ, int maxX, int maxZ) {
        List<VolcanoField.TreeSpot> spots = field.treeSpotsNear(minX - 9, minZ - 9, maxX + 9, maxZ + 9);
        if (spots.isEmpty()) {
            return;
        }
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (VolcanoField.TreeSpot spot : spots) {
                placeInteriorTree(chunk, sections, spot, minX, minZ);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    private static void placeInteriorTree(ChunkAccess chunk, LevelChunkSection[] sections,
                                          VolcanoField.TreeSpot spot, int minX, int minZ) {
        Random random = new Random(spot.seed());
        int cx = spot.x();
        int cz = spot.z();
        int baseY = spot.baseSolidY() + 1;
        int height = spot.height();
        // validate trunk cells inside this chunk are free
        int tx = cx, tz = cz;
        boolean ok = true;
        for (int y = 0; y < height; y++) {
            if (y == spot.bendAt()) {
                tx += spot.bendDX();
                tz += spot.bendDZ();
            }
            int lx = tx - minX, lz = tz - minZ;
            if (lx >= 0 && lx <= 15 && lz >= 0 && lz <= 15) {
                BlockState cur = getBlock(chunk, sections, lx, baseY + y, lz);
                if (!cur.isAir() && !isLeafBlock(cur)) {
                    ok = false;
                    break;
                }
            }
        }
        if (!ok) {
            return;
        }
        tx = cx;
        tz = cz;
        for (int y = 0; y < height; y++) {
            if (y == spot.bendAt() && (spot.bendDX() != 0 || spot.bendDZ() != 0)) {
                int lx = tx - minX, lz = tz - minZ;
                BlockState connector = spot.bendDX() != 0 ? LOG_X : LOG_Z;
                if (lx >= 0 && lx <= 15 && lz >= 0 && lz <= 15
                    && canOverwriteTrunk(getBlock(chunk, sections, lx, baseY + y, lz))) {
                    setBlock(chunk, sections, lx, baseY + y, lz, connector);
                }
                tx += spot.bendDX();
                tz += spot.bendDZ();
            }
            int lx = tx - minX, lz = tz - minZ;
            if (lx >= 0 && lx <= 15 && lz >= 0 && lz <= 15
                && canOverwriteTrunk(getBlock(chunk, sections, lx, baseY + y, lz))) {
                setBlock(chunk, sections, lx, baseY + y, lz, LOG_Y);
            }
        }
        double centerX = tx + 0.5;
        double centerZ = tz + 0.5;
        double canopyY = baseY + height - 1;
        double radius = spot.radius();
        double halfThick = spot.halfThick();
        int lobeCount = 1 + random.nextInt(2);
        placeLeafLobe(chunk, sections, centerX, canopyY, centerZ, radius,
            radius * (0.84 + random.nextDouble() * 0.2), halfThick, random, minX, minZ);
        double startAngle = random.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < lobeCount; i++) {
            double angle = startAngle + i * (Math.PI * 2.0 / Math.max(1, lobeCount))
                + (random.nextDouble() - 0.5) * 0.7;
            double dist = radius * (0.40 + random.nextDouble() * 0.22);
            double lx = centerX + Math.cos(angle) * dist;
            double lz = centerZ + Math.sin(angle) * dist;
            double ly = canopyY + (random.nextDouble() - 0.5) * 1.2;
            double lr = radius * (0.52 + random.nextDouble() * 0.18);
            double lt = halfThick * (0.72 + random.nextDouble() * 0.2);
            placeLeafLobe(chunk, sections, lx, ly, lz, lr, lr * (0.86 + random.nextDouble() * 0.18),
                lt, random, minX, minZ);
        }
    }

    private static void placeLeafLobe(ChunkAccess chunk, LevelChunkSection[] sections, double cx, double cy,
                                      double cz, double rx, double rz, double halfThick, Random random,
                                      int minX, int minZ) {
        int x0 = (int) Math.floor(cx);
        int z0 = (int) Math.floor(cz);
        int rxCeil = (int) Math.ceil(rx);
        int rzCeil = (int) Math.ceil(rz);
        int yCeil = (int) Math.ceil(halfThick) + 1;
        for (int dx = -rxCeil; dx <= rxCeil; dx++) {
            double nx = (x0 + dx + 0.5 - cx) / rx;
            if (Math.abs(nx) >= 1.0) {
                continue;
            }
            for (int dz = -rzCeil; dz <= rzCeil; dz++) {
                double nz = (z0 + dz + 0.5 - cz) / rz;
                double r2 = nx * nx + nz * nz;
                if (r2 >= 1.0) {
                    continue;
                }
                double yy = Math.sqrt(1.0 - r2) * halfThick;
                int yMin = (int) Math.round(cy - yy * 0.55);
                int yMax = (int) Math.round(cy + yy);
                if (r2 > 0.80) {
                    yMin -= 1;
                }
                if (yMax < yMin) {
                    yMax = yMin;
                }
                int wx = x0 + dx, wz = z0 + dz;
                int lx = wx - minX, lz = wz - minZ;
                if (lx < 0 || lx > 15 || lz < 0 || lz > 15) {
                    continue;
                }
                for (int y = Math.max(yMin, (int) Math.floor(cy) - yCeil); y <= yMax; y++) {
                    BlockState cur = getBlock(chunk, sections, lx, y, lz);
                    if (cur.isAir()) {
                        BlockState leaf = random.nextDouble() < 0.14 ? LEAF_ALT : LEAF;
                        setBlock(chunk, sections, lx, y, lz, leaf);
                    }
                }
            }
        }
    }

    private static boolean canOverwriteTrunk(BlockState state) {
        return state.isAir() || isLeafBlock(state);
    }

    private static boolean isLeafBlock(BlockState state) {
        return state.is(Blocks.DARK_OAK_LEAVES) || state.is(Blocks.AZALEA_LEAVES)
            || state.is(Blocks.FLOWERING_AZALEA_LEAVES);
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

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        VolcanoField field = this.field(randomState.seed());
        VolcanoField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, VolcanoField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), VolcanoField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == VolcanoField.AIR) {
                continue;
            }
            if (material == VolcanoField.WATER) {
                column.setFluid(y, WATER);
            } else if (material == VolcanoField.LAVA) {
                column.setFluid(y, LAVA);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return VolcanoField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return VolcanoField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return VolcanoField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 88;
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
        addFact.accept("Sonaria generator", "extinct_volcano (dark terraced cones, hollow interior with stepped floors, water, entrance ramps, spires, ridges, cooled flows, ponds)");
    }
}
