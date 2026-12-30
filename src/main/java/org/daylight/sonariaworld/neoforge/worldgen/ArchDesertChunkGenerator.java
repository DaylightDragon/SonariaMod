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
import org.daylight.sonariaworld.common.worldgen.BiomeBorderField;
import org.daylight.sonariaworld.common.worldgen.LayeredPlateauField;
import org.daylight.sonariaworld.common.worldgen.OasisField;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the "Arch Desert" test world.
 *
 * <p>Terrain, arches, oases and strata are evaluated analytically from {@link ArchDesertField}, so chunk borders
 * are seamless without any cross-chunk communication. No noise carvers or surface rules are involved, which is
 * what keeps the landscape free of tiny accidental holes.
 */
public final class ArchDesertChunkGenerator extends ChunkGenerator {
    public static final MapCodec<ArchDesertChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(ArchDesertChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState ARCH_STATE_FALLBACK = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();
    /** Lowland corridor kept free of large biome-specific formations along combined-world biome borders. */
    static final double BORDER_FORMATION_CLEARANCE = 12.0;
    private final int borderGrid;
    private final ArchDesertField.Style style;

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[ArchDesertField.MATERIAL_COUNT];
        states[ArchDesertField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[ArchDesertField.STONE] = Blocks.STONE.defaultBlockState();
        states[ArchDesertField.RED_SAND] = Blocks.RED_SAND.defaultBlockState();
        states[ArchDesertField.SAND] = Blocks.SAND.defaultBlockState();
        states[ArchDesertField.SANDSTONE] = Blocks.SANDSTONE.defaultBlockState();
        states[ArchDesertField.RED_SANDSTONE] = Blocks.RED_SANDSTONE.defaultBlockState();
        states[ArchDesertField.SMOOTH_SANDSTONE] = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
        states[ArchDesertField.CUT_SANDSTONE] = Blocks.CUT_SANDSTONE.defaultBlockState();
        states[ArchDesertField.SMOOTH_RED_SANDSTONE] = Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState();
        states[ArchDesertField.CUT_RED_SANDSTONE] = Blocks.CUT_RED_SANDSTONE.defaultBlockState();
        states[ArchDesertField.WATER] = Blocks.WATER.defaultBlockState();
        states[ArchDesertField.CLAY] = Blocks.CLAY.defaultBlockState();
        return states;
    }

    /** Shared material-id to block-state mapping for the Sonaria desert biome variants. */
    static BlockState blockState(int material) {
        return STATES[material];
    }

    public ArchDesertChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0, ArchDesertField.Style.MIXED);
    }

    ArchDesertChunkGenerator(BiomeSource biomeSource, int borderGrid) {
        this(biomeSource, borderGrid, ArchDesertField.Style.MIXED);
    }

    ArchDesertChunkGenerator(BiomeSource biomeSource, int borderGrid, ArchDesertField.Style style) {
        super(biomeSource);
        this.borderGrid = borderGrid;
        this.style = style == null ? ArchDesertField.Style.MIXED : style;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * No vanilla structures in the isolated test world: structures would be placed with vanilla height rules on top
     * of the analytic arches. Custom landmarks can be added later explicitly.
     */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets, RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(randomState, legacyLevelSeed, this.getOrigin(randomState), this.biomeSource, Stream.empty());
    }

    /** Picks a calm spawn origin (no arch in the 3x3 neighbourhood and no oasis in the spawn chunk area). */
    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        ArchDesertField field = new ArchDesertField(randomState.seed(), this.borderGrid, this.style);
        for (int ring = 0; ring <= 4; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    if (!isArchFree(field, cx, cz)) {
                        continue;
                    }
                    boolean neighboursFree = true;
                    for (int ox = -1; ox <= 1 && neighboursFree; ox++) {
                        for (int oz = -1; oz <= 1; oz++) {
                            if ((ox != 0 || oz != 0) && !isArchFree(field, cx + ox, cz + oz)) {
                                neighboursFree = false;
                                break;
                            }
                        }
                    }
                    if (!neighboursFree) {
                        continue;
                    }
                    int centerX = cx * ArchDesertField.ARCH_CELL + ArchDesertField.ARCH_CELL / 2;
                    int centerZ = cz * ArchDesertField.ARCH_CELL + ArchDesertField.ARCH_CELL / 2;
                    if (!field.oasesNear(centerX - 40, centerZ - 40, centerX + 40, centerZ + 40).isEmpty()) {
                        continue;
                    }
                    if (this.style == ArchDesertField.Style.MIXED
                        && OasisField.sharedField(randomState.seed(), this.borderGrid)
                            .intersectsBox(centerX - 110, centerZ - 110, centerX + 110, centerZ + 110)) {
                        continue;
                    }
                    return new ChunkPos(SectionPos.blockToSectionCoord(centerX), SectionPos.blockToSectionCoord(centerZ));
                }
            }
        }
        return ChunkPos.ZERO;
    }

    private static boolean isArchFree(ArchDesertField field, long cellX, long cellZ) {
        return field.formationAt(cellX, cellZ) == null;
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
            Util.backgroundExecutor().forName("sonariaArchDesert"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.style);
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed, ArchDesertField.Style style) {
        return buildChunk(chunk, seed, this.borderGrid, style);
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, 0, ArchDesertField.Style.MIXED);
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid) {
        return buildChunk(chunk, seed, borderGrid, ArchDesertField.Style.MIXED);
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, ArchDesertField.Style style) {
        if (style == ArchDesertField.Style.MIXED) {
            ChunkPos pos = chunk.getPos();
            if (OasisField.sharedField(seed, borderGrid).intersectsBox(pos.getMinBlockX(), pos.getMinBlockZ(),
                pos.getMaxBlockX(), pos.getMaxBlockZ())) {
                return OasisChunkGenerator.buildStandaloneOasis(chunk, seed, borderGrid, style);
            }
        }
        return buildBaseChunk(chunk, seed, borderGrid, style);
    }

    /** Pure desert base terrain + minor mixed-desert features; never includes Oasis landmarks. */
    static ChunkAccess buildBaseChunk(ChunkAccess chunk, long seed, int borderGrid, ArchDesertField.Style style) {
        ArchDesertField field = new ArchDesertField(seed, borderGrid, style);
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;

        List<ArchDesertField.Oasis> oases = field.oasesNear(minX - 4, minZ - 4, maxX + 4, maxZ + 4);
        filterBorderOases(oases, borderGrid);
        List<ArchDesertField.Formation> formations = field.formationsNear(minX, minZ, maxX, maxZ);
        filterBorderFormations(formations, minX, minZ, borderGrid);

        ArchDesertField.ColumnPlan[][] plans = new ArchDesertField.ColumnPlan[16][16];
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();

        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            // 1. Solid terrain, strata and oasis water.
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    ArchDesertField.ColumnPlan plan = field.planColumn(x, z, oases);
                    plans[lx][lz] = plan;
                    int top = plan.topSolid();
                    int waterLevel = plan.waterLevel();
                    int fillTo = Math.max(top, waterLevel == Integer.MIN_VALUE ? top : waterLevel);
                    for (int y = ArchDesertField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == ArchDesertField.AIR) {
                            continue;
                        }
                        setBlock(chunk, sections, lx, y, lz, STATES[material], ARCH_STATE_FALLBACK);
                        if (material == ArchDesertField.WATER) {
                            chunk.markPosForPostProcessing(postPos.set(x, y, z));
                        }
                    }
                }
            }

            // 2. Smooth plain-sandstone aprons spreading formation bases into the surrounding terrain.
            for (int a = 0; a < formations.size(); a++) {
                ArchDesertField.Formation formation = formations.get(a);
                int fromX = Math.max(minX, (int) Math.floor(formation.minX));
                int toX = Math.min(maxX, (int) Math.ceil(formation.maxX));
                int fromZ = Math.max(minZ, (int) Math.floor(formation.minZ));
                int toZ = Math.min(maxZ, (int) Math.ceil(formation.maxZ));
                for (int x = fromX; x <= toX; x++) {
                    int lx = x - minX;
                    for (int z = fromZ; z <= toZ; z++) {
                        int lz = z - minZ;
                        ArchDesertField.ColumnPlan plan = plans[lx][lz];
                        int surface = plan.topSolid();
                        if (plan.waterLevel() != Integer.MIN_VALUE && plan.waterLevel() > surface) {
                            continue;
                        }
                        int extra = (int) Math.floor(formation.apronThickness(x + 0.5, z + 0.5));
                        if (extra <= 0) {
                            continue;
                        }
                        int maxY = Math.min(ArchDesertField.MAX_Y, surface + extra);
                        for (int y = surface + 1; y <= maxY; y++) {
                            int apronMaterial = y == maxY ? plan.sandMaterial() : field.sandstoneMaterial(x, y, z);
                            setBlock(chunk, sections, lx, y, lz, STATES[apronMaterial], ARCH_STATE_FALLBACK);
                        }
                    }
                }
            }

            // 3. Formation rock is filled only above the terrain surface (the terrain already fills everything below).
            for (int a = 0; a < formations.size(); a++) {
                ArchDesertField.Formation formation = formations.get(a);
                int fromX = Math.max(minX, (int) Math.floor(formation.minX));
                int toX = Math.min(maxX, (int) Math.ceil(formation.maxX));
                int fromZ = Math.max(minZ, (int) Math.floor(formation.minZ));
                int toZ = Math.min(maxZ, (int) Math.ceil(formation.maxZ));
                int fromY = Math.max(ArchDesertField.MIN_Y, (int) Math.floor(formation.minY));
                int toY = Math.min(ArchDesertField.MAX_Y, (int) Math.ceil(formation.maxY));
                for (int x = fromX; x <= toX; x++) {
                    int lx = x - minX;
                    for (int z = fromZ; z <= toZ; z++) {
                        int lz = z - minZ;
                        ArchDesertField.ColumnPlan plan = plans[lx][lz];
                        int surface = plan.topSolid();
                        if (plan.waterLevel() != Integer.MIN_VALUE && plan.waterLevel() > surface) {
                            surface = plan.waterLevel();
                        }
                        int startY = Math.max(fromY, surface + 1);
                        for (int y = startY; y <= toY; y++) {
                            if (formation.contains(x + 0.5, y + 0.5, z + 0.5)) {
                                setBlock(chunk, sections, lx, y, lz, STATES[field.formationMaterial(formation, x, y, z)], ARCH_STATE_FALLBACK);
                            }
                        }
                    }
                }
            }

            // 4. Occasional low oasis rock arches bridging the water between two banks.
            List<ArchDesertField.OasisArch> arches = archesNear(oases, minX, minZ, maxX, maxZ);
            applyOasisArches(chunk, sections, arches, minX, minZ, maxX, maxZ, null);
            placeFormationLights(chunk, sections, formations, minX, minZ, seed);
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        return chunk;
    }

    /**
     * Places oasis arches into open blocks only (air/water); terrain and any existing rock stay untouched. In the
     * layered lowland wrapper {@code layeredPlans} is non-null and arch blocks are restricted to open-lowland columns.
     */
    static void applyOasisArches(ChunkAccess chunk, LevelChunkSection[] sections,
                                 List<ArchDesertField.OasisArch> arches, int minX, int minZ, int maxX, int maxZ,
                                 LayeredPlateauField.ColumnPlan[][] layeredPlans) {
        for (int a = 0; a < arches.size(); a++) {
            ArchDesertField.OasisArch arch = arches.get(a);
            int fromX = Math.max(minX, (int) Math.floor(arch.minX));
            int toX = Math.min(maxX, (int) Math.ceil(arch.maxX));
            int fromZ = Math.max(minZ, (int) Math.floor(arch.minZ));
            int toZ = Math.min(maxZ, (int) Math.ceil(arch.maxZ));
            int fromY = Math.max(ArchDesertField.MIN_Y, (int) Math.floor(arch.minY));
            int toY = Math.min(ArchDesertField.MAX_Y, (int) Math.ceil(arch.maxY));
            for (int x = fromX; x <= toX; x++) {
                int lx = x - minX;
                for (int z = fromZ; z <= toZ; z++) {
                    int lz = z - minZ;
                    if (layeredPlans != null && layeredPlans[lx][lz].archPlan() == null) {
                        continue;
                    }
                    for (int y = fromY; y <= toY; y++) {
                        if (chunk.isOutsideBuildHeight(y) || !arch.contains(x + 0.5, y + 0.5, z + 0.5)) {
                            continue;
                        }
                        LevelChunkSection section = sections[chunk.getSectionIndex(y)];
                        BlockState existing = section.getBlockState(lx, SectionPos.sectionRelative(y), lz);
                        if (!existing.isAir() && !existing.is(Blocks.WATER)) {
                            continue;
                        }
                        setBlock(chunk, sections, lx, y, lz, STATES[arch.material(x, y, z)], ARCH_STATE_FALLBACK);
                    }
                }
            }
        }
    }

    /**
     * Embeds sparse glowstone in dark sandstone formation ceilings/overhang undersides (under-cup caves and
     * overhanging shelves) so those spaces are not pitch-black. Only air under a solid rock roof is considered and
     * the light replaces a rock block set back from thin exposed surfaces.
     */
    private static void placeFormationLights(ChunkAccess chunk, LevelChunkSection[] sections,
                                             List<ArchDesertField.Formation> formations, int minX, int minZ, long seed) {
        if (formations.isEmpty()) {
            return;
        }
        for (int fi = 0; fi < formations.size(); fi++) {
            ArchDesertField.Formation f = formations.get(fi);
            int fromX = Math.max(minX, (int) Math.floor(f.minX));
            int toX = Math.min(minX + 15, (int) Math.ceil(f.maxX));
            int fromZ = Math.max(minZ, (int) Math.floor(f.minZ));
            int toZ = Math.min(minZ + 15, (int) Math.ceil(f.maxZ));
            int fromY = Math.max(ArchDesertField.MIN_Y, (int) Math.floor(f.minY));
            int toY = Math.min(ArchDesertField.MAX_Y - 2, (int) Math.ceil(f.maxY));
            for (int x = fromX; x <= toX; x++) {
                int lx = x - minX;
                for (int z = fromZ; z <= toZ; z++) {
                    int lz = z - minZ;
                    for (int y = fromY; y <= toY; y++) {
                        BlockState here = getBlock(chunk, sections, lx, y, lz);
                        if (!here.isAir()) {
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
                        if (lightRoll(seed ^ 0x6A0F57A9L, x, y, z) < 0.015) {
                            setBlock(chunk, sections, lx, y + 1, lz, GLOWSTONE, ARCH_STATE_FALLBACK);
                        }
                    }
                }
            }
        }
    }

    private static BlockState getBlock(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return Blocks.AIR.defaultBlockState();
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

    private static List<ArchDesertField.OasisArch> archesNear(List<ArchDesertField.Oasis> oases,
                                                               int minX, int minZ, int maxX, int maxZ) {
        List<ArchDesertField.OasisArch> out = new ArrayList<>();
        for (int i = 0; i < oases.size(); i++) {
            ArchDesertField.OasisArch arch = oases.get(i).arch;
            if (arch != null && arch.intersects(minX, minZ, maxX, maxZ)) {
                out.add(arch);
            }
        }
        return out;
    }

    private static void filterBorderOases(List<ArchDesertField.Oasis> oases, int borderGrid) {
        if (borderGrid <= 0) {
            return;
        }
        oases.removeIf(o -> o.nearBorder(borderGrid, ArchDesertField.OASIS_BORDER_CLEARANCE));
    }

    /** Drops formations that would be sliced by a combined-world biome border (keeps standalone worlds intact). */
    static void filterBorderFormations(List<ArchDesertField.Formation> formations, int blockX, int blockZ,
                                       int borderGrid) {
        if (borderGrid <= 0) {
            return;
        }
        formations.removeIf(f -> BiomeBorderField.boxIntersectsBorderZone(f.minX, f.minZ, f.maxX, f.maxZ,
            borderGrid, BORDER_FORMATION_CLEARANCE));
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
        return buildBaseColumn(x, z, heightAccessor, randomState, this.borderGrid, this.style);
    }

    NoiseColumn buildBaseColumnStyled(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState,
                                      ArchDesertField.Style style) {
        return buildBaseColumn(x, z, heightAccessor, randomState, this.borderGrid, style);
    }

    static NoiseColumn buildBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState,
                                       int borderGrid, ArchDesertField.Style style) {
        int minY = heightAccessor.getMinY();
        NoiseColumn column = new NoiseColumn(minY, heightAccessor.getHeight());
        ArchDesertField field = new ArchDesertField(randomState.seed(), borderGrid, style);
        List<ArchDesertField.Oasis> oases = field.oasesNear(x, z, x, z);
        filterBorderOases(oases, borderGrid);
        List<ArchDesertField.Formation> formations = field.formationsNear(x, z, x, z);
        filterBorderFormations(formations, x, z, borderGrid);
        List<ArchDesertField.OasisArch> arches = archesNear(oases, x, z, x, z);
        ArchDesertField.ColumnPlan plan = field.planColumn(x, z, oases);
        int surface = plan.topSolid();
        boolean waterColumn = plan.waterLevel() != Integer.MIN_VALUE && plan.waterLevel() > surface;
        int maxApron = 0;
        if (!waterColumn) {
            for (int i = 0; i < formations.size(); i++) {
                int extra = (int) Math.floor(formations.get(i).apronThickness(x + 0.5, z + 0.5));
                if (extra > maxApron) {
                    maxApron = extra;
                }
            }
        }
        int fromY = Math.max(minY, ArchDesertField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), ArchDesertField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == ArchDesertField.AIR) {
                for (int i = 0; i < formations.size(); i++) {
                    if (formations.get(i).contains(x + 0.5, y + 0.5, z + 0.5)) {
                        material = field.formationMaterial(formations.get(i), x, y, z);
                        break;
                    }
                }
                if (material == ArchDesertField.AIR && y <= surface + maxApron) {
                    material = y == surface + maxApron ? plan.sandMaterial() : field.sandstoneMaterial(x, y, z);
                }
            }
            if (material == ArchDesertField.AIR || material == ArchDesertField.WATER) {
                for (int i = 0; i < arches.size(); i++) {
                    if (arches.get(i).contains(x + 0.5, y + 0.5, z + 0.5)) {
                        material = arches.get(i).material(x, y, z);
                        break;
                    }
                }
            }
            if (material == ArchDesertField.AIR) {
                continue;
            }
            if (material == ArchDesertField.WATER) {
                column.setFluid(y, STATES[ArchDesertField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return ArchDesertField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return ArchDesertField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return ArchDesertField.GEN_DEPTH;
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
    public void addDebugScreenInfo(BiConsumer<String, String> addFact, RandomState randomState, BlockPos feetPos, SamplerContext samplerContext) {
        addFact.accept("Sonaria generator", "arch_desert (sculpted cup formations + aprons + hills + knobs + oases)");
    }
}
