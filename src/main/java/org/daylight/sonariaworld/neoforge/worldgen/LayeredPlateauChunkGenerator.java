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
import org.daylight.sonariaworld.common.worldgen.ArchDesertField;
import org.daylight.sonariaworld.common.worldgen.LayeredPlateauField;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the "Layered Plateau Desert" biome variation.
 *
 * <p>Uses {@link LayeredPlateauField}: dunes plus stair-stepped sandstone plateaus with inner terrace descents,
 * small flush ponds on flat benches, ordinary Arch Desert lowland relief/oases, near-top vertical erosion and
 * multiple worm-like tunnels from the outside into every real inner terrace floor and contained pond-to-pond waterfalls.
 * Vanilla structures and carvers are disabled; terrain columns are analytic and
 * chunk-boundary safe.</p>
 */
public final class LayeredPlateauChunkGenerator extends ChunkGenerator {
    public static final MapCodec<LayeredPlateauChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(LayeredPlateauChunkGenerator::new))
    );

    private static final BlockState FALLBACK = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();
    private final int borderGrid;
    private final ConcurrentHashMap<Long, LayeredPlateauField> fieldCache = new ConcurrentHashMap<>();

    public LayeredPlateauChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0);
    }

    LayeredPlateauChunkGenerator(BiomeSource biomeSource, int borderGrid) {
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

    /** Spawns on calm sand just outside the nearest plateau complex so the layered terraces are visible nearby. */
    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        LayeredPlateauField field = new LayeredPlateauField(randomState.seed());
        LayeredPlateauField.PlateauSite site = field.nearestPlateau(0, 0, 8);
        if (site != null) {
            double baseDist = site.radius * 1.55 + 20.0;
            for (int attempt = 0; attempt < 48; attempt++) {
                double angle = attempt * 2.399963229728653; // golden angle spreads candidates around the site
                double dist = baseDist + (attempt % 5) * 7.0;
                int x = (int) Math.floor(site.centerX + Math.cos(angle) * dist);
                int z = (int) Math.floor(site.centerZ + Math.sin(angle) * dist);
                LayeredPlateauField.ColumnPlan plan = field.planColumn(x, z);
                if (!plan.terrace() && plan.waterLevel() == Integer.MIN_VALUE) {
                    return new ChunkPos(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
                }
            }
        }
        for (int ring = 0; ring <= 12; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int x = cx * 16 + 8;
                    int z = cz * 16 + 8;
                    LayeredPlateauField.ColumnPlan plan = field.planColumn(x, z);
                    if (!plan.terrace() && plan.waterLevel() == Integer.MIN_VALUE) {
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
            Util.backgroundExecutor().forName("sonariaLayeredPlateau"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.field(seed));
    }

    LayeredPlateauField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new LayeredPlateauField(s, this.borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, 0);
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid) {
        return buildChunk(chunk, seed, borderGrid, new LayeredPlateauField(seed, borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, LayeredPlateauField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();
        LayeredPlateauField.ColumnPlan[][] plans = new LayeredPlateauField.ColumnPlan[16][16];
        boolean hasTerrace = false;

        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    LayeredPlateauField.ColumnPlan plan = field.planColumn(x, z);
                    plans[lx][lz] = plan;
                    if (plan.terrace() && !plan.pond() && !plan.pondShore()) {
                        hasTerrace = true;
                    }
                    int top = plan.topSolid();
                    int waterLevel = plan.waterLevel();
                    int fillTo = Math.max(top, waterLevel == Integer.MIN_VALUE ? top : waterLevel);
                    for (int y = LayeredPlateauField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == LayeredPlateauField.AIR) {
                            continue;
                        }
                        setBlock(chunk, sections, lx, y, lz,
                            ArchDesertChunkGenerator.blockState(material), FALLBACK);
                        if (material == LayeredPlateauField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }

            // Ordinary mountain-free landscape in open lowlands: Arch Desert sandstone hills, knobs and aprons.
            applyLowlandRelief(chunk, sections, field, plans, minX, minZ, maxX, maxZ, borderGrid);

            // Near-top vertically elongated erosion that cuts the ring contour and breaks up the flat top.
            if (hasTerrace) {
                int margin = LayeredPlateauField.EROSION_GRID_MARGIN;
                LayeredPlateauField.CarveGrid grid = new LayeredPlateauField.CarveGrid(
                    field, minX - margin, minZ - margin, maxX + margin, maxZ + margin);
                int maxDepth = LayeredPlateauField.TOP_EROSION_MAX_DEPTH;
                for (int lx = 0; lx < 16; lx++) {
                    int x = minX + lx;
                    for (int lz = 0; lz < 16; lz++) {
                        int z = minZ + lz;
                        LayeredPlateauField.ColumnPlan plan = plans[lx][lz];
                        if (!plan.terrace() || plan.pond() || plan.pondShore()) {
                            continue;
                        }
                        int top = plan.topSolid();
                        int yMin = Math.max(plan.groundY() + 2, top - maxDepth);
                        boolean topZone = field.inTopZone(x, z, top);
                        for (int y = yMin; y <= top; y++) {
                            if (field.carvesAt(x, y, z, plan, topZone, grid)) {
                                setBlock(chunk, sections, lx, y, lz, AIR, FALLBACK);
                            }
                        }
                    }
                }
            }

            // Worm-like radial tunnels connecting outside cliffs with each real inner terrace floor.
            applyRimTunnels(chunk, sections, field, plans, minX, minZ, maxX, maxZ);

            // Contained bench-pond waterfall channels carved/filled after tunnels so mouths stay open.
            applyWaterfalls(chunk, sections, field, minX, minZ, maxX, maxZ, postPos);

            // Occasional low oasis rock arches in open lowlands (shared with Arch Desert across biome borders).
            List<ArchDesertField.OasisArch> arches = field.oasisArchesNear(minX, minZ, maxX, maxZ);
            ArchDesertChunkGenerator.applyOasisArches(chunk, sections, arches, minX, minZ, maxX, maxZ, plans);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        return chunk;
    }

    /** Carves the worm-like rim-to-basin tunnels (and clipped lowland approaches). */
    private static void applyRimTunnels(ChunkAccess chunk, LevelChunkSection[] sections, LayeredPlateauField field,
                                          LayeredPlateauField.ColumnPlan[][] plans, int minX, int minZ,
                                          int maxX, int maxZ) {
        List<LayeredPlateauField.RimTunnel> caves = field.rimTunnelsNear(minX, minZ, maxX, maxZ);
        for (int c = 0; c < caves.size(); c++) {
            LayeredPlateauField.RimTunnel cave = caves.get(c);
            int fromX = Math.max(minX, (int) Math.floor(cave.minX()));
            int toX = Math.min(maxX, (int) Math.ceil(cave.maxX()));
            int fromZ = Math.max(minZ, (int) Math.floor(cave.minZ()));
            int toZ = Math.min(maxZ, (int) Math.ceil(cave.maxZ()));
            int fromY = Math.max(LayeredPlateauField.MIN_Y, (int) Math.floor(cave.minY()));
            int toY = Math.min(LayeredPlateauField.MAX_Y, (int) Math.ceil(cave.maxY()));
            for (int x = fromX; x <= toX; x++) {
                int lx = x - minX;
                for (int z = fromZ; z <= toZ; z++) {
                    int lz = z - minZ;
                    LayeredPlateauField.ColumnPlan plan = plans[lx][lz];
                    boolean lowland = plan.archPlan() != null;
                    if (lowland && plan.waterLevel() != Integer.MIN_VALUE) {
                        continue; // never open/drain oasis basins in the lowlands
                    }
                    for (int y = fromY; y <= toY; y++) {
                        if (!cave.contains(x + 0.5, y + 0.5, z + 0.5)) {
                            continue;
                        }
                        if (!lowland && (plan.pond() || plan.pondShore()) && y >= plan.topSolid() - 1) {
                            // Protect pond water and its solid floor; normal terrace mouths are carved fully open.
                            continue;
                        }
                        setBlock(chunk, sections, lx, y, lz, AIR, FALLBACK);
                    }
                }
            }
        }
        // Sparse glowstone recessed in tunnel ceilings so rim tunnels are not pitch black.
        long lightSeed = field.seed() ^ 0x7717E11L;
        for (int c = 0; c < caves.size(); c++) {
            LayeredPlateauField.RimTunnel cave = caves.get(c);
            int fromX = Math.max(minX, (int) Math.floor(cave.minX()));
            int toX = Math.min(maxX, (int) Math.ceil(cave.maxX()));
            int fromZ = Math.max(minZ, (int) Math.floor(cave.minZ()));
            int toZ = Math.min(maxZ, (int) Math.ceil(cave.maxZ()));
            int fromY = Math.max(LayeredPlateauField.MIN_Y, (int) Math.floor(cave.minY()));
            int toY = Math.min(LayeredPlateauField.MAX_Y - 2, (int) Math.ceil(cave.maxY()));
            for (int x = fromX; x <= toX; x++) {
                int lx = x - minX;
                for (int z = fromZ; z <= toZ; z++) {
                    int lz = z - minZ;
                    for (int y = fromY; y <= toY; y++) {
                        if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                            continue;
                        }
                        BlockState ceiling = getBlock(chunk, sections, lx, y + 1, lz);
                        if (ceiling.isAir() || ceiling.is(Blocks.WATER) || ceiling.is(Blocks.LAVA)) {
                            continue;
                        }
                        BlockState above = getBlock(chunk, sections, lx, y + 2, lz);
                        if (above.isAir() || above.is(Blocks.WATER)) {
                            continue;
                        }
                        if (lightRoll(lightSeed, x, y, z) < 0.015) {
                            setBlock(chunk, sections, lx, y + 1, lz, GLOWSTONE, FALLBACK);
                        }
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

    private static double lightRoll(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    /** Carves and fills contained bench-pond waterfall channels (water, full-height fall slot, solid banks). */
    private static void applyWaterfalls(ChunkAccess chunk, LevelChunkSection[] sections, LayeredPlateauField field,
                                        int minX, int minZ, int maxX, int maxZ, BlockPos.MutableBlockPos postPos) {
        List<LayeredPlateauField.Waterfall> falls = field.waterfallsNear(minX, minZ, maxX, maxZ);
        for (int fi = 0; fi < falls.size(); fi++) {
            LayeredPlateauField.Waterfall fall = falls.get(fi);
            HashSet<Long> pathKeys = new HashSet<>();
            for (LayeredPlateauField.StreamCell c : fall.cells) {
                pathKeys.add(pack(c.x(), c.z()));
            }
            for (int ci = 0; ci < fall.cells.size(); ci++) {
                LayeredPlateauField.StreamCell c = fall.cells.get(ci);
                int x = c.x();
                int z = c.z();
                int lx = x - minX;
                int lz = z - minZ;
                boolean inChunk = lx >= 0 && lx < 16 && lz >= 0 && lz < 16;
                int kind = c.kind();
                if (inChunk) {
                    if (kind == LayeredPlateauField.STREAM_FALL) {
                        ensureSolid(chunk, sections, field, lx, fall.lowerLevel - 1, lz, x, z);
                        for (int y = fall.lowerLevel; y <= fall.upperLevel; y++) {
                            setBlock(chunk, sections, lx, y, lz, WATER, FALLBACK);
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    } else {
                        int wl = kind == LayeredPlateauField.STREAM_UPPER ? fall.upperLevel : fall.lowerLevel;
                        for (int y = wl + 1; y <= fall.upperLevel; y++) {
                            setBlock(chunk, sections, lx, y, lz, AIR, FALLBACK);
                        }
                        ensureSolid(chunk, sections, field, lx, wl - 1, lz, x, z);
                        setBlock(chunk, sections, lx, wl, lz, WATER, FALLBACK);
                        chunk.markPosForPostProcessing(postPos.set(x, wl, z));
                    }
                }
                // Fill solid banks if natural terrain does not already cover the water level.
                applyBank(chunk, sections, field, c.bank1X(), c.bank1Z(), kind, fall, minX, minZ, maxX, maxZ, pathKeys, postPos);
                applyBank(chunk, sections, field, c.bank2X(), c.bank2Z(), kind, fall, minX, minZ, maxX, maxZ, pathKeys, postPos);
            }
        }
    }

    private static void applyBank(ChunkAccess chunk, LevelChunkSection[] sections, LayeredPlateauField field,
                                  int x, int z, int kind, LayeredPlateauField.Waterfall fall,
                                  int minX, int minZ, int maxX, int maxZ,
                                  HashSet<Long> pathKeys, BlockPos.MutableBlockPos postPos) {
        int lx = x - minX;
        int lz = z - minZ;
        if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16 || pathKeys.contains(pack(x, z)) || fall.isPondCell(x, z)) {
            return;
        }
        int yFrom;
        int yTo;
        if (kind == LayeredPlateauField.STREAM_FALL) {
            yFrom = fall.lowerLevel;
            yTo = fall.upperLevel;
        } else if (kind == LayeredPlateauField.STREAM_UPPER) {
            yFrom = fall.upperLevel;
            yTo = fall.upperLevel;
        } else {
            yFrom = fall.lowerLevel;
            yTo = fall.lowerLevel;
        }
        for (int y = yFrom; y <= yTo; y++) {
            if (isOpen(chunk, sections, lx, y, lz)) {
                setBlock(chunk, sections, lx, y, lz,
                    ArchDesertChunkGenerator.blockState(field.sandstoneMaterial(x, y, z)), FALLBACK);
            }
        }
    }

    private static void ensureSolid(ChunkAccess chunk, LevelChunkSection[] sections, LayeredPlateauField field,
                                    int lx, int y, int lz, int x, int z) {
        if (chunk.isOutsideBuildHeight(y) || isOpen(chunk, sections, lx, y, lz)) {
            setBlock(chunk, sections, lx, y, lz,
                ArchDesertChunkGenerator.blockState(field.sandstoneMaterial(x, y, z)), FALLBACK);
        }
    }

    private static boolean isOpen(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return true;
        }
        BlockState state = sections[chunk.getSectionIndex(y)]
            .getBlockState(lx, SectionPos.sectionRelative(y), lz);
        return state.isAir() || state.is(Blocks.WATER);
    }

    private static long pack(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }
    /** Adds the previous biome's simple sandstone hills/knobs + aprons only on open lowland columns. */
    private static void applyLowlandRelief(ChunkAccess chunk, LevelChunkSection[] sections, LayeredPlateauField field,
                                           LayeredPlateauField.ColumnPlan[][] plans, int minX, int minZ,
                                           int maxX, int maxZ, int borderGrid) {
        List<ArchDesertField.Formation> relief = field.landscapeReliefNear(minX, minZ, maxX, maxZ);
        ArchDesertChunkGenerator.filterBorderFormations(relief, minX, minZ, borderGrid);
        if (relief.isEmpty()) {
            return;
        }
        // Smooth aprons first (same order as ArchDesertChunkGenerator).
        for (int i = 0; i < relief.size(); i++) {
            ArchDesertField.Formation f = relief.get(i);
            int fromX = Math.max(minX, (int) Math.floor(f.minX));
            int toX = Math.min(maxX, (int) Math.ceil(f.maxX));
            int fromZ = Math.max(minZ, (int) Math.floor(f.minZ));
            int toZ = Math.min(maxZ, (int) Math.ceil(f.maxZ));
            for (int x = fromX; x <= toX; x++) {
                int lx = x - minX;
                for (int z = fromZ; z <= toZ; z++) {
                    int lz = z - minZ;
                    LayeredPlateauField.ColumnPlan plan = plans[lx][lz];
                    if (plan.archPlan() == null) {
                        continue; // terrace / bench pond column: owned by the layered plateau
                    }
                    int surface = plan.topSolid();
                    if (plan.waterLevel() != Integer.MIN_VALUE && plan.waterLevel() > surface) {
                        continue; // never fill oasis water
                    }
                    int extra = (int) Math.floor(f.apronThickness(x + 0.5, z + 0.5));
                    if (extra <= 0) {
                        continue;
                    }
                    int maxY = Math.min(LayeredPlateauField.MAX_Y, surface + extra);
                    for (int y = surface + 1; y <= maxY; y++) {
                        int material = y == maxY ? plan.sandMaterial() : field.sandstoneMaterial(x, y, z);
                        setBlock(chunk, sections, lx, y, lz,
                            ArchDesertChunkGenerator.blockState(material), FALLBACK);
                    }
                }
            }
        }
        // Then simple hill/knob rock bodies.
        for (int i = 0; i < relief.size(); i++) {
            ArchDesertField.Formation f = relief.get(i);
            int fromX = Math.max(minX, (int) Math.floor(f.minX));
            int toX = Math.min(maxX, (int) Math.ceil(f.maxX));
            int fromZ = Math.max(minZ, (int) Math.floor(f.minZ));
            int toZ = Math.min(maxZ, (int) Math.ceil(f.maxZ));
            int fromY = Math.max(LayeredPlateauField.MIN_Y, (int) Math.floor(f.minY));
            int toY = Math.min(LayeredPlateauField.MAX_Y, (int) Math.ceil(f.maxY));
            for (int x = fromX; x <= toX; x++) {
                int lx = x - minX;
                for (int z = fromZ; z <= toZ; z++) {
                    int lz = z - minZ;
                    LayeredPlateauField.ColumnPlan plan = plans[lx][lz];
                    if (plan.archPlan() == null) {
                        continue;
                    }
                    int surface = plan.topSolid();
                    if (plan.waterLevel() != Integer.MIN_VALUE && plan.waterLevel() > surface) {
                        surface = plan.waterLevel();
                    }
                    int startY = Math.max(fromY, surface + 1);
                    for (int y = startY; y <= toY; y++) {
                        if (f.contains(x + 0.5, y + 0.5, z + 0.5)) {
                            setBlock(chunk, sections, lx, y, lz,
                                ArchDesertChunkGenerator.blockState(field.sandstoneMaterial(x, y, z)), FALLBACK);
                        }
                    }
                }
            }
        }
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
        LayeredPlateauField field = this.field(randomState.seed());
        LayeredPlateauField.ColumnPlan plan = field.planColumn(x, z);
        List<ArchDesertField.OasisArch> arches = plan.archPlan() != null
            ? field.oasisArchesNear(x, z, x, z) : List.of();
        int reliefTop = plan.topSolid();
        if (plan.archPlan() != null) {
            List<ArchDesertField.Formation> relief = field.landscapeReliefNear(x, z, x, z);
            ArchDesertChunkGenerator.filterBorderFormations(relief, x, z, this.borderGrid);
            reliefTop = field.lowlandReliefTop(plan, x, z, relief);
        }
        int fromY = Math.max(minY, LayeredPlateauField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), LayeredPlateauField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            if (y > plan.topSolid() && y <= reliefTop) {
                column.setSolid(y);
                continue;
            }
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == LayeredPlateauField.AIR || material == LayeredPlateauField.WATER) {
                for (int i = 0; i < arches.size(); i++) {
                    if (arches.get(i).contains(x + 0.5, y + 0.5, z + 0.5)) {
                        material = arches.get(i).material(x, y, z);
                        break;
                    }
                }
            }
            if (material == LayeredPlateauField.AIR) {
                continue;
            }
            if (material == LayeredPlateauField.WATER) {
                column.setFluid(y, ArchDesertChunkGenerator.blockState(LayeredPlateauField.WATER));
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return LayeredPlateauField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return LayeredPlateauField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return LayeredPlateauField.GEN_DEPTH;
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
        addFact.accept("Sonaria generator", "layered_plateau_desert (stepped sandstone plateaus + worm rim-to-basin tunnels + bench ponds + Arch lowland relief/oases)");
    }
}
