package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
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
import org.daylight.sonariaworld.common.worldgen.FloatingIslandsField;
import org.daylight.sonariaworld.common.worldgen.FlowerCaveField;
import org.daylight.sonariaworld.common.worldgen.LayeredPlateauField;
import org.daylight.sonariaworld.common.worldgen.MountainsField;
import org.daylight.sonariaworld.common.worldgen.OasisField;
import org.daylight.sonariaworld.common.worldgen.PlainsField;
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;
import org.daylight.sonariaworld.common.worldgen.RiverField;
import org.daylight.sonariaworld.common.worldgen.SwampField;
import org.daylight.sonariaworld.common.worldgen.TundraField;
import org.daylight.sonariaworld.common.worldgen.VolcanoField;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Combined Sonaria world generator: uses every mod biome through {@link AllModBiomesBiomeSource} and routes each
 * chunk / column to the matching code-driven terrain generator. Regions are chunk-aligned, so one chunk never mixes
 * two biome generators. Unknown future mod biomes fall back to the Arch Desert mountain-free/landscape generator until
 * a dedicated route is added here.
 */
public class CombinedSonariaChunkGenerator extends ChunkGenerator {
    public static final MapCodec<CombinedSonariaChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
        ).apply(instance, instance.stable(CombinedSonariaChunkGenerator::new))
    );

    private final ArchDesertChunkGenerator archDelegate;
    private final OasisChunkGenerator oasisDelegate;
    private final LayeredPlateauChunkGenerator layeredDelegate;
    private final PlainsChunkGenerator plainsDelegate;
    private final MountainsChunkGenerator mountainsDelegate;
    private final FlowerCaveChunkGenerator flowerDelegate;
    private final FloatingIslandsChunkGenerator floatingDelegate;
    private final RedwoodsChunkGenerator redwoodsDelegate;
    private final TundraChunkGenerator tundraDelegate;
    private final SwampChunkGenerator swampDelegate;
    private final VolcanoChunkGenerator volcanoDelegate;
    private final ConcurrentHashMap<Long, RiverField> riverFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, TundraField> tundraFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, SurfaceFields> surfaceFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> tundraRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> volcanoSiteRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> volcanoRidgeRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> plateauRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> plainsRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> oasisRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> mountainsRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> flowerCaveRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> floatingRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> oceanRegionRouteCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, LayeredPlateauField> layeredRouteFields = new ConcurrentHashMap<>();

    private record SurfaceFields(ArchDesertField arch, LayeredPlateauField layered, PlainsField plains,
                                 MountainsField mountains, FlowerCaveField flowerCave, FloatingIslandsField floating,
                                 RedwoodsField redwoods, TundraField tundra, SwampField swamp,
                                 VolcanoField volcano) {
    }

    public CombinedSonariaChunkGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        int borderGrid = AllModBiomesBiomeSource.REGION_BLOCKS;
        this.archDelegate = new ArchDesertChunkGenerator(biomeSource, borderGrid);
        this.oasisDelegate = new OasisChunkGenerator(biomeSource, borderGrid);
        this.layeredDelegate = new LayeredPlateauChunkGenerator(biomeSource, borderGrid);
        this.plainsDelegate = new PlainsChunkGenerator(biomeSource, borderGrid, false);
        this.mountainsDelegate = new MountainsChunkGenerator(biomeSource, borderGrid);
        this.flowerDelegate = new FlowerCaveChunkGenerator(biomeSource, borderGrid);
        this.floatingDelegate = new FloatingIslandsChunkGenerator(biomeSource, borderGrid);
        this.redwoodsDelegate = new RedwoodsChunkGenerator(biomeSource, borderGrid, false);
        this.tundraDelegate = new TundraChunkGenerator(biomeSource, borderGrid, false);
        this.swampDelegate = new SwampChunkGenerator(biomeSource, borderGrid, false);
        this.volcanoDelegate = new VolcanoChunkGenerator(biomeSource, borderGrid, false);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets, RandomState randomState,
                                                    long legacyLevelSeed) {
        this.bindAnchorSeed(randomState.seed());
        return ChunkGeneratorStructureState.createForFlat(randomState, legacyLevelSeed, this.getOrigin(randomState),
            this.biomeSource, Stream.empty());
    }

    private void bindAnchorSeed(long seed) {
        if (this.biomeSource instanceof AnchorBiomeSource anchor) {
            anchor.updateSeed(seed, this.anchorRadius());
        }
    }

    /** Circle radius (blocks) for anchored worlds; only {@link AnchorSonariaChunkGenerator} overrides this. */
    protected double anchorRadius() {
        return org.daylight.sonariaworld.common.worldgen.AnchorLayout.DEFAULT_RADIUS;
    }

    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        if (this.biomeSource instanceof AnchorBiomeSource) {
            return new ChunkPos(0, 0);
        }
        // Spawn uses the first (alphabetically oldest/newest route) region: call the Arch calm-spawn search when that
        // biome occupies region (0,0), otherwise use the zero chunk inside that same region.
        String spawnBiome = biomePathAt(8, 8, randomState);
        if (spawnBiome.equals("arch_desert")) {
            return this.archDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("layered_plateau_desert")) {
            return this.layeredDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("redwoods")) {
            return this.redwoodsDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("tundra")) {
            return this.tundraDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("swamp")) {
            return this.swampDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("extinct_volcano")) {
            return this.volcanoDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("plains")) {
            return this.plainsDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("mountains")) {
            return this.mountainsDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("flower_cave")) {
            return this.flowerDelegate.getOrigin(randomState);
        }
        if (spawnBiome.equals("floating_islands")) {
            return this.floatingDelegate.getOrigin(randomState);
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
        this.bindAnchorSeed(seed);
        ChunkPos pos = chunk.getPos();
        int centerX = pos.getMinBlockX() + 8;
        int centerZ = pos.getMinBlockZ() + 8;
        String biomePath = biomePathAtLow(centerX, centerZ);
        // Combined volcano cone cores (hollow, crater lava, entrance tunnels, flank spires, site flows) keep exact
        // raw terrain height even where they cross into a neighbouring low-frequency biome chunk; those chunks must
        // use the Volcano delegate so cores/tunnels are never sliced at biome borders. Mini-ridge chunks are handled
        // after plateau footprint routing (plateaus win over narrow ridges; volcano cones still win over plateaus).
        // Priority: volcano site core > tundra ridge > plateau footprint > volcano ridge core > plains feature
        // footprint (formations/ponds/springs) > low-biome route.
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        // Priority: volcano site core > tundra ridge > plateau footprint > volcano ridge core > mountains footprint >
        // floating-islands footprint (islands/reefs/bridges) > plains footprint > low-frequency biome route.
        // Oasis influence is the one hard footprint here: every chunk touching its terrain blend must use the
        // Oasis delegate so neighbouring feature routes (Anchor Plains highland clusters, Flower Cave, etc.) can
        // never intrude green/foreign terrain or cut straight chunk seams inside the oasis biome.
        boolean oasisRoute = this.intersectsOasisRouteCached(seed, minX, minZ);
        boolean volcanoSite = !oasisRoute && this.intersectsVolcanoSiteCoreCached(seed, minX, minZ);
        boolean tundraRidge = !oasisRoute && !volcanoSite && this.intersectsTundraRidgeCached(seed, minX, minZ);
        boolean plateauRoute = !oasisRoute && !volcanoSite && !tundraRidge
            && this.intersectsPlateauRouteCached(seed, minX, minZ);
        boolean volcanoRidge = !oasisRoute && !volcanoSite && !tundraRidge && !plateauRoute
            && this.intersectsVolcanoRidgeCoreCached(seed, minX, minZ);
        boolean mountainRoute = !oasisRoute && !volcanoSite && !tundraRidge && !plateauRoute && !volcanoRidge
            && this.intersectsMountainsRouteCached(seed, minX, minZ);
        boolean flowerRoute = !oasisRoute && !volcanoSite && !tundraRidge && !plateauRoute && !volcanoRidge
            && !mountainRoute && this.intersectsFlowerCaveRouteCached(seed, minX, minZ);
        boolean floatingRoute = !oasisRoute && !volcanoSite && !tundraRidge && !plateauRoute && !volcanoRidge
            && !mountainRoute && !flowerRoute
            && (this.intersectsOceanRegionCached(seed, minX, minZ)
                || this.intersectsFloatingRouteCached(seed, minX, minZ));
        boolean plainsRoute = !oasisRoute && !volcanoSite && !tundraRidge && !plateauRoute && !volcanoRidge
            && !mountainRoute && !flowerRoute && !floatingRoute
            && this.intersectsPlainsRouteCached(seed, minX, minZ);
        final String routePath;
        if (oasisRoute) {
            routePath = BiomeBorderField.isAnchorWorld() ? "oasis" : "arch_desert";
        } else if (volcanoSite) {
            routePath = "extinct_volcano";
        } else if (tundraRidge) {
            routePath = "tundra";
        } else if (plateauRoute) {
            routePath = "layered_plateau_desert";
        } else if (volcanoRidge) {
            routePath = "extinct_volcano";
        } else if (mountainRoute) {
            routePath = "mountains";
        } else if (flowerRoute) {
            routePath = "flower_cave";
        } else if (floatingRoute) {
            routePath = biomePath.equals("sea") ? "sea" : "floating_islands";
        } else if (plainsRoute) {
            routePath = "plains";
        } else {
            routePath = biomePath;
        }
        final boolean useTundra = routePath.equals("tundra");
        final boolean useVolcano = routePath.equals("extinct_volcano");
        final boolean useLayered = routePath.equals("layered_plateau_desert");
        final boolean useRedwoods = routePath.equals("redwoods");
        final boolean useSwamp = routePath.equals("swamp");
        final boolean usePlains = routePath.equals("plains");
        final boolean useMountains = routePath.equals("mountains");
        final boolean useFlower = routePath.equals("flower_cave");
        final boolean useFloating = routePath.equals("floating_islands") || routePath.equals("sea");
        final boolean useOasis = oasisRoute;
        final ArchDesertField.Style archBaseStyle = BiomeBorderField.isAnchorWorld()
            ? ArchDesertField.Style.PLAIN : ArchDesertField.Style.MIXED;
        final boolean useArch = !(useTundra || useVolcano || useLayered || useRedwoods || useSwamp || usePlains
            || useMountains || useFlower || useFloating || useOasis);
        final String delegatePath = routePath;
        return CompletableFuture.supplyAsync(
            () -> {
                ChunkAccess built = useOasis ? this.oasisDelegate.buildOwnChunk(chunk, seed)
                    : (useRedwoods ? this.redwoodsDelegate.buildOwnChunk(chunk, seed)
                        : (useTundra ? this.tundraDelegate.buildOwnChunk(chunk, seed)
                            : (useVolcano ? this.volcanoDelegate.buildOwnChunk(chunk, seed)
                                : (useSwamp ? this.swampDelegate.buildOwnChunk(chunk, seed)
                                    : (usePlains ? this.plainsDelegate.buildOwnChunk(chunk, seed)
                                        : (useMountains ? this.mountainsDelegate.buildOwnChunk(chunk, seed)
                                            : (useFlower ? this.flowerDelegate.buildOwnChunk(chunk, seed)
                                                : (useFloating ? this.floatingDelegate.buildOwnChunk(chunk, seed)
                                                    : (useLayered ? this.layeredDelegate.buildOwnChunk(chunk, seed)
                                                        : this.archDelegate.buildOwnChunk(chunk, seed, archBaseStyle))))))))));
                // Anchor World uses only its guaranteed river/lakes (AnchorFeatureCarver); random shared
                // RiverField rivers/lakes are disabled there.
                RiverField rivers = BiomeBorderField.isAnchorWorld() ? null
                    : this.riverFields.computeIfAbsent(seed, this::createRiverField);
                if (rivers != null && useVolcano) {
                    // Shared lakes/rivers must continue smoothly across volcano-delegated chunk borders, but never
                    // carve into the cone/hollow/lava seal/entrance tunnels/ridges: protect every column with a
                    // positive core mask and only contain adjacent water with solid banks.
                    boolean[][] protect = new boolean[16][16];
                    for (int lx = 0; lx < 16; lx++) {
                        for (int lz = 0; lz < 16; lz++) {
                            protect[lx][lz] = VolcanoField.combinedCoreMask(seed, minX + lx, minZ + lz) > 0.0;
                        }
                    }
                    RiverCarver.carveChunk(built, rivers, RiverCarver.BankStyle.DESERT, (x, z) -> {
                        int lx = x - minX;
                        int lz = z - minZ;
                        if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) {
                            return protect[lx][lz];
                        }
                        return VolcanoField.combinedCoreMask(seed, x, z) > 0.0;
                    });
                } else if (rivers != null && usePlains) {
                    PlainsField pf = this.plainsDelegate.field(seed);
                    RiverCarver.carveChunk(built, rivers, RiverCarver.BankStyle.FOREST,
                        (x, z) -> pf.protectedColumn(x, z));
                } else if (rivers != null && useMountains) {
                    MountainsField mf = this.mountainsDelegate.field(seed);
                    RiverCarver.carveChunk(built, rivers, RiverCarver.BankStyle.TUNDRA,
                        (x, z) -> mf.protectedColumn(x, z));
                } else if (rivers != null && useFlower) {
                    FlowerCaveField ff = this.flowerDelegate.field(seed);
                    RiverCarver.carveChunk(built, rivers, RiverCarver.BankStyle.FOREST,
                        (x, z) -> ff.protectedColumn(x, z));
                } else if (rivers != null && useOasis) {
                    RiverCarver.carveChunk(built, rivers, RiverCarver.BankStyle.DESERT,
                        (x, z) -> OasisField.protectedColumn(seed, x, z));
                } else if (rivers != null && useFloating) {
                    // Carve shared lakes/rivers continuously through the dry outer ocean-region coast (assigned to
                    // neighbouring land biomes), while protecting actual sea/island columns so the ocean and floating
                    // islands stay intact. Without this, rivers/lakes entering the ocean region stopped at chunk walls.
                    RiverCarver.carveChunk(built, rivers, this.coastBankStyle(centerX, centerZ, biomePath),
                        (x, z) -> FloatingIslandsField.combinedWaterLevel(seed, x, z) != Integer.MIN_VALUE);
                } else if (rivers != null) {
                    RiverCarver.carveChunk(built, rivers,
                        useRedwoods ? RiverCarver.BankStyle.FOREST
                            : (useTundra ? RiverCarver.BankStyle.TUNDRA
                                : (useSwamp ? RiverCarver.BankStyle.SWAMP : RiverCarver.BankStyle.DESERT)));
                }
                if (BiomeBorderField.isAnchorWorld()) {
                    AnchorFeatureCarver.carveChunk(built, seed, minX, minZ);
                }
                boolean[][] volcanoHint = this.applyBorderSurfaceOverride(built, delegatePath, seed);
                if (useVolcano) {
                    boolean[][] coreDecorMask = null;
                    if (!biomePath.equals("extinct_volcano")) {
                        // Core-routed chunk in a foreign low-biome: scatter volcanic decor only over the actual
                        // cone/ridge footprint (including its short fade), never over the neighbour's terrain.
                        coreDecorMask = new boolean[16][16];
                        for (int lx = 0; lx < 16; lx++) {
                            for (int lz = 0; lz < 16; lz++) {
                                coreDecorMask[lx][lz] = VolcanoField.combinedCoreMask(seed,
                                    pos.getMinBlockX() + lx, pos.getMinBlockZ() + lz) > 0.02;
                            }
                        }
                    }
                    VolcanoChunkGenerator.decorateSurface(built, built.getSections(), seed, pos.getMinBlockX(),
                        pos.getMinBlockZ(), pos.getMinBlockX() + 15, pos.getMinBlockZ() + 15, false, coreDecorMask,
                        this.volcanoDelegate.field(seed));
                } else if (volcanoHint != null) {
                    VolcanoChunkGenerator.decorateSurface(built, built.getSections(), seed, pos.getMinBlockX(),
                        pos.getMinBlockZ(), pos.getMinBlockX() + 15, pos.getMinBlockZ() + 15, true, volcanoHint, null);
                }
                if (!useFloating && FloatingIslandsField.anyCombinedOcean(seed, minX, minZ, minX + 15, minZ + 15)) {
                    FloatingIslandsChunkGenerator.applyCombinedOceanFill(built, seed);
                }
                return built;
            },
            Util.backgroundExecutor().forName("sonariaCombined")
        );
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        // Resolve the chunk-level delegate exactly like buildTerrain (same chunk centre biome + ridge bbox rule).
        int chunkMinX = Math.floorDiv(x, 16) * 16;
        int chunkMinZ = Math.floorDiv(z, 16) * 16;
        long seed = randomState.seed();
        this.bindAnchorSeed(seed);
        String chunkBiomePath = biomePathAtLow(chunkMinX + 8, chunkMinZ + 8);
        String route;
        if (this.intersectsOasisRouteCached(seed, chunkMinX, chunkMinZ)) {
            route = "oasis";
        } else if (this.intersectsVolcanoSiteCoreCached(seed, chunkMinX, chunkMinZ)) {
            route = "extinct_volcano";
        } else if (this.intersectsTundraRidgeCached(seed, chunkMinX, chunkMinZ)) {
            route = "tundra";
        } else if (this.intersectsPlateauRouteCached(seed, chunkMinX, chunkMinZ)) {
            route = "layered_plateau_desert";
        } else if (this.intersectsVolcanoRidgeCoreCached(seed, chunkMinX, chunkMinZ)) {
            route = "extinct_volcano";
        } else if (this.intersectsMountainsRouteCached(seed, chunkMinX, chunkMinZ)) {
            route = "mountains";
        } else if (this.intersectsFlowerCaveRouteCached(seed, chunkMinX, chunkMinZ)) {
            route = "flower_cave";
        } else if (this.intersectsOceanRegionCached(seed, chunkMinX, chunkMinZ)
            || this.intersectsFloatingRouteCached(seed, chunkMinX, chunkMinZ)) {
            route = "floating_islands";
        } else if (this.intersectsPlainsRouteCached(seed, chunkMinX, chunkMinZ)) {
            route = "plains";
        } else {
            route = chunkBiomePath;
        }
        if (route.equals("tundra")) {
            return this.tundraDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("extinct_volcano")) {
            return this.volcanoDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("layered_plateau_desert")) {
            return this.layeredDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("plains")) {
            return this.plainsDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("mountains")) {
            return this.mountainsDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("flower_cave")) {
            return this.flowerDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("floating_islands") || route.equals("sea")) {
            return this.floatingDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("redwoods")) {
            return this.redwoodsDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("swamp")) {
            return this.swampDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (route.equals("oasis")) {
            return this.oasisDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        if (FloatingIslandsField.combinedWaterLevel(seed, x, z) != Integer.MIN_VALUE) {
            return this.floatingDelegate.getBaseColumn(x, z, heightAccessor, randomState);
        }
        ArchDesertField.Style archStyle = BiomeBorderField.isAnchorWorld()
            ? ArchDesertField.Style.PLAIN : ArchDesertField.Style.MIXED;
        return this.archDelegate.buildBaseColumnStyled(x, z, heightAccessor, randomState, archStyle);
    }

    /** Cached chunk-level test for accepted combined volcano cone/site features touching this chunk. */
    private boolean intersectsVolcanoSiteCoreCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.volcanoSiteRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = VolcanoField.combinedSiteCoreIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.volcanoSiteRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for accepted combined volcano mini-ridges touching this chunk. */
    private boolean intersectsVolcanoRidgeCoreCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.volcanoRidgeRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = VolcanoField.combinedRidgeCoreIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.volcanoRidgeRouteCache.put(key, result);
        return result;
    }

    /**
     * Cached chunk-level test for a Tundra ridge bbox overlapping this chunk. Used before biome routing so ridges
     * straddling borders are never sliced along chunk walls.
     */
    private boolean intersectsTundraRidgeCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.tundraRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = this.intersectsTundraRidge(seed, chunkMinX, chunkMinZ, chunkMinX + 15, chunkMinZ + 15);
        this.tundraRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for an accepted combined Mountains massif/crag footprint overlapping this chunk. */
    private boolean intersectsMountainsRouteCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.mountainsRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = MountainsField.combinedFeatureIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.mountainsRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for an accepted combined Flower Cave complex/reef footprint overlapping this chunk. */
    private boolean intersectsFlowerCaveRouteCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.flowerCaveRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = FlowerCaveField.combinedFeatureIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.flowerCaveRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for any ocean-region portion (including natural dry coastal slopes). */
    private boolean intersectsOceanRegionCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.oceanRegionRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = FloatingIslandsField.chunkUsesOcean(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.oceanRegionRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for an accepted combined Floating Islands cluster/reef footprint overlapping this chunk. */
    private boolean intersectsFloatingRouteCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.floatingRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = FloatingIslandsField.combinedFeatureIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.floatingRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for an accepted combined Plains formation/pond/spring footprint overlapping this chunk. */
    private boolean intersectsPlainsRouteCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.plainsRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = PlainsField.combinedFeatureIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.plainsRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for an accepted combined Oasis landmark footprint overlapping this chunk. */
    private boolean intersectsOasisRouteCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.oasisRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result = OasisField.combinedFeatureIntersects(seed, chunkMinX, chunkMinZ,
            chunkMinX + 15, chunkMinZ + 15);
        this.oasisRouteCache.put(key, result);
        return result;
    }

    /** Cached chunk-level test for an accepted combined plateau complex footprint/tunnel overlapping this chunk. */
    private boolean intersectsPlateauRouteCached(long seed, int chunkMinX, int chunkMinZ) {
        long key = (((long) (chunkMinX >> 4)) << 32) ^ ((chunkMinZ >> 4) & 0xFFFFFFFFL);
        Boolean cached = this.plateauRouteCache.get(key);
        if (cached != null) {
            return cached;
        }
        LayeredPlateauField field = this.layeredRouteFields.computeIfAbsent(seed,
            s -> new LayeredPlateauField(s, AllModBiomesBiomeSource.REGION_BLOCKS));
        boolean result = field.intersectsFootprint(chunkMinX, chunkMinZ, chunkMinX + 15, chunkMinZ + 15);
        this.plateauRouteCache.put(key, result);
        return result;
    }

    /**
     * Biome borders cut through chunks; surface materials are rebuilt per block from the continuous block-resolution
     * climate contour (smooth 1-block edge, no 4x4 quart stair-stepping) using the exact terrain palette formulas of
     * the column's actual local biome. This removes the old hash-dithered sand/soil checkerboard while keeping every
     * patch a real biome patch (the 4x4 feature/biome cells approximate the same contour around their centres).
     */
    private boolean[][] applyBorderSurfaceOverride(ChunkAccess chunk, String chunkBiomePath, long seed) {
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        if ("oasis".equals(chunkBiomePath)) {
            return null; // Oasis chunks keep their own natural dry surfaces all the way to the border (no grass)
        }
        LevelChunkSection[] sections = chunk.getSections();
        boolean[][] volcanoHint = "extinct_volcano".equals(chunkBiomePath) ? null : new boolean[16][16];
        SurfaceFields fields = null;
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    String colPath = this.biomePathAtBlockSmooth(x, z);
                    if (colPath.equals("oasis")) {
                        continue; // oasis land and structures are final; never repaint them at a biome border
                    }
                    if (volcanoHint != null && colPath.equals("extinct_volcano")) {
                        volcanoHint[lx][lz] = true;
                    }
                    if (!isKnownBiomePath(colPath)) {
                        continue;
                    }
                    boolean sameBiome = colPath.equals(chunkBiomePath);
                    boolean oceanSurface = colPath.equals("floating_islands") || colPath.equals("sea");
                    if (sameBiome && !oceanSurface) {
                        continue;
                    }
                    if (oceanSurface) {
                        // Quick reject: ocean/underwater columns have water/air at sea level; only dry coastal
                        // land (solid at WATER_Y) needs a neighbour-land palette repaint.
                        BlockState seaLevel = getSectionState(chunk, sections, lx, FloatingIslandsField.WATER_Y, lz);
                        if (seaLevel.isAir() || seaLevel.is(Blocks.WATER)) {
                            continue;
                        }
                    }
                    if (VolcanoField.combinedCoreMask(seed, x, z) >= 0.99) {
                        continue; // keep dense volcano cone/hollow/core rock materials intact at biome borders
                    }
                    int top = -1;
                    for (int y = RedwoodsField.MAX_Y; y > RedwoodsField.MIN_Y; y--) {
                        BlockState state = getSectionState(chunk, sections, lx, y, lz);
                        if (!state.isAir() && !state.is(Blocks.WATER) && !state.is(Blocks.LAVA)) {
                            top = y;
                            break;
                        }
                    }
                    if (top < 0 || getSectionState(chunk, sections, lx, top + 1, lz).is(Blocks.WATER)) {
                        continue;
                    }
                    if (!isSurfaceBlock(getSectionState(chunk, sections, lx, top, lz))) {
                        continue;
                    }
                    if (fields == null) {
                        fields = this.surfaceFields.computeIfAbsent(seed, this::createSurfaceFields);
                    }
                    if (oceanSurface) {
                        // Ocean dry land next to a land biome takes that neighbour's exact surface palette
                        // (desert/volcanic/forest/swamp/tundra/...); islands and sea floor keep their own.
                        FloatingIslandsField.ColumnPlan fplan = fields.floating().planColumn(x, z);
                        if (fplan.waterLevel() == Integer.MIN_VALUE && fplan.groundTop() >= FloatingIslandsField.WATER_Y) {
                            String neighborPath = biomePathForOwner(
                                BiomeBorderField.lowNearestNonOceanIndex(x + 0.5, z + 0.5));
                            if (neighborPath != null && !neighborPath.equals("floating_islands")
                                && !neighborPath.equals("sea")) {
                                this.applyColumnSurface(chunk, sections, lx, lz, x, z, top, neighborPath, fields);
                            }
                        } else if (!sameBiome) {
                            this.applyColumnSurface(chunk, sections, lx, lz, x, z, top, colPath, fields);
                        }
                        continue;
                    }
                    if (chunkBiomePath.equals("layered_plateau_desert")
                        && fields.layered().planColumn(x, z).terrace()) {
                        continue; // keep plateau terraces intact where a jagged border crosses a straddling structure
                    }
                    this.applyColumnSurface(chunk, sections, lx, lz, x, z, top, colPath, fields);
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
        return volcanoHint;
    }

    /** Bank material style for shared rivers carved through the dry ocean-region coast, matching the neighbour land. */
    private RiverCarver.BankStyle coastBankStyle(int blockX, int blockZ, String centerLowPath) {
        String neighbor = centerLowPath;
        if (neighbor == null || neighbor.equals("floating_islands") || neighbor.equals("sea")) {
            neighbor = biomePathForOwner(BiomeBorderField.lowNearestNonOceanIndex(blockX + 0.5, blockZ + 0.5));
        }
        if (neighbor == null) {
            return RiverCarver.BankStyle.FOREST;
        }
        return switch (neighbor) {
            case "arch_desert", "layered_plateau_desert", "extinct_volcano" -> RiverCarver.BankStyle.DESERT;
            case "swamp" -> RiverCarver.BankStyle.SWAMP;
            case "tundra", "mountains" -> RiverCarver.BankStyle.TUNDRA;
            case "flower_cave" -> RiverCarver.BankStyle.FOREST;
            default -> RiverCarver.BankStyle.FOREST;
        };
    }

    private static String biomePathForOwner(int owner) {
        if (owner < 0) {
            return null;
        }
        if (owner == BiomeBorderField.archIndex()) return "arch_desert";
        if (owner == BiomeBorderField.volcanoIndex()) return "extinct_volcano";
        if (owner == BiomeBorderField.floatingIslandsIndex()) return "floating_islands";
        if (owner == BiomeBorderField.seaIndex()) return "sea";
        if (owner == BiomeBorderField.layeredIndex()) return "layered_plateau_desert";
        if (owner == BiomeBorderField.mountainsIndex()) return "mountains";
        if (owner == BiomeBorderField.flowerCaveIndex()) return "flower_cave";
        if (owner == BiomeBorderField.plainsIndex()) return "plains";
        if (owner == BiomeBorderField.redwoodsIndex()) return "redwoods";
        if (owner == BiomeBorderField.swampIndex()) return "swamp";
        if (owner == BiomeBorderField.tundraIndex()) return "tundra";
        return null;
    }

    private void applyColumnSurface(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz,
                                    int x, int z, int top, String colPath, SurfaceFields fields) {
        switch (colPath) {
            case "redwoods" -> {
                RedwoodsField.ColumnPlan plan = fields.redwoods().planColumn(x, z, List.of(), List.of());
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return; // foreign ridge/mountain geometry, keep its own material instead of painting border soil on top
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    RedwoodsChunkGenerator.blockState(fields.redwoods().terrainMaterial(plan, x, y + shift, z)));
            }
            case "layered_plateau_desert" -> {
                LayeredPlateauField.ColumnPlan plan = fields.layered().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return; // foreign ridge/mountain geometry, keep its own material instead of painting border soil on top
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    ArchDesertChunkGenerator.blockState(fields.layered().terrainMaterial(plan, x, y + shift, z)));
            }
            case "plains" -> {
                PlainsField.ColumnPlan plan = fields.plains().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return;
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    PlainsChunkGenerator.blockState(fields.plains().terrainMaterial(plan, x, y + shift, z)));
            }
            case "mountains" -> {
                MountainsField.ColumnPlan plan = fields.mountains().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return;
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    MountainsChunkGenerator.blockState(fields.mountains().terrainMaterial(plan, x, y + shift, z)));
            }
            case "flower_cave" -> {
                FlowerCaveField.ColumnPlan plan = fields.flowerCave().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return;
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    FlowerCaveChunkGenerator.blockState(fields.flowerCave().terrainMaterial(plan, x, y + shift, z)));
            }
            case "floating_islands", "sea" -> {
                FloatingIslandsField.ColumnPlan plan = fields.floating().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return;
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    FloatingIslandsChunkGenerator.blockState(
                        fields.floating().terrainMaterial(plan, x, y + shift, z)));
            }
            case "arch_desert" -> {
                ArchDesertField.ColumnPlan plan = fields.arch().planColumn(x, z, List.of());
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return; // foreign ridge/mountain geometry, keep its own material instead of painting border soil on top
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    ArchDesertChunkGenerator.blockState(fields.arch().terrainMaterial(plan, x, y + shift, z)));
            }
            case "tundra" -> {
                TundraField.ColumnPlan plan = fields.tundra().planColumn(x, z, List.of(), List.of());
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return; // foreign ridge/mountain geometry, keep its own material instead of painting border soil on top
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    TundraChunkGenerator.blockState(fields.tundra().terrainMaterial(plan, x, y + shift, z)));
            }
            case "swamp" -> {
                SwampField.ColumnPlan plan = fields.swamp().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return; // foreign geometry, keep its own material instead of painting border soil on top
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    SwampChunkGenerator.blockState(fields.swamp().terrainMaterial(plan, x, y + shift, z)));
            }
            case "extinct_volcano" -> {
                VolcanoField.ColumnPlan plan = fields.volcano().planColumn(x, z);
                int shift = plan.topSolid() - top;
                if (Math.abs(shift) > 3) {
                    return; // foreign geometry, keep its own material instead of painting border rock on top
                }
                this.applySurfaceLayer(chunk, sections, lx, lz, top, y ->
                    VolcanoChunkGenerator.blockState(fields.volcano().terrainMaterial(plan, x, y + shift, z)));
            }
            default -> {
            }
        }
    }

    private void applySurfaceLayer(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz, int top,
                                   java.util.function.IntFunction<BlockState> stateAtY) {
        for (int d = 0; d <= 5; d++) {
            int y = top - d;
            if (y <= RedwoodsField.MIN_Y) {
                break;
            }
            BlockState existing = getSectionState(chunk, sections, lx, y, lz);
            if (d > 0 && !isSubsurfaceBlock(existing)) {
                break;
            }
            BlockState target = stateAtY.apply(y);
            if (target == null || target.isAir() || target.is(Blocks.WATER) || target.is(Blocks.LAVA)) {
                if (d == 0) {
                    return;
                }
                break;
            }
            if (!existing.equals(target)) {
                setSectionState(chunk, sections, lx, y, lz, target);
            }
        }
    }

    private SurfaceFields createSurfaceFields(long seed) {
        return new SurfaceFields(
            new ArchDesertField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new LayeredPlateauField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new PlainsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new MountainsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new FlowerCaveField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new FloatingIslandsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new RedwoodsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new TundraField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new SwampField(seed, AllModBiomesBiomeSource.REGION_BLOCKS),
            new VolcanoField(seed, AllModBiomesBiomeSource.REGION_BLOCKS));
    }

    private static boolean isKnownBiomePath(String path) {
        return path.equals("redwoods") || path.equals("layered_plateau_desert")
            || path.equals("arch_desert") || path.equals("tundra") || path.equals("swamp")
            || path.equals("extinct_volcano") || path.equals("plains")
            || path.equals("plains_grove") || path.equals("plains_highlands")
            || path.equals("mountains") || path.equals("flower_cave")
            || path.equals("floating_islands") || path.equals("sea");
    }

    private static boolean isSurfaceBlock(BlockState state) {
        return isSoilBlock(state) || isSandFamily(state) || state.is(Blocks.CLAY)
            || state.is(Blocks.GRAVEL) || state.is(Blocks.TUFF)
            || state.is(Blocks.BASALT) || state.is(Blocks.BLACKSTONE) || state.is(Blocks.SMOOTH_BASALT)
            || state.is(Blocks.POLISHED_BLACKSTONE) || state.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
            || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.OBSIDIAN) || state.is(Blocks.DEEPSLATE)
            || state.is(Blocks.CALCITE) || state.is(Blocks.DRIPSTONE_BLOCK)
            || state.is(Blocks.STONE) || state.is(Blocks.ANDESITE) || state.is(Blocks.GRANITE)
            || state.is(Blocks.COBBLESTONE) || state.is(Blocks.MOSSY_COBBLESTONE);
    }

    private static boolean isSubsurfaceBlock(BlockState state) {
        return isSoilBlock(state) || isSandFamily(state) || isRockFill(state);
    }

    private static boolean isSoilBlock(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.MOSS_BLOCK)
            || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.DIRT)
            || state.is(Blocks.MUD) || state.is(Blocks.SOUL_SOIL) || state.is(Blocks.SNOW_BLOCK)
            || state.is(Blocks.SNOW);
    }

    private static boolean isSandFamily(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND)
            || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE)
            || state.is(Blocks.SMOOTH_SANDSTONE) || state.is(Blocks.CUT_SANDSTONE)
            || state.is(Blocks.SMOOTH_RED_SANDSTONE) || state.is(Blocks.CUT_RED_SANDSTONE);
    }

    private static boolean isRockFill(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.TUFF) || state.is(Blocks.DEEPSLATE)
            || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(Blocks.MUD)
            || state.is(Blocks.ANDESITE) || state.is(Blocks.MOSSY_COBBLESTONE)
            || state.is(Blocks.BASALT) || state.is(Blocks.BLACKSTONE) || state.is(Blocks.SMOOTH_BASALT)
            || state.is(Blocks.POLISHED_BLACKSTONE) || state.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
            || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.OBSIDIAN) || state.is(Blocks.CALCITE)
            || state.is(Blocks.DRIPSTONE_BLOCK) || state.is(Blocks.SOUL_SOIL);
    }
    private static BlockState getSectionState(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return Blocks.AIR.defaultBlockState();
        }
        return sections[chunk.getSectionIndex(y)].getBlockState(lx, SectionPos.sectionRelative(y), lz);
    }

    private static void setSectionState(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz,
                                        BlockState state) {
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        sections[chunk.getSectionIndex(y)].setBlockState(lx, SectionPos.sectionRelative(y), lz, state, false);
    }
    private boolean intersectsTundraRidge(long seed, int minX, int minZ, int maxX, int maxZ) {
        TundraField field = this.tundraFields.computeIfAbsent(seed,
            s -> new TundraField(s, AllModBiomesBiomeSource.REGION_BLOCKS));
        if (field.ridgesNear(minX, minZ, maxX, maxZ).isEmpty()) {
            return false;
        }
        // Ridges fade to zero outside/at the smooth low-frequency Tundra weight, so a non-Tundra chunk only needs
        // the Tundra delegate if it intersects a ridge bbox AND a 5x5 sample has Tundra lowFrequency weight > 0
        // (jagged border pockets). This keeps Redwoods/desert chunks on their own delegates and preserves local
        // vegetation, rivers and decor instead of routing huge foreign areas to Tundra.
        int count = BiomeBorderField.biomeCount();
        int tundraIdx = BiomeBorderField.tundraIndex();
        if (count <= 1 || tundraIdx < 0 || tundraIdx >= count) {
            return true;
        }
        double[] weights = new double[4];
        for (int ix = 0; ix < 5; ix++) {
            double px = minX + 0.5 + ix * (maxX - minX) / 4.0;
            for (int iz = 0; iz < 5; iz++) {
                double pz = minZ + 0.5 + iz * (maxZ - minZ) / 4.0;
                BiomeBorderField.lowSpecialWeights(px, pz, RedwoodsField.BORDER_WARP_FLAT,
                    RedwoodsField.BORDER_BLEND, weights);
                if (weights[1] > 0.0) {
                    return true;
                }
            }
        }
        return false;
    }

    private RiverField createRiverField(long seed) {
        ArchDesertField arch = new ArchDesertField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        RedwoodsField forest = new RedwoodsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        TundraField tundra = new TundraField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        SwampField swamp = new SwampField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        MountainsField mountains = new MountainsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        FlowerCaveField flowerCave = new FlowerCaveField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        FloatingIslandsField islands = new FloatingIslandsField(seed, AllModBiomesBiomeSource.REGION_BLOCKS);
        RiverField.TerrainHeight terrain = (x, z) -> {
            String path = this.biomePathAtBlock(x, z);
            if (path.equals("redwoods")) {
                return forest.baseHeight(x, z);
            }
            if (path.equals("tundra")) {
                return tundra.baseHeight(x, z);
            }
            if (path.equals("swamp")) {
                return swamp.baseHeight(x, z);
            }
            if (path.equals("mountains")) {
                return mountains.baseHeight(x, z);
            }
            if (path.equals("flower_cave")) {
                return flowerCave.baseHeight(x, z);
            }
            if (path.equals("floating_islands") || path.equals("sea")) {
                return islands.baseHeight(x, z);
            }
            if (path.equals("extinct_volcano")) {
                return arch.baseHeight(x, z);
            }
            if (path.equals("oasis")) {
                return arch.baseHeight(x, z);
            }
            return arch.baseHeight(x, z);
        };
        RiverField.Density density = (x, z) -> {
            String path = this.biomePathAtBlock(x, z);
            if (path.equals("redwoods")) {
                return 1.0;
            }
            if (path.equals("tundra")) {
                return 0.65;
            }
            if (path.equals("swamp")) {
                return 0.45;
            }
            if (path.equals("extinct_volcano")) {
                return 0.0;
            }
            if (path.equals("plains")) {
                return 0.55;
            }
            if (path.equals("mountains")) {
                return 0.22;
            }
            if (path.equals("flower_cave")) {
                return 0.35;
            }
            if (path.equals("floating_islands") || path.equals("sea")) {
                return 0.0;
            }
            if (path.equals("oasis")) {
                return 0.0;
            }
            return 0.25;
        };
        return new RiverField(seed, terrain, density);
    }

    private static String canonicalBiomePath(String path) {
        if (path.equals("plains_grove") || path.equals("plains_highlands")) {
            return "plains";
        }
        if (path.equals("redwoods_flat") || path.equals("redwoods_highlands") || path.equals("redwoods_forest")) {
            return "redwoods";
        }
        return path;
    }

    private String biomePathAtBlockSmooth(int blockX, int blockZ) {
        if (this.biomeSource instanceof AllModBiomesBiomeSource all) {
            return canonicalBiomePath(all.biomeAtBlockSmooth(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse(""));
        }
        if (this.biomeSource instanceof AnchorBiomeSource anchor) {
            return canonicalBiomePath(anchor.biomeAtBlockSmooth(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse(""));
        }
        return "arch_desert";
    }
    private String biomePathAtBlock(int blockX, int blockZ) {
        if (this.biomeSource instanceof AllModBiomesBiomeSource all) {
            return canonicalBiomePath(all.biomeAtBlock(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse(""));
        }
        if (this.biomeSource instanceof AnchorBiomeSource anchor) {
            return canonicalBiomePath(anchor.biomeAtBlock(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse(""));
        }
        return "arch_desert";
    }

    private String biomePathAtLow(int blockX, int blockZ) {
        if (this.biomeSource instanceof AllModBiomesBiomeSource all) {
            return all.biomeAtBlockLow(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse("");
        }
        if (this.biomeSource instanceof AnchorBiomeSource anchor) {
            return anchor.biomeAtBlockLow(blockX, blockZ).unwrapKey()
                .map(key -> key.identifier().getPath()).orElse("");
        }
        return "arch_desert";
    }

    private String biomePathAt(int blockX, int blockZ, RandomState randomState) {
        Holder<Biome> biome;
        if (this.biomeSource instanceof AllModBiomesBiomeSource all) {
            biome = all.biomeAtBlock(blockX, blockZ);
        } else if (this.biomeSource instanceof AnchorBiomeSource anchor) {
            biome = anchor.biomeAtBlock(blockX, blockZ);
        } else {
            NoiseBiomeResolver resolver = this.biomeSource.createResolver(
                randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED));
            biome = resolver.getNoiseBiome(QuartPos.fromBlock(blockX), QuartPos.fromBlock(64),
                QuartPos.fromBlock(blockZ));
        }
        return canonicalBiomePath(biome.unwrapKey().map(key -> key.identifier().getPath()).orElse(""));
    }

    @Override
    public int getSeaLevel() {
        return org.daylight.sonariaworld.common.worldgen.ArchDesertField.SEA_LEVEL;
    }

    @Override
    public int getMinY() {
        return org.daylight.sonariaworld.common.worldgen.ArchDesertField.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return org.daylight.sonariaworld.common.worldgen.ArchDesertField.GEN_DEPTH;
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
        addFact.accept("Sonaria generator", "combined all-mod-biomes (" + biomePathAt(feetPos.getX(), feetPos.getZ(), randomState)
            + ")");
    }
}
