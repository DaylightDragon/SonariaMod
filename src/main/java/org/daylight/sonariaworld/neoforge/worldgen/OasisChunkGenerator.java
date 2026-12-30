package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.Codec;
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
import org.daylight.sonariaworld.common.worldgen.OasisField;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Chunk generator for the Oasis landmark biome / routed Oasis chunks.
 *
 * <p>Builds the ordinary desert base first (so features/relief outside the Oasis influence boundary match the
 * neighbouring desert chunks exactly), then overlays the oasis basin, pond, terraced sandstone framework, walkable
 * bridges/stairs, waterfall and lush vegetation inside the site influence circle.</p>
 */
public final class OasisChunkGenerator extends ChunkGenerator {
    public static final MapCodec<OasisChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
            Codec.BOOL.optionalFieldOf("single_site", false).forGetter(g -> g.singleSite)
        ).apply(instance, instance.stable(OasisChunkGenerator::new))
    );

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState SUGAR_CANE = Blocks.SUGAR_CANE.defaultBlockState();
    private static final BlockState LILY_PAD = Blocks.LILY_PAD.defaultBlockState();
    private static final BlockState SEAGRASS = Blocks.SEAGRASS.defaultBlockState();
    private static final BlockState MOSS_CARPET = Blocks.MOSS_CARPET.defaultBlockState();
    private static final BlockState DEAD_BUSH = Blocks.DEAD_BUSH.defaultBlockState();
    private static final BlockState HANGING_ROOTS = Blocks.HANGING_ROOTS.defaultBlockState();
    private static final BlockState OCHRE_LIGHT = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
    private static final BlockState SHROOM_LIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState PALM_TRUNK = Blocks.STRIPPED_JUNGLE_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState PALM_LEAF = Blocks.JUNGLE_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState AZALEA_LEAF = Blocks.AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState FLOWERING_AZALEA_LEAF = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, true);

    private final int borderGrid;
    private final boolean singleSite;
    private final ConcurrentHashMap<Long, OasisField> singleFields = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[OasisField.MATERIAL_COUNT];
        for (int i = 0; i < ArchDesertField.MATERIAL_COUNT; i++) {
            states[i] = ArchDesertChunkGenerator.blockState(i);
        }
        // Dry desert oasis palette: moss only in damp spots around the pond, never grass blocks.
        states[OasisField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[OasisField.DIRT] = Blocks.DIRT.defaultBlockState();
        return states;
    }

    static BlockState blockState(int material) {
        if (material < 0 || material >= STATES.length || STATES[material] == null) {
            return FALLBACK;
        }
        return STATES[material];
    }

    public OasisChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0, false);
    }

    public OasisChunkGenerator(BiomeSource biomeSource, boolean singleSite) {
        this(biomeSource, 0, singleSite);
    }

    OasisChunkGenerator(BiomeSource biomeSource, int borderGrid) {
        this(biomeSource, borderGrid, false);
    }

    OasisChunkGenerator(BiomeSource biomeSource, int borderGrid, boolean singleSite) {
        super(biomeSource);
        this.borderGrid = borderGrid;
        this.singleSite = singleSite;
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
        return new ChunkPos(0, 0);
    }

    private static ArchDesertField.Style baseStyle() {
        return BiomeBorderField.isAnchorWorld() ? ArchDesertField.Style.PLAIN : ArchDesertField.Style.MIXED;
    }

    private OasisField fieldFor(long seed) {
        if (this.singleSite) {
            return this.singleFields.computeIfAbsent(seed, s -> new OasisField(s, 0, true));
        }
        return OasisField.sharedField(seed, this.borderGrid);
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(
        ChunkAccess chunk, Blender blender, RandomState randomState, StructureManager structureManager,
        @Nullable WorldGenRegion carverBiomeRegion, Set<Holder<Biome>> possibleBiomes
    ) {
        long seed = randomState.seed();
        return CompletableFuture.supplyAsync(() -> this.buildOwnChunk(chunk, seed),
            Util.backgroundExecutor().forName("sonariaOasis"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        OasisField field = this.fieldFor(seed);
        return buildWithField(chunk, seed, this.borderGrid, field, baseStyle());
    }

    /** Entry point used by the standalone general desert when a chunk overlaps a mixed-world Oasis site. */
    static ChunkAccess buildStandaloneOasis(ChunkAccess chunk, long seed, int borderGrid,
                                            ArchDesertField.Style baseStyle) {
        OasisField field = OasisField.sharedField(seed, borderGrid);
        return buildWithField(chunk, seed, borderGrid, field, baseStyle);
    }

    private static ChunkAccess buildWithField(ChunkAccess chunk, long seed, int borderGrid, OasisField field,
                                              ArchDesertField.Style baseStyle) {
        ArchDesertChunkGenerator.buildBaseChunk(chunk, seed, borderGrid, baseStyle);
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        OasisField.Site site = siteForChunk(field, minX, minZ, minX + 15, minZ + 15);
        if (site == null) {
            return chunk;
        }
        overlayOasis(chunk, seed, field, site, minX, minZ);
        return chunk;
    }

    private static OasisField.Site siteForChunk(OasisField field, int minX, int minZ, int maxX, int maxZ) {
        int cx0 = Math.floorDiv((int) Math.floor(minX - OasisField.MAX_INFLUENCE), OasisField.SITE_CELL);
        int cx1 = Math.floorDiv((int) Math.floor(maxX + OasisField.MAX_INFLUENCE), OasisField.SITE_CELL);
        int cz0 = Math.floorDiv((int) Math.floor(minZ - OasisField.MAX_INFLUENCE), OasisField.SITE_CELL);
        int cz1 = Math.floorDiv((int) Math.floor(maxZ + OasisField.MAX_INFLUENCE), OasisField.SITE_CELL);
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                OasisField.Site site = field.siteAt(cx, cz);
                if (site == null) {
                    continue;
                }
                double nx = Math.max(minX, Math.min(site.centerX, maxX + 1.0));
                double nz = Math.max(minZ, Math.min(site.centerZ, maxZ + 1.0));
                double dx = site.centerX - nx;
                double dz = site.centerZ - nz;
                double r = site.influenceRadius + 1.0;
                if (dx * dx + dz * dz < r * r) {
                    return site;
                }
            }
        }
        return null;
    }

    private static void overlayOasis(ChunkAccess chunk, long seed, OasisField field, OasisField.Site site,
                                     int minX, int minZ) {
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();
        OasisField.ColumnPlan[][] plans = new OasisField.ColumnPlan[16][16];
        double fallRadius = Math.max(1.15, 1.45 * site.scale);
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    double px = x + 0.5;
                    double pz = z + 0.5;
                    if (!site.inInfluence(px, pz)) {
                        continue;
                    }
                    OasisField.ColumnPlan plan = field.planColumn(site, x, z);
                    plans[lx][lz] = plan;
                    boolean fallColumn = Math.hypot(px - site.fallX, pz - site.fallZ) <= fallRadius;
                    // Clear the whole column before rebuilding it with the oasis terrain and structure.
                    for (int y = OasisField.MIN_Y; y <= OasisField.MAX_Y; y++) {
                        setBlock(chunk, sections, lx, y, lz, AIR);
                    }
                    int fillTo = Math.max(plan.topSolid, plan.waterLevel == Integer.MIN_VALUE
                        ? plan.topSolid : plan.waterLevel);
                    for (int y = OasisField.MIN_Y; y <= fillTo; y++) {
                        int mat = field.terrainMaterial(plan, x, y, z);
                        if (mat == OasisField.AIR) {
                            continue;
                        }
                        setBlock(chunk, sections, lx, y, lz, blockState(mat));
                        if (mat == OasisField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                    for (int s = 0; s < plan.spanLow.length; s++) {
                        int lo = Math.max(OasisField.MIN_Y, plan.spanLow[s]);
                        int hi = Math.min(OasisField.MAX_Y, plan.spanHigh[s]);
                        for (int y = lo; y <= hi; y++) {
                            if (fallColumn && y >= site.waterY + 1 && y <= site.fallTopY) {
                                continue;
                            }
                            int mat = field.structureMaterial(site, x, y, z, plan.spanLow[s], plan.spanHigh[s],
                                plan.spanKind[s]);
                            setBlock(chunk, sections, lx, y, lz, blockState(mat));
                        }
                    }
                    if (fallColumn) {
                        for (int y = site.waterY + 1; y <= site.fallTopY; y++) {
                            setBlock(chunk, sections, lx, y, lz, blockState(OasisField.WATER));
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }
            decorate(chunk, sections, seed, field, site, minX, minZ, plans);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Decoration: palms, lush ground plants, sugar cane, lily pads, hanging roots and shelf lights
    // ---------------------------------------------------------------------------------------------

    private static void decorate(ChunkAccess chunk, LevelChunkSection[] sections, long seed, OasisField field,
                                 OasisField.Site site, int minX, int minZ,
                                 OasisField.ColumnPlan[][] plans) {
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                OasisField.ColumnPlan plan = plans[lx][lz];
                if (plan == null) {
                    continue;
                }
                double px = x + 0.5;
                double pz = z + 0.5;
                if (plan.waterLevel != Integer.MIN_VALUE) {
                    // Lily pads on open pond water.
                    if (plan.pond && hash01(seed, x, z, 101) < 0.11
                        && getBlock(chunk, sections, lx, plan.waterLevel, lz).is(Blocks.WATER)
                        && getBlock(chunk, sections, lx, plan.waterLevel + 1, lz).isAir()) {
                        setBlock(chunk, sections, lx, plan.waterLevel + 1, lz, LILY_PAD);
                    }
                    // Sparse seagrass on the shallow pond bed.
                    if (plan.pond && plan.waterLevel - plan.topSolid >= 2
                        && hash01(seed, x, z, 109) < 0.16
                        && getBlock(chunk, sections, lx, plan.topSolid + 1, lz).is(Blocks.WATER)) {
                        setBlock(chunk, sections, lx, plan.topSolid + 1, lz, SEAGRASS);
                    }
                } else {
                    int top = plan.topSolid;
                    boolean openAbove = getBlock(chunk, sections, lx, top + 1, lz).isAir()
                        && getBlock(chunk, sections, lx, top + 2, lz).isAir();
                    if (openAbove) {
                        int m = plan.surfaceMaterial;
                        double q = site.pondQ(px, pz);
                        if (plan.basin && !plan.path) {
                            double r = hash01(seed, x, z, 7);
                            // Sugar cane only right along the wet pond shoreline (no grass/flowers anywhere).
                            if ((m == OasisField.SAND || m == OasisField.RED_SAND || m == OasisField.MOSS)
                                && q > 1.0 && q < 1.40) {
                                if (r < 0.50 && hasPondNeighbour(site, x, z)) {
                                    int h = 1 + (int) (hash01(seed, x, z, 23) * 3.0);
                                    for (int k = 0; k < h; k++) {
                                        if (getBlock(chunk, sections, lx, top + 1 + k, lz).isAir()) {
                                            setBlock(chunk, sections, lx, top + 1 + k, lz, SUGAR_CANE);
                                        } else {
                                            break;
                                        }
                                    }
                                }
                            }
                            // Moss carpet softens the damp rim around the pond and the basin moss patches.
                            if (m == OasisField.MOSS && r > 0.62 && r < 0.84) {
                                setBlock(chunk, sections, lx, top + 1, lz, MOSS_CARPET);
                            }
                            // Ring of palms around the pond, one candidate per 6x6 cell.
                            tryPondPalm(chunk, sections, seed, site, x, z, plan, q);
                            // Dense low azalea/flowering shrubs in the damp basin ring.
                            tryWetBush(chunk, sections, seed, site, x, z, plan, q);
                        } else if (plan.plaza && !plan.basin && !plan.path) {
                            // Scattered palms and shrubs across the wider oasis plaza; dry sandy corners get dead bushes.
                            if (m == OasisField.SAND || m == OasisField.RED_SAND || m == OasisField.MOSS) {
                                tryPlazaPalm(chunk, sections, seed, site, x, z, plan, q);
                                tryPlazaBush(chunk, sections, seed, site, x, z, plan, q);
                                if (q > 1.55 && hash01(seed, x, z, 131) < 0.003) {
                                    setBlock(chunk, sections, lx, top + 1, lz, DEAD_BUSH);
                                }
                            }
                        }
                    }
                }
                // Hanging roots and occasional glowing shelf lights under rock/deck overhangs.
                for (int s = 0; s < plan.spanLow.length; s++) {
                    int lo = plan.spanLow[s];
                    if (lo <= plan.groundY + 4 || lo - 1 < OasisField.MIN_Y) {
                        continue;
                    }
                    if (!getBlock(chunk, sections, lx, lo - 1, lz).isAir()) {
                        continue;
                    }
                    double hr = hash01(seed, x, lo, z * 31 + s);
                    if (hr < 0.16) {
                        int len = 1 + (int) (hash01(seed, x, lo + 7, z * 17 + s) * 4.0);
                        for (int k = 0; k < len; k++) {
                            int yy = lo - 1 - k;
                            if (!getBlock(chunk, sections, lx, yy, lz).isAir()) {
                                break;
                            }
                            setBlock(chunk, sections, lx, yy, lz, HANGING_ROOTS);
                        }
                    }
                    if ((plan.spanKind[s] == OasisField.KIND_ROCK || plan.spanKind[s] == OasisField.KIND_SHELL
                        || plan.spanKind[s] == OasisField.KIND_ROOF)
                        && hr > 0.975 && lo > plan.groundY + 8) {
                        BlockState light = hash01(seed, x, lo, z + 71) > 0.45 ? OCHRE_LIGHT : SHROOM_LIGHT;
                        setBlock(chunk, sections, lx, lo, lz, light);
                    }
                }
            }
        }
        // Palms on the larger walkable decks (deterministic, one per deck).
        for (int d = 0; d < site.decks.length; d++) {
            OasisField.DeckInfo deck = site.decks[d];
            if (deck.radius() < 6.5) {
                continue;
            }
            long h = mix(seed, (long) Math.floor(deck.x() * 17.0), (long) Math.floor(deck.z() * 13.0) * 31L + deck.level());
            double ang = ((h >>> 11) & 0xFFFFFF) * (Math.PI * 2.0 / 16777216.0);
            double rr = deck.radius() * (0.48 + 0.30 * hash01(h, d, 3, 0));
            int tx = (int) Math.floor(deck.x() + Math.cos(ang) * rr);
            int tz = (int) Math.floor(deck.z() + Math.sin(ang) * rr);
            int lx = tx - minX;
            int lz = tz - minZ;
            if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
                continue;
            }
            OasisField.ColumnPlan plan = plans[lx][lz];
            if (plan == null) {
                continue;
            }
            int footY = deck.topBlock() + 1;
            BlockState below = getBlock(chunk, sections, lx, deck.topBlock(), lz);
            if (!(below.is(Blocks.SMOOTH_SANDSTONE) || below.is(Blocks.SANDSTONE) || below.is(Blocks.MOSS_BLOCK))
                || !getBlock(chunk, sections, lx, footY, lz).isAir()) {
                continue;
            }
            placePalm(chunk, sections, h, tx, footY, tz, 4 + (int) (hash01(h, 7, 1, 0) * 3.0));
        }
    }

    private static boolean hasPondNeighbour(OasisField.Site site, int x, int z) {
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (site.pondQ(x + d[0] + 0.5, z + d[1] + 0.5) < 1.0) {
                return true;
            }
        }
        return false;
    }

    private static void tryPondPalm(ChunkAccess chunk, LevelChunkSection[] sections, long seed, OasisField.Site site,
                                    int x, int z, OasisField.ColumnPlan plan, double q) {
        if (plan.path || q < 1.04) {
            return;
        }
        int m = plan.surfaceMaterial;
        if (!(m == OasisField.SAND || m == OasisField.RED_SAND || m == OasisField.MOSS)) {
            return;
        }
        int gx = Math.floorDiv(x, 4);
        int gz = Math.floorDiv(z, 4);
        long h = mix(seed, gx, gz, 0x9A1F27L);
        int ox = (int) Long.remainderUnsigned(h >>> 13, 4L);
        int oz = (int) Long.remainderUnsigned(h >>> 29, 4L);
        if (x != gx * 4 + ox || z != gz * 4 + oz) {
            return;
        }
        if (hash01(h, 5, 2, 0) > 0.50) {
            return;
        }
        int lx = x - chunk.getPos().getMinBlockX();
        int lz = z - chunk.getPos().getMinBlockZ();
        int top = plan.topSolid;
        if (!getBlock(chunk, sections, lx, top + 1, lz).isAir()
            || !getBlock(chunk, sections, lx, top + 2, lz).isAir()
            || !getBlock(chunk, sections, lx, top + 3, lz).isAir()) {
            return;
        }
        int height = 5 + (int) (hash01(h, 9, 4, 0) * 4.0);
        placePalm(chunk, sections, h, x, top + 1, z, height);
    }

    private static void tryPlazaPalm(ChunkAccess chunk, LevelChunkSection[] sections, long seed, OasisField.Site site,
                                     int x, int z, OasisField.ColumnPlan plan, double q) {
        if (plan.path || laneBlocked(plan, x, z)) {
            return;
        }
        int gx = Math.floorDiv(x, 8);
        int gz = Math.floorDiv(z, 8);
        long h = mix(seed, gx, gz, 0x7C3B51L);
        int ox = (int) Long.remainderUnsigned(h >>> 13, 8L);
        int oz = (int) Long.remainderUnsigned(h >>> 29, 8L);
        if (x != gx * 8 + ox || z != gz * 8 + oz) {
            return;
        }
        if (hash01(h, 5, 2, 0) > 0.26 || q < 1.25) {
            return;
        }
        int lx = x - chunk.getPos().getMinBlockX();
        int lz = z - chunk.getPos().getMinBlockZ();
        int top = plan.topSolid;
        if (!getBlock(chunk, sections, lx, top + 1, lz).isAir()
            || !getBlock(chunk, sections, lx, top + 2, lz).isAir()
            || !getBlock(chunk, sections, lx, top + 3, lz).isAir()) {
            return;
        }
        int height = 5 + (int) (hash01(h, 9, 4, 0) * 4.0);
        placePalm(chunk, sections, h, x, top + 1, z, height);
    }

    private static boolean laneBlocked(OasisField.ColumnPlan plan, int x, int z) {
        // Keep entry track and structural footprint columns clear of yard vegetation.
        return plan.spanLow.length > 0 && plan.spanLow[0] <= plan.topSolid + 2;
    }

    private static void tryWetBush(ChunkAccess chunk, LevelChunkSection[] sections, long seed, OasisField.Site site,
                                   int x, int z, OasisField.ColumnPlan plan, double q) {
        int m = plan.surfaceMaterial;
        if (!(m == OasisField.SAND || m == OasisField.RED_SAND || m == OasisField.MOSS)) {
            return;
        }
        if (q < 1.08) {
            return;
        }
        int gx = Math.floorDiv(x, 4);
        int gz = Math.floorDiv(z, 4);
        long h = mix(seed, gx, gz, 0x51C0A7L);
        int ox = (int) Long.remainderUnsigned(h >>> 13, 4L);
        int oz = (int) Long.remainderUnsigned(h >>> 29, 4L);
        if (x != gx * 4 + ox || z != gz * 4 + oz) {
            return;
        }
        if (hash01(h, 5, 2, 0) > 0.42) {
            return;
        }
        int lx = x - chunk.getPos().getMinBlockX();
        int lz = z - chunk.getPos().getMinBlockZ();
        int top = plan.topSolid;
        if (!getBlock(chunk, sections, lx, top + 1, lz).isAir()
            || !getBlock(chunk, sections, lx, top + 2, lz).isAir()) {
            return;
        }
        double radius = 1.15 + hash01(h, 11, 3, 0) * 0.95;
        placeBush(chunk, sections, h, x, top + 1, z, radius);
    }

    private static void tryPlazaBush(ChunkAccess chunk, LevelChunkSection[] sections, long seed, OasisField.Site site,
                                     int x, int z, OasisField.ColumnPlan plan, double q) {
        int m = plan.surfaceMaterial;
        if (!(m == OasisField.SAND || m == OasisField.RED_SAND || m == OasisField.MOSS)) {
            return;
        }
        if (q < 1.35 || laneBlocked(plan, x, z)) {
            return;
        }
        int gx = Math.floorDiv(x, 6);
        int gz = Math.floorDiv(z, 6);
        long h = mix(seed, gx, gz, 0x2DD4A9L);
        int ox = (int) Long.remainderUnsigned(h >>> 13, 6L);
        int oz = (int) Long.remainderUnsigned(h >>> 29, 6L);
        if (x != gx * 6 + ox || z != gz * 6 + oz) {
            return;
        }
        if (hash01(h, 5, 2, 0) > 0.22) {
            return;
        }
        int lx = x - chunk.getPos().getMinBlockX();
        int lz = z - chunk.getPos().getMinBlockZ();
        int top = plan.topSolid;
        if (!getBlock(chunk, sections, lx, top + 1, lz).isAir()
            || !getBlock(chunk, sections, lx, top + 2, lz).isAir()) {
            return;
        }
        double radius = 1.0 + hash01(h, 11, 3, 0) * 0.85;
        placeBush(chunk, sections, h, x, top + 1, z, radius);
    }

    private static void placeBush(ChunkAccess chunk, LevelChunkSection[] sections, long seed, int baseX, int baseY,
                                  int baseZ, double radius) {
        BlockState leaf = hash01(seed, 7, 3, 0) < 0.55 ? FLOWERING_AZALEA_LEAF : AZALEA_LEAF;
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int r = (int) Math.ceil(radius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > radius) {
                    continue;
                }
                int lx = baseX + dx - minX;
                int lz = baseZ + dz - minZ;
                if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
                    continue;
                }
                placeBushBlock(chunk, sections, lx, baseY, lz, leaf);
                if (d <= radius - 0.45) {
                    placeBushBlock(chunk, sections, lx, baseY + 1, lz, leaf);
                }
                if (radius > 1.55 && d <= radius - 0.95) {
                    placeBushBlock(chunk, sections, lx, baseY + 2, lz, leaf);
                }
            }
        }
    }

    private static void placeBushBlock(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz,
                                       BlockState leaf) {
        if (y < OasisField.MIN_Y || y > OasisField.MAX_Y) {
            return;
        }
        if (getBlock(chunk, sections, lx, y, lz).isAir()) {
            setBlock(chunk, sections, lx, y, lz, leaf);
        }
    }

    private static void placePalm(ChunkAccess chunk, LevelChunkSection[] sections, long seed, int baseX, int baseY,
                                  int baseZ, int height) {
        double leanAngle = hash01(seed, baseX, baseZ, 91) * Math.PI * 2.0;
        double lean = 0.9 + hash01(seed, baseX, baseZ, 93) * 1.2;
        List<int[]> trunk = new ArrayList<>(height);
        for (int i = 0; i < height; i++) {
            double t = i / (double) Math.max(1, height - 1);
            double off = lean * t * t;
            int ox = (int) Math.round(Math.cos(leanAngle) * off);
            int oz = (int) Math.round(Math.sin(leanAngle) * off);
            int x = baseX + ox;
            int z = baseZ + oz;
            int lx = x - chunk.getPos().getMinBlockX();
            int lz = z - chunk.getPos().getMinBlockZ();
            if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
                return;
            }
            if (!getBlock(chunk, sections, lx, baseY + i, lz).isAir()) {
                return;
            }
            trunk.add(new int[]{lx, baseY + i, lz});
        }
        for (int[] p : trunk) {
            setBlock(chunk, sections, p[0], p[1], p[2], PALM_TRUNK);
        }
        int[] topPos = trunk.get(trunk.size() - 1);
        int topLx = topPos[0];
        int topY = topPos[1];
        int topLz = topPos[2];
        placeLeaf(chunk, sections, topLx, topY + 1, topLz);
        placeLeaf(chunk, sections, topLx + 1, topY + 1, topLz);
        placeLeaf(chunk, sections, topLx - 1, topY + 1, topLz);
        placeLeaf(chunk, sections, topLx, topY + 1, topLz + 1);
        placeLeaf(chunk, sections, topLx, topY + 1, topLz - 1);
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4.0;
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            int length = (i % 2 == 0) ? 4 : 3;
            for (int step = 1; step <= length; step++) {
                int ox = (int) Math.round(dirX * step);
                int oz = (int) Math.round(dirZ * step);
                int dy = step <= 2 ? 1 : (step == 3 ? 0 : -1);
                placeLeaf(chunk, sections, topLx + ox, topY + dy, topLz + oz);
                if (step == 2 || step == 3) {
                    for (int side = -1; side <= 1; side += 2) {
                        int sx = (int) Math.round(dirX * step + (-dirZ) * 0.75 * side);
                        int sz = (int) Math.round(dirZ * step + dirX * 0.75 * side);
                        placeLeaf(chunk, sections, topLx + sx, topY + dy, topLz + sz);
                    }
                }
            }
            if (length == 3) {
                placeLeaf(chunk, sections, topLx + (int) Math.round(dirX * 4.0), topY - 1,
                    topLz + (int) Math.round(dirZ * 4.0));
            }
        }
    }

    private static void placeLeaf(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16 || y < OasisField.MIN_Y || y > OasisField.MAX_Y) {
            return;
        }
        if (getBlock(chunk, sections, lx, y, lz).isAir()) {
            setBlock(chunk, sections, lx, y, lz, PALM_LEAF);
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
        LevelChunkSection section = sections[chunk.getSectionIndex(y)];
        section.setBlockState(localX, SectionPos.sectionRelative(y), localZ, state, false);
    }

    private static double hash01(long seed, int x, int z, int salt) {
        return hash01(seed, x, 0, z, salt);
    }

    private static double hash01(long seed, int x, int y, int z, int salt) {
        long h = seed ^ salt * 0x9E3779B97F4A7C15L;
        h ^= x * 0xBF58476D1CE4E5B9L;
        h ^= Long.rotateLeft(y * 0x94D049BB133111EBL, 27);
        h ^= Long.rotateLeft(z * 0xD6E8FEB86659FD93L, 41);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    private static long mix(long seed, long a, long b) {
        return mix(seed, a, b, 0L);
    }

    private static long mix(long seed, long a, long b, long c) {
        long h = seed ^ 0x9E3779B97F4A7C15L;
        h ^= a * 0xBF58476D1CE4E5B9L;
        h ^= Long.rotateLeft(b * 0x94D049BB133111EBL, 27);
        h ^= Long.rotateLeft(c * 0xD6E8FEB86659FD93L, 41);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return h;
    }

    // ---------------------------------------------------------------------------------------------
    // Base column for noise-based decoration and heightmaps
    // ---------------------------------------------------------------------------------------------

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        long seed = randomState.seed();
        OasisField field = this.fieldFor(seed);
        OasisField.Site site = field.activeSite(x, z);
        if (site == null) {
            return ArchDesertChunkGenerator.buildBaseColumn(x, z, heightAccessor, randomState, this.borderGrid,
                baseStyle());
        }
        OasisField.ColumnPlan plan = field.planColumn(site, x, z);
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        int fromY = Math.max(minY, OasisField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), OasisField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == OasisField.AIR) {
                for (int s = 0; s < plan.spanLow.length; s++) {
                    if (y >= plan.spanLow[s] && y <= plan.spanHigh[s]) {
                        material = field.structureMaterial(site, x, y, z, plan.spanLow[s], plan.spanHigh[s],
                            plan.spanKind[s]);
                        break;
                    }
                }
            }
            if (material == OasisField.AIR) {
                continue;
            }
            if (material == OasisField.WATER) {
                column.setFluid(y, blockState(OasisField.WATER));
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return OasisField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return OasisField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return ArchDesertField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 78;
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
        addFact.accept("Sonaria generator", "oasis (terraced sandstone framework, bridges, pond, waterfall)");
    }
}
