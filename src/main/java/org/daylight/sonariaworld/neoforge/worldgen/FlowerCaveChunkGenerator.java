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
import org.daylight.sonariaworld.common.worldgen.FlowerCaveField;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the Flower Cave biome: merged mossy dome complexes with carved cavern chambers,
 * flat second floor plates, spiral stairs, ponds/waterfalls, shallow reef lagoons, giant vanilla-block flowers,
 * palm-like plants, purple crystal spires and giant mushrooms.
 */
public final class FlowerCaveChunkGenerator extends ChunkGenerator {
    public static final MapCodec<FlowerCaveChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(FlowerCaveChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();
    private static final BlockState HANGING_ROOTS = Blocks.HANGING_ROOTS.defaultBlockState();
    private static final BlockState SHROOMLIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState OCHRE_LIGHT = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
    private static final BlockState PEARL_LIGHT = Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
    private static final BlockState GLOWSTONE = Blocks.GLOWSTONE.defaultBlockState();
    private static final BlockState STEM_LOG = Blocks.MANGROVE_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState PALM_LOG = Blocks.DARK_OAK_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState[] LEAVES = {
        Blocks.AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1)
            .setValue(LeavesBlock.PERSISTENT, true),
        Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1)
            .setValue(LeavesBlock.PERSISTENT, true),
        Blocks.MOSS_BLOCK.defaultBlockState()
    };
    private static final BlockState[] SMALL_PLANTS = {
        Blocks.SHORT_GRASS.defaultBlockState(),
        Blocks.FERN.defaultBlockState(),
        Blocks.DANDELION.defaultBlockState(),
        Blocks.POPPY.defaultBlockState(),
        Blocks.BLUE_ORCHID.defaultBlockState(),
        Blocks.ALLIUM.defaultBlockState(),
        Blocks.AZURE_BLUET.defaultBlockState(),
        Blocks.CORNFLOWER.defaultBlockState()
    };
    private static final BlockState[] PETAL_BASE = {
        leafState(Blocks.CHERRY_LEAVES),
        leafState(Blocks.PALE_OAK_LEAVES),
        leafState(Blocks.FLOWERING_AZALEA_LEAVES),
        Blocks.AMETHYST_BLOCK.defaultBlockState(),
        Blocks.RED_MUSHROOM_BLOCK.defaultBlockState(),
        Blocks.HONEYCOMB_BLOCK.defaultBlockState(),
        Blocks.HAY_BLOCK.defaultBlockState(),
        Blocks.WARPED_WART_BLOCK.defaultBlockState()
    };
    private static final BlockState[] PETAL_ACCENT = {
        leafState(Blocks.FLOWERING_AZALEA_LEAVES),
        Blocks.CALCITE.defaultBlockState(),
        leafState(Blocks.CHERRY_LEAVES),
        Blocks.BUDDING_AMETHYST.defaultBlockState(),
        Blocks.NETHER_WART_BLOCK.defaultBlockState(),
        Blocks.PUMPKIN.defaultBlockState(),
        Blocks.SPONGE.defaultBlockState(),
        Blocks.SCULK.defaultBlockState()
    };
    private static final BlockState[] PETAL_PALE = {
        leafState(Blocks.PALE_OAK_LEAVES),
        leafState(Blocks.CHERRY_LEAVES),
        leafState(Blocks.PALE_OAK_LEAVES),
        PEARL_LIGHT,
        Blocks.CALCITE.defaultBlockState(),
        OCHRE_LIGHT,
        OCHRE_LIGHT,
        Blocks.CALCITE.defaultBlockState()
    };
    private static final BlockState[] GLOW_CENTERS = {
        PEARL_LIGHT, SHROOMLIGHT, PEARL_LIGHT, SHROOMLIGHT, OCHRE_LIGHT, OCHRE_LIGHT, GLOWSTONE, SHROOMLIGHT
    };

    private static BlockState leafState(net.minecraft.world.level.block.Block block) {
        return block.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1)
            .setValue(LeavesBlock.PERSISTENT, true);
    }

    private final int borderGrid;
    private final ConcurrentHashMap<Long, FlowerCaveField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[FlowerCaveField.MATERIAL_COUNT];
        states[FlowerCaveField.AIR] = null;
        states[FlowerCaveField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[FlowerCaveField.STONE] = Blocks.STONE.defaultBlockState();
        states[FlowerCaveField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[FlowerCaveField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[FlowerCaveField.ANDESITE] = Blocks.ANDESITE.defaultBlockState();
        states[FlowerCaveField.GRANITE] = Blocks.GRANITE.defaultBlockState();
        states[FlowerCaveField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[FlowerCaveField.COBBLE] = Blocks.COBBLESTONE.defaultBlockState();
        states[FlowerCaveField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[FlowerCaveField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[FlowerCaveField.SAND] = Blocks.SAND.defaultBlockState();
        states[FlowerCaveField.MUD] = Blocks.MUD.defaultBlockState();
        states[FlowerCaveField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[FlowerCaveField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[FlowerCaveField.ROOTED_DIRT] = Blocks.ROOTED_DIRT.defaultBlockState();
        states[FlowerCaveField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[FlowerCaveField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[FlowerCaveField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[FlowerCaveField.WATER] = Blocks.WATER.defaultBlockState();
        states[FlowerCaveField.COBBLED_DEEPSLATE] = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        states[FlowerCaveField.STONE_SLAB] = Blocks.STONE_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        states[FlowerCaveField.MOSSY_COBBLESTONE_SLAB] = Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        states[FlowerCaveField.TUFF_SLAB] = Blocks.TUFF_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        states[FlowerCaveField.COBBLED_DEEPSLATE_SLAB] = Blocks.COBBLED_DEEPSLATE_SLAB.defaultBlockState()
            .setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        states[FlowerCaveField.CALCITE] = Blocks.CALCITE.defaultBlockState();
        states[FlowerCaveField.DRIPSTONE] = Blocks.DRIPSTONE_BLOCK.defaultBlockState();
        return states;
    }

    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public FlowerCaveChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0);
    }

    FlowerCaveChunkGenerator(BiomeSource biomeSource, int borderGrid) {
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
        FlowerCaveField field = this.field(randomState.seed());
        FlowerCaveField.Complex complex = field.nearestComplex(0, 0, 10);
        if (complex != null) {
            return new ChunkPos((int) Math.floor(complex.centerX) >> 4, (int) Math.floor(complex.centerZ) >> 4);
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
            Util.backgroundExecutor().forName("sonariaFlowerCave"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.field(seed));
    }

    FlowerCaveField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new FlowerCaveField(s, this.borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, FlowerCaveField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        BlockPos.MutableBlockPos postPos = new BlockPos.MutableBlockPos();
        LevelChunkSection[] sections = chunk.getSections();
        FlowerCaveField.ColumnPlan[][] plans = new FlowerCaveField.ColumnPlan[16][16];
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    FlowerCaveField.ColumnPlan plan = field.planColumn(x, z);
                    plans[lx][lz] = plan;
                    int fillTo = Math.min(plan.topSolid(), FlowerCaveField.MAX_Y);
                    for (int y = FlowerCaveField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == FlowerCaveField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                        if (material == FlowerCaveField.WATER) {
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

    private static void decorateChunk(ChunkAccess chunk, LevelChunkSection[] sections,
                                      FlowerCaveField.ColumnPlan[][] plans, FlowerCaveField field,
                                      long seed, int minX, int minZ) {
        // 1. Per-column interior plants and hanging roots / glowing cave lights.
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                FlowerCaveField.ColumnPlan plan = plans[lx][lz];
                if (plan == null) {
                    continue;
                }
                if (plan.interior() && plan.style() == FlowerCaveField.STYLE_INTERIOR) {
                    int fy = plan.groundTop();
                    BlockState floor = getBlock(chunk, sections, lx, fy, lz);
                    if (isPlantableFloor(floor) && getBlock(chunk, sections, lx, fy + 1, lz).isAir()) {
                        double r = roll(seed ^ 0x5A11A7L, x, fy, z);
                        if (r < 0.16) {
                            BlockState plant = SMALL_PLANTS[(int) (roll(seed ^ 0x7711L, x, fy + 1, z)
                                * SMALL_PLANTS.length) % SMALL_PLANTS.length];
                            setBlock(chunk, sections, lx, fy + 1, lz, plant);
                        }
                    }
                }
                int top = Math.min(plan.topSolid(), FlowerCaveField.MAX_Y - 2);
                if (plan.interior() && top > plan.groundTop() + 1) {
                    for (int y = plan.groundTop() + 1; y < top; y++) {
                        if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
                            continue;
                        }
                        BlockState above = getBlock(chunk, sections, lx, y + 1, lz);
                        if (!isRockLike(above)) {
                            continue;
                        }
                        if (!getBlock(chunk, sections, lx, y - 1, lz).isAir()) {
                            continue;
                        }
                        double r = roll(seed ^ 0x48414E47L, x, y, z);
                        if (r < 0.036) {
                            setBlock(chunk, sections, lx, y, lz, HANGING_ROOTS);
                        } else if (r < 0.046 && getBlock(chunk, sections, lx, y - 1, lz).isAir()) {
                            setBlock(chunk, sections, lx, y, lz, SHROOMLIGHT);
                        }
                    }
                }
            }
        }
        // 2. Giant flowers, palm-like plants, crystal spires and mushrooms anchored around complexes.
        int ccx = Math.floorDiv(minX, FlowerCaveField.COMPLEX_CELL);
        int ccz = Math.floorDiv(minZ, FlowerCaveField.COMPLEX_CELL);
        for (int cx = ccx - 1; cx <= ccx + 1; cx++) {
            for (int cz = ccz - 1; cz <= ccz + 1; cz++) {
                FlowerCaveField.Complex complex = field.complexAt(cx, cz);
                if (complex == null) {
                    continue;
                }
                if (complex.reach() + 26.0 < distanceToBox(complex.centerX(), complex.centerZ(), minX, minZ)) {
                    continue;
                }
                for (FlowerCaveField.DecorSite site : field.decorSites(complex)) {
                    int radius = decorRadius(site);
                    if (site.x() + radius < minX || site.x() - radius > minX + 15
                        || site.z() + radius < minZ || site.z() - radius > minZ + 15) {
                        continue;
                    }
                    FlowerCaveField.ColumnPlan plan = field.planColumn(site.x(), site.z());
                    int support = decorSupport(plan, site.placement());
                    if (support == Integer.MIN_VALUE) {
                        continue;
                    }
                    int baseY = support + 1;
                    switch (site.type()) {
                        case FlowerCaveField.DECOR_FLOWER ->
                            placeGiantFlower(chunk, sections, site, baseY, minX, minZ, seed);
                        case FlowerCaveField.DECOR_PALM ->
                            placePalm(chunk, sections, site, baseY, minX, minZ, seed);
                        case FlowerCaveField.DECOR_CRYSTAL ->
                            placeCrystalSpire(chunk, sections, site, baseY, minX, minZ, seed);
                        case FlowerCaveField.DECOR_MUSHROOM ->
                            placeGiantMushroom(chunk, sections, site, baseY, minX, minZ, seed);
                        default -> {
                        }
                    }
                }
            }
        }
    }

    private static double distanceToBox(double x, double z, int minX, int minZ) {
        double nx = Math.max(minX, Math.min(x, minX + 15.0));
        double nz = Math.max(minZ, Math.min(z, minZ + 15.0));
        return Math.hypot(x - nx, z - nz);
    }

    private static int decorRadius(FlowerCaveField.DecorSite site) {
        return switch (site.type()) {
            case FlowerCaveField.DECOR_FLOWER -> site.size() + 8;
            case FlowerCaveField.DECOR_PALM -> site.size() * 2 + 8;
            case FlowerCaveField.DECOR_CRYSTAL -> site.size() + 5;
            case FlowerCaveField.DECOR_MUSHROOM -> site.size() + 7;
            default -> 6;
        };
    }

    private static int decorSupport(FlowerCaveField.ColumnPlan plan, byte placement) {
        int[] lows = plan.spanLow();
        int[] highs = plan.spanHigh();
        byte[] kinds = plan.spanKind();
        if (placement == 0) {
            if (!plan.interior() || plan.style() != FlowerCaveField.STYLE_INTERIOR) {
                return Integer.MIN_VALUE;
            }
            int best = Integer.MIN_VALUE;
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] == FlowerCaveField.SPAN_FLOOR) {
                    best = Math.max(best, highs[i]);
                }
            }
            return best != Integer.MIN_VALUE ? best : plan.groundTop();
        }
        if (placement == 1) {
            int best = Integer.MIN_VALUE;
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] == FlowerCaveField.SPAN_SECOND) {
                    best = Math.max(best, highs[i]);
                }
            }
            return best;
        }
        // Exterior: only open ground or apron, never on top of roof rock/reefs/structures.
        if (plan.interior() || plan.waterLevel() != Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        int apron = Integer.MIN_VALUE;
        for (int i = 0; i < kinds.length; i++) {
            byte k = kinds[i];
            if (k == FlowerCaveField.SPAN_APRON) {
                apron = Math.max(apron, highs[i]);
            } else if (highs[i] > plan.groundTop() + 1) {
                return Integer.MIN_VALUE;
            }
        }
        return apron != Integer.MIN_VALUE ? apron : plan.groundTop();
    }

    // ---------------------------------------------------------------------------------------------
    // Decorative structure builders
    // ---------------------------------------------------------------------------------------------

    private static void placeGiantFlower(ChunkAccess chunk, LevelChunkSection[] sections,
                                         FlowerCaveField.DecorSite site, int baseY, int minX, int minZ, long seed) {
        int x = site.x();
        int z = site.z();
        int size = site.size();
        int height = Math.max(3, size);
        int headY = baseY + height - 1;
        int color = site.colorA() & 7;
        int pale = site.colorB() & 7;
        for (int i = 0; i < height - 1; i++) {
            setDecor(chunk, sections, x, baseY + i, z, STEM_LOG, minX, minZ);
        }
        BlockState glow = GLOW_CENTERS[color];
        setDecor(chunk, sections, x, headY, z, glow, minX, minZ);
        double rot = (site.x() * 0.37 + site.z() * 0.73) % (Math.PI * 2.0);
        int petals = 5 + ((site.size() + color) % 2);
        int length = Math.max(2, Math.min(9, 1 + (size + 1) / 2));
        for (int k = 0; k < petals; k++) {
            double ang = rot + Math.PI * 2.0 * k / petals;
            double cs = Math.cos(ang);
            double sn = Math.sin(ang);
            for (int d = 1; d <= length; d++) {
                int px = x + (int) Math.round(cs * d);
                int pz = z + (int) Math.round(sn * d);
                BlockState main = d >= length ? PETAL_PALE[color] : (d >= length - 1 ? PETAL_ACCENT[color]
                    : PETAL_BASE[color]);
                setDecor(chunk, sections, px, headY, pz, main, minX, minZ);
                if (d == 2 && length >= 4) {
                    int wx = x + (int) Math.round(-sn * 1.15 + cs * 1.5);
                    int wz = z + (int) Math.round(cs * 1.15 + sn * 1.5);
                    setDecor(chunk, sections, wx, headY, wz, PETAL_BASE[color], minX, minZ);
                    int wx2 = x + (int) Math.round(sn * 1.15 + cs * 1.5);
                    int wz2 = z + (int) Math.round(-cs * 1.15 + sn * 1.5);
                    setDecor(chunk, sections, wx2, headY, wz2, PETAL_BASE[color], minX, minZ);
                }
                if (d == 1 || (d == 2 && length >= 4)) {
                    setDecor(chunk, sections, px, headY + 1, pz, d == 1 ? PETAL_PALE[pale] : PETAL_ACCENT[pale],
                        minX, minZ);
                }
            }
        }
    }

    private static void placePalm(ChunkAccess chunk, LevelChunkSection[] sections,
                                  FlowerCaveField.DecorSite site, int baseY, int minX, int minZ, long seed) {
        int x = site.x();
        int z = site.z();
        int height = Math.max(3, site.size());
        double bendAng = ((x * 0.71 + z * 1.37) % (Math.PI * 2.0));
        double bendAmp = height >= 5 ? 0.55 : 0.25;
        int topX = x;
        int topZ = z;
        for (int i = 0; i < height; i++) {
            double t = i / (double) Math.max(1, height - 1);
            int ox = (int) Math.round(Math.cos(bendAng) * bendAmp * t * t);
            int oz = (int) Math.round(Math.sin(bendAng) * bendAmp * t * t);
            topX = x + ox;
            topZ = z + oz;
            setDecor(chunk, sections, topX, baseY + i, topZ, PALM_LOG, minX, minZ);
        }
        int crownY = baseY + height;
        setDecor(chunk, sections, topX, crownY, topZ, LEAVES[2], minX, minZ);
        double rot = (x * 0.43 + z * 0.91) % (Math.PI * 2.0);
        int fronds = 7;
        int length = Math.max(2, Math.min(8, 2 + site.size() / 3));
        for (int k = 0; k < fronds; k++) {
            double ang = rot + Math.PI * 2.0 * k / fronds;
            double cs = Math.cos(ang);
            double sn = Math.sin(ang);
            for (int d = 1; d <= length; d++) {
                int fx = topX + (int) Math.round(cs * d);
                int fz = topZ + (int) Math.round(sn * d);
                int fy = crownY + (d <= 1 ? 1 : 0) - (d >= length - 1 ? 1 : 0);
                BlockState leaf = LEAVES[(k + d + (int) (seed & 1)) % 3];
                setDecor(chunk, sections, fx, fy, fz, leaf, minX, minZ);
                if (d >= 2 && d <= length - 1 && ((k + d) & 1) == 0) {
                    int sx = topX + (int) Math.round(cs * d - sn * 0.9);
                    int sz = topZ + (int) Math.round(sn * d + cs * 0.9);
                    setDecor(chunk, sections, sx, fy, sz, leaf, minX, minZ);
                }
            }
        }
    }

    private static void placeCrystalSpire(ChunkAccess chunk, LevelChunkSection[] sections,
                                          FlowerCaveField.DecorSite site, int baseY, int minX, int minZ, long seed) {
        int x = site.x();
        int z = site.z();
        int height = Math.max(3, site.size() + 1);
        boolean paleVariant = (site.colorA() & 1) == 0;
        BlockState amethyst = Blocks.AMETHYST_BLOCK.defaultBlockState();
        BlockState budding = Blocks.BUDDING_AMETHYST.defaultBlockState();
        BlockState calcite = Blocks.CALCITE.defaultBlockState();
        BlockState cluster = Blocks.AMETHYST_CLUSTER.defaultBlockState();
        BlockState largeBud = Blocks.LARGE_AMETHYST_BUD.defaultBlockState();
        BlockState mediumBud = Blocks.MEDIUM_AMETHYST_BUD.defaultBlockState();
        BlockState smallBud = Blocks.SMALL_AMETHYST_BUD.defaultBlockState();
        for (int i = 0; i < height; i++) {
            BlockState st;
            if (i == height - 1) {
                st = paleVariant ? cluster : largeBud;
            } else if (i >= height - 3) {
                st = paleVariant ? amethyst : budding;
            } else if (i == 0) {
                st = calcite;
            } else {
                st = (i % 3 == 0) ? calcite : amethyst;
            }
            setDecor(chunk, sections, x, baseY + i, z, st, minX, minZ);
        }
        // Natural geode collar around the base.
        if (height >= 4) {
            setDecor(chunk, sections, x + 1, baseY, z, calcite, minX, minZ);
            setDecor(chunk, sections, x - 1, baseY, z, smallBud, minX, minZ);
            setDecor(chunk, sections, x, baseY, z + 1, mediumBud, minX, minZ);
            setDecor(chunk, sections, x, baseY, z - 1, calcite, minX, minZ);
        }
        // Side shards.
        int sideCount = height >= 5 ? 2 : 1;
        for (int k = 0; k < sideCount; k++) {
            double ang = ((x * 0.7 + z * 0.3) + k * 2.3 + 0.9) % (Math.PI * 2.0);
            int ox = (int) Math.round(Math.cos(ang) * 1.55);
            int oz = (int) Math.round(Math.sin(ang) * 1.55);
            int sh = Math.max(2, height - 2 - k);
            for (int i = 0; i < sh; i++) {
                BlockState st = i == sh - 1 ? mediumBud : (i == 0 ? calcite : amethyst);
                setDecor(chunk, sections, x + ox, baseY + i, z + oz, st, minX, minZ);
            }
        }
    }

    private static void placeGiantMushroom(ChunkAccess chunk, LevelChunkSection[] sections,
                                            FlowerCaveField.DecorSite site, int baseY, int minX, int minZ, long seed) {
        int x = site.x();
        int z = site.z();
        int size = Math.max(2, site.size());
        int stemH = Math.max(2, size - 1);
        boolean brown = (site.colorA() % 3) == 2;
        BlockState cap = brown ? Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState()
            : Blocks.RED_MUSHROOM_BLOCK.defaultBlockState();
        BlockState spot = Blocks.CALCITE.defaultBlockState();
        for (int i = 0; i < stemH; i++) {
            setDecor(chunk, sections, x, baseY + i, z, Blocks.MUSHROOM_STEM.defaultBlockState(), minX, minZ);
        }
        int capY = baseY + stemH;
        int radius = Math.min(4, 1 + size / 2);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > radius + 0.25) {
                    continue;
                }
                boolean edge = d > radius - 0.8;
                BlockState st = cap;
                if (!brown && !edge && ((dx * 3 + dz * 5) & 2) == 0) {
                    st = spot;
                }
                setDecor(chunk, sections, x + dx, capY, z + dz, st, minX, minZ);
                if (d <= radius - 0.9) {
                    setDecor(chunk, sections, x + dx, capY + 1, z + dz,
                        (!brown && ((dx + dz) & 1) == 0) ? spot : cap, minX, minZ);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Block helpers
    // ---------------------------------------------------------------------------------------------

    private static void setDecor(ChunkAccess chunk, LevelChunkSection[] sections, int x, int y, int z,
                                 BlockState state, int minX, int minZ) {
        int lx = x - minX;
        int lz = z - minZ;
        if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
            return;
        }
        if (y < FlowerCaveField.MIN_Y + 1 || y > FlowerCaveField.MAX_Y - 1) {
            return;
        }
        if (!getBlock(chunk, sections, lx, y, lz).isAir()) {
            return;
        }
        setBlock(chunk, sections, lx, y, lz, state);
    }

    private static boolean isPlantableFloor(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)
            || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)
            || state.is(Blocks.MUD) || state.is(Blocks.CLAY) || state.is(Blocks.SAND);
    }

    private static boolean isRockLike(BlockState state) {
        if (state.isAir() || state.is(Blocks.WATER) || state.is(Blocks.LAVA)) {
            return false;
        }
        return state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE) || state.is(Blocks.TUFF)
            || state.is(Blocks.ANDESITE) || state.is(Blocks.GRANITE) || state.is(Blocks.COBBLESTONE)
            || state.is(Blocks.MOSSY_COBBLESTONE) || state.is(Blocks.CALCITE) || state.is(Blocks.DRIPSTONE_BLOCK)
            || state.is(Blocks.COBBLED_DEEPSLATE) || state.is(Blocks.STONE_SLAB)
            || state.is(Blocks.MOSSY_COBBLESTONE_SLAB) || state.is(Blocks.TUFF_SLAB)
            || state.is(Blocks.COBBLED_DEEPSLATE_SLAB) || state.is(Blocks.DIRT) || state.is(Blocks.GRASS_BLOCK)
            || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL);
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

    private static double roll(long salt, int x, int y, int z) {
        long h = salt ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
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
        FlowerCaveField field = this.field(randomState.seed());
        FlowerCaveField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, FlowerCaveField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), FlowerCaveField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == FlowerCaveField.AIR) {
                continue;
            }
            if (material == FlowerCaveField.WATER) {
                column.setFluid(y, STATES[FlowerCaveField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return FlowerCaveField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return FlowerCaveField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return FlowerCaveField.GEN_DEPTH;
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
        addFact.accept("Sonaria generator", "flower_cave (merged dome caves, second floor, spiral stairs, reefs)");
    }
}
