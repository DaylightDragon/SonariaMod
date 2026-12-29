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
import org.daylight.sonariaworld.common.worldgen.MountainsField;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Code-driven chunk generator for the Mountains biome: high alpine meadow foothills with primitive-sculpted massifs
 * (giant beveled/truncated columns, cones, stacked boulders, balcony shelves, ring loops, arches, windows and caves)
 * and smaller rock crags. Snow and moss/grass cover peak/ledge surfaces by altitude.
 */
public final class MountainsChunkGenerator extends ChunkGenerator {
    public static final MapCodec<MountainsChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(MountainsChunkGenerator::new))
    );

    private static final BlockState[] STATES = createStates();
    private static final BlockState FALLBACK = Blocks.STONE.defaultBlockState();

    private final int borderGrid;
    private final ConcurrentHashMap<Long, MountainsField> fieldCache = new ConcurrentHashMap<>();

    private static BlockState[] createStates() {
        BlockState[] states = new BlockState[MountainsField.MATERIAL_COUNT];
        states[MountainsField.AIR] = null;
        states[MountainsField.BEDROCK] = Blocks.BEDROCK.defaultBlockState();
        states[MountainsField.STONE] = Blocks.STONE.defaultBlockState();
        states[MountainsField.DEEPSLATE] = Blocks.DEEPSLATE.defaultBlockState();
        states[MountainsField.TUFF] = Blocks.TUFF.defaultBlockState();
        states[MountainsField.ANDESITE] = Blocks.ANDESITE.defaultBlockState();
        states[MountainsField.GRANITE] = Blocks.GRANITE.defaultBlockState();
        states[MountainsField.MOSSY_COBBLE] = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        states[MountainsField.COBBLE] = Blocks.COBBLESTONE.defaultBlockState();
        states[MountainsField.GRAVEL] = Blocks.GRAVEL.defaultBlockState();
        states[MountainsField.CLAY] = Blocks.CLAY.defaultBlockState();
        states[MountainsField.DIRT] = Blocks.DIRT.defaultBlockState();
        states[MountainsField.COARSE_DIRT] = Blocks.COARSE_DIRT.defaultBlockState();
        states[MountainsField.ROOTED_DIRT] = Blocks.ROOTED_DIRT.defaultBlockState();
        states[MountainsField.GRASS] = Blocks.GRASS_BLOCK.defaultBlockState();
        states[MountainsField.MOSS] = Blocks.MOSS_BLOCK.defaultBlockState();
        states[MountainsField.PODZOL] = Blocks.PODZOL.defaultBlockState();
        states[MountainsField.SNOW_BLOCK] = Blocks.SNOW_BLOCK.defaultBlockState();
        states[MountainsField.WATER] = Blocks.WATER.defaultBlockState();
        return states;
    }

    static BlockState blockState(int material) {
        return material >= 0 && material < STATES.length ? STATES[material] : null;
    }

    public MountainsChunkGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0);
    }

    MountainsChunkGenerator(BiomeSource biomeSource, int borderGrid) {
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
        MountainsField field = this.field(randomState.seed());
        if (this.borderGrid > 0) {
            ChunkPos candidate = this.findCalmChunk(field);
            return candidate != null ? candidate : new ChunkPos(8, 8);
        }
        ChunkPos calm = this.findCalmChunk(field);
        return calm != null ? calm : ChunkPos.ZERO;
    }

    private @Nullable ChunkPos findCalmChunk(MountainsField field) {
        for (int ring = 0; ring <= 6; ring++) {
            for (int cx = -ring; cx <= ring; cx++) {
                for (int cz = -ring; cz <= ring; cz++) {
                    if (ring > 0 && Math.abs(cx) != ring && Math.abs(cz) != ring) {
                        continue;
                    }
                    int wx = cx * 16 + 8;
                    int wz = cz * 16 + 8;
                    MountainsField.ColumnPlan plan = field.planColumn(wx, wz);
                    if (!plan.hasRock()) {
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
            Util.backgroundExecutor().forName("sonariaMountains"));
    }

    ChunkAccess buildOwnChunk(ChunkAccess chunk, long seed) {
        return buildChunk(chunk, seed, this.field(seed));
    }

    MountainsField field(long seed) {
        return this.fieldCache.computeIfAbsent(seed, s -> new MountainsField(s, this.borderGrid));
    }

    static ChunkAccess buildChunk(ChunkAccess chunk, long seed, MountainsField field) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    MountainsField.ColumnPlan plan = field.planColumn(x, z);
                    int top = Math.min(plan.topSolid(), MountainsField.MAX_Y);
                    for (int y = MountainsField.MIN_Y; y <= top; y++) {
                        int material = field.terrainMaterial(plan, x, y, z);
                        if (material == MountainsField.AIR) {
                            continue;
                        }
                        BlockState state = STATES[material];
                        if (state == null) {
                            state = FALLBACK;
                        }
                        setBlock(chunk, sections, lx, y, lz, state);
                    }
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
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
        MountainsField field = this.field(randomState.seed());
        MountainsField.ColumnPlan plan = field.planColumn(x, z);
        int fromY = Math.max(minY, MountainsField.MIN_Y);
        int toY = Math.min(heightAccessor.getMaxY(), MountainsField.MAX_Y);
        for (int y = fromY; y <= toY; y++) {
            int material = field.terrainMaterial(plan, x, y, z);
            if (material == MountainsField.AIR) {
                continue;
            }
            if (material == MountainsField.WATER) {
                column.setFluid(y, STATES[MountainsField.WATER]);
            } else {
                column.setSolid(y);
            }
        }
        return column;
    }

    @Override
    public int getSeaLevel() {
        return MountainsField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return MountainsField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return MountainsField.GEN_DEPTH;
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
        addFact.accept("Sonaria generator", "mountains (primitive-sculpted alpine massifs with snow ledges)");
    }
}
