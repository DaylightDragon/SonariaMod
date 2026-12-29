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
import org.daylight.sonariaworld.common.worldgen.PlainsField;
import org.daylight.sonariaworld.common.worldgen.RiverField;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the lush Plains biome: mostly gentle green meadows with dark earth patches,
 * sandy ponds/lakes, primitive-sculpted rock formations (pillar clusters, mushroom tables, blob-chain arches, oval
 * window fins, shallow cave pockets), rock-spring waterfalls and scattered mossy boulders/dark basalt stubs.
 */
public final class PlainsChunkGenerator extends ChunkGenerator {
    public static final MapCodec<PlainsChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(PlainsChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BASALT_Y = Blocks.BASALT.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);

    private final int borderGrid;
    private final boolean applyRivers;
    private final boolean decorateOnBuild;
    private final ConcurrentHashMap<Long, RiverField> riverFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, PlainsField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[PlainsField.MATERIAL_COUNT];
        states[PlainsField.AIR] = null;
        states[PlainsField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[PlainsField.STONE] = Blocks.STONE.defaultBlockState();
        states[PlainsField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[PlainsField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[PlainsField.ANDESITE] = Blocks.ANDESITE.defaultBlockState();
        states[PlainsField.GRANITE] = Blocks.GRANITE.defaultBlockState();
        states[PlainsField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[PlainsField.COBBLE] = Blocks.COBBLESTONE.defaultBlockState();
        states[PlainsField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[PlainsField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[PlainsField.SAND] = Blocks.SAND.defaultBlockState();
        states[PlainsField.MUD] = Blocks.MUD.defaultBlockState();
        states[PlainsField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[PlainsField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[PlainsField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[PlainsField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[PlainsField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[PlainsField.ROOTED_DIRT] = Blocks.ROOTED_DIRT.defaultBlockState();
        states[PlainsField.WATER] = Blocks.WATER.defaultBlockState();
        states[PlainsField.BASALT] = Blocks.BASALT.defaultBlockState();
        return states;
    }

    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public PlainsChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0, true, true);
    }

    PlainsChunkGenerator(BiomeSource biomeSource, int borderGrid, boolean applyRivers, boolean decorateOnBuild) {
        super(biomeSource);
        this.borderGrid = borderGrid;
        this.applyRivers = applyRivers;
        this.decorateOnBuild = decorateOnBuild;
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
        PlainsField field = this.field(randomState.seed());
        if (this.borderGrid > 0) {
            // Combined mode: only spawn inside the real Plains climate region (calm raw check still applies).
            ChunkPos candidate = this.findCalmChunk(field);
            return candidate != null ? candidate : new ChunkPos(8, 8);
        }
        ChunkPos calm = this.findCalmChunk(field);
        return calm != null ? calm : ChunkPos.ZERO;
    }

    private @Nullable ChunkPos findCalmChunk(PlainsField field) {
        for (int ring = 0; ring <= 6; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int wx = cx * 16 + 8;
                    int wz = cz * 16 + 8;
                    PlainsField.ColumnPlan plan = field.planColumn(wx, wz);
                    if (!plan.hasRock() && plan.pondS() < 0.0 && plan.waterLevel() == Integer.MIN_VALUE) {
                        return new ChunkPos(cx, cz);
                    }
                }
            }
        }
        return null;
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
            Util.backgroundExecutor().forName("sonariaPlains"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.borderGrid, this.applyRivers ? this.riverField(seed) : null,
            this.field(seed), this.decorateOnBuild);
    }

    PlainsField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new PlainsField(s, this.borderGrid));
    }

    private RiverField riverField(long seed) {
        return this.riverFields.computeIfAbsent(seed, s -> {
            PlainsField field = this.field(s);
            return new RiverField(s, field::baseHeight, (x, z) -> 0.55);
        });
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, int borderGrid, RiverField rivers,
                                  PlainsField field, boolean decorateOnBuild) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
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
                    PlainsField.ColumnPlan plan = field.planColumn(x, z);
                    int top = plan.topSolid();
                    int waterLevel = plan.waterLevel();
                    int fillTo = Math.max(top, waterLevel == Integer.MIN_VALUE ? top : waterLevel);
                    fillTo = Math.min(fillTo, PlainsField.MAX_Y);
                    for (int y = PlainsField.MIN_Y; y <= fillTo; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == PlainsField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                        if (material == PlainsField.WATER) {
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
            RiverCarver.carveChunk(chunk, rivers, RiverCarver.BankStyle.FOREST,
                (x, z) -> field.protectedColumn(x, z));
        }
        if (decorateOnBuild) {
            decorateSurface(chunk, chunk.getSections(), seed, minX, minZ, minX + 15, minZ + 15, field);
        }
        return chunk;
    }

    /** Deterministic surface rocks/boulders and dark basalt stubs so the green plains stay visibly decorated. */
    static void decorateSurface(ChunkAccess chunk, LevelChunkSection[] sections, long seed,
                                int minX, int minZ, int maxX, int maxZ, @Nullable PlainsField field) {
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            int scanTop = Math.min(chunk.getMaxY() - 1, 170);
            int scanBottom = Math.max(chunk.getMinY() + 2, PlainsField.MIN_Y + 2);
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    double roll = hash01(seed, x, z, 0x5A1A5L);
                    if (roll >= 0.045) {
                        continue;
                    }
                    int topY = -1;
                    for (int y = scanTop; y >= scanBottom; y--) {
                        BlockState state = getBlock(chunk, sections, lx, y, lz);
                        if (!state.isAir()) {
                            topY = y;
                            break;
                        }
                    }
                    if (topY < 0 || topY + 5 >= chunk.getMaxY()) {
                        continue;
                    }
                    BlockState top = getBlock(chunk, sections, lx, topY, lz);
                    if (!isDecorGround(top) || !getBlock(chunk, sections, lx, topY + 1, lz).isAir()) {
                        continue;
                    }
                    if (field != null && field.planColumn(x, z).waterLevel() != Integer.MIN_VALUE
                        && topY <= field.planColumn(x, z).waterLevel()) {
                        continue;
                    }
                    if (roll < 0.013) {
                        // thin dark basalt stub / pillar
                        int hgt = 2 + (int) Math.floor(hash01(seed, x, z, 0xB45A17L) * 3.0);
                        boolean fits = true;
                        for (int i = 1; i <= hgt; i++) {
                            if (!getBlock(chunk, sections, lx, topY + i, lz).isAir()) {
                                fits = false;
                                break;
                            }
                        }
                        if (fits) {
                            for (int i = 1; i <= hgt; i++) {
                                setBlock(chunk, sections, lx, topY + i, lz, BASALT_Y);
                            }
                            if (hash01(seed, x, z, 0x51B5L) < 0.34 && lx + 1 < 16) {
                                BlockState nTop = getBlock(chunk, sections, lx + 1, topY, lz);
                                BlockState nAbove = getBlock(chunk, sections, lx + 1, topY + 1, lz);
                                if (isDecorGround(nTop) && nAbove.isAir()) {
                                    int h2 = 1 + (int) Math.floor(hash01(seed, x + 1, z, 0xB45A17L) * 3.0);
                                    boolean ok2 = true;
                                    for (int i = 1; i <= h2; i++) {
                                        if (!getBlock(chunk, sections, lx + 1, topY + i, lz).isAir()) {
                                            ok2 = false;
                                            break;
                                        }
                                    }
                                    if (ok2) {
                                        for (int i = 1; i <= h2; i++) {
                                            setBlock(chunk, sections, lx + 1, topY + i, lz, BASALT_Y);
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // mossy boulder / rock pile 1-2 high
                        BlockState mat = switch ((int) Math.floor(hash01(seed, x, z, 0x7B0C1L) * 6.0)) {
                            case 0 -> Blocks.MOSSY_COBBLESTONE.defaultBlockState();
                            case 1 -> Blocks.COBBLESTONE.defaultBlockState();
                            case 2 -> Blocks.STONE.defaultBlockState();
                            case 3 -> Blocks.ANDESITE.defaultBlockState();
                            case 4 -> Blocks.TUFF.defaultBlockState();
                            default -> Blocks.GRAVEL.defaultBlockState();
                        };
                        int hgt = mat.is(Blocks.GRAVEL) ? 1
                            : (hash01(seed, x, z, 0xC0B1L) < 0.42 ? 2 : 1);
                        boolean fits = true;
                        for (int i = 1; i <= hgt; i++) {
                            if (!getBlock(chunk, sections, lx, topY + i, lz).isAir()) {
                                fits = false;
                                break;
                            }
                        }
                        if (fits) {
                            for (int i = 1; i <= hgt; i++) {
                                setBlock(chunk, sections, lx, topY + i, lz, mat);
                            }
                            if (hash01(seed, x, z, 0x9911L) < 0.26 && lx + 1 < 16) {
                                BlockState nTop = getBlock(chunk, sections, lx + 1, topY, lz);
                                if (isDecorGround(nTop) && getBlock(chunk, sections, lx + 1, topY + 1, lz).isAir()) {
                                    setBlock(chunk, sections, lx + 1, topY + 1, lz, mat);
                                }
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

    private static boolean isDecorGround(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)
            || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT)
            || state.is(Blocks.GRAVEL) || state.is(Blocks.SAND) || state.is(Blocks.CLAY)
            || state.is(Blocks.TUFF) || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)
            || state.is(Blocks.ANDESITE) || state.is(Blocks.GRANITE) || state.is(Blocks.MOSSY_COBBLESTONE)
            || state.is(Blocks.COBBLESTONE) || state.is(Blocks.BASALT) || state.is(Blocks.MUD);
    }

    private static double hash01(long seed, int x, int z, long salt) {
        long h = seed ^ salt ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    private static BlockState getBlock(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return AIR;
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
        PlainsField field = this.field(randomState.seed());
        PlainsField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, PlainsField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), PlainsField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == PlainsField.AIR) {
                continue;
            }
            if (material == PlainsField.WATER) {
                column.setFluid(y, STATES[PlainsField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return PlainsField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return PlainsField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return PlainsField.GEN_DEPTH;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return 82;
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
        addFact.accept("Sonaria generator", "plains (lush meadow, primitive-sculpted rock formations, ponds, rock-spring waterfalls)");
    }
}
