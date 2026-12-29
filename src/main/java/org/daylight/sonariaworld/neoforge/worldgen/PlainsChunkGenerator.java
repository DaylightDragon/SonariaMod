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

    private final int borderGrid;
    private final boolean applyRivers;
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
        this(biomeSource, 0, true);
    }

    PlainsChunkGenerator(BiomeSource biomeSource, int borderGrid, boolean applyRivers) {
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
            this.field(seed));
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
                                  PlainsField field) {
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
        return chunk;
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
