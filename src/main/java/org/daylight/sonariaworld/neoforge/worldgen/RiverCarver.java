package org.daylight.sonariaworld.neoforge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;
import org.daylight.sonariaworld.common.worldgen.RiverField;

import java.util.ArrayDeque;

/**
 * Applies the shared analytic {@link RiverField} to an already terrain-filled chunk. Used by the Redwoods generator
 * and by the combined all-biomes generator so rivers run continuously across biome borders.
 */
public final class RiverCarver {
    public enum BankStyle {
        FOREST,
        DESERT,
        TUNDRA,
        SWAMP
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState WATER_FLOW_1 = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1);
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState RED_SAND = Blocks.RED_SAND.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState ROOTED_DIRT = Blocks.ROOTED_DIRT.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState SNOW_BLOCK = Blocks.SNOW_BLOCK.defaultBlockState();
    private static final BlockState STONE_BRIDGE = Blocks.STONE.defaultBlockState();
    private static final BlockState MOSSY_BRIDGE = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState ANDESITE_BRIDGE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState SANDSTONE_BRIDGE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState SMOOTH_SANDSTONE_BRIDGE = Blocks.SMOOTH_SANDSTONE.defaultBlockState();

    private RiverCarver() {
    }

    private static final int SAMPLE_MARGIN = 2;

    /** Optional column protection (e.g. volcano cones/hollows) so shared rivers continue across the rest of a chunk. */
    public interface ColumnProtector {
        boolean protect(int x, int z);
    }

    public static void carveChunk(ChunkAccess chunk, RiverField rivers, BankStyle style) {
        carveChunk(chunk, rivers, style, null);
    }

    public static void carveChunk(ChunkAccess chunk, RiverField rivers, BankStyle style, ColumnProtector protector) {
        long seed = rivers.seed();
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        int dim = 16 + SAMPLE_MARGIN * 2;
        RiverField.ColumnSample[][] grid = new RiverField.ColumnSample[dim][dim];
        for (int gx = 0; gx < dim; gx++) {
            int x = minX + gx - SAMPLE_MARGIN;
            for (int gz = 0; gz < dim; gz++) {
                int z = minZ + gz - SAMPLE_MARGIN;
                grid[gx][gz] = rivers.sample(x, z);
            }
        }
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    RiverField.ColumnSample sample = grid[lx + SAMPLE_MARGIN][lz + SAMPLE_MARGIN];
                    if (sample == null) {
                        continue;
                    }
                    boolean isProtected = protector != null && protector.protect(x, z);
                    int nearWater = sample.mode() == RiverField.Mode.BANK || isProtected
                        ? maxNearWaterY(grid, lx + SAMPLE_MARGIN, lz + SAMPLE_MARGIN, 2) : Integer.MIN_VALUE;
                    if (isProtected) {
                        protectColumn(chunk, sections, lx, lz, x, z, sample, seed, style, nearWater);
                    } else {
                        applyColumn(chunk, sections, lx, lz, x, z, sample, seed, style, nearWater);
                    }
                }
            }
            applyHeightTransitionStates(chunk, sections, grid, minX, minZ, protector);
            if (style == BankStyle.FOREST || style == BankStyle.TUNDRA || style == BankStyle.SWAMP) {
                placeRiparianPlants(chunk, sections, rivers, minX, minZ, maxX, maxZ, protector);
            }
            for (RiverField.RiverBridge bridge : rivers.bridgesNear(minX, minZ, maxX, maxZ)) {
                placeBridge(chunk, sections, bridge, minX, minZ, maxX, maxZ, seed, style, protector);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /**
     * Protected column (volcano cone/hollow/ridge/entrance): never carve water or reshape terrain, but make sure a
     * solid lip exists when neighbouring carved water would otherwise spill into this column.
     */
    private static void protectColumn(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz,
                                      int x, int z, RiverField.ColumnSample sample, long seed, BankStyle style,
                                      int maxNearWaterY) {
        int need = Integer.MIN_VALUE;
        if (sample.mode() == RiverField.Mode.CHANNEL) {
            need = Math.max(need, sample.waterY());
        }
        if (sample.mode() == RiverField.Mode.CHANNEL || sample.mode() == RiverField.Mode.BANK) {
            if (maxNearWaterY != Integer.MIN_VALUE) {
                need = Math.max(need, maxNearWaterY);
            }
        }
        if (need == Integer.MIN_VALUE) {
            return;
        }
        int highest = highestNonAir(chunk, sections, lx, lz);
        int solidTop = highestSolid(chunk, sections, lx, lz, highest);
        if (highest > solidTop) {
            // This protected column already holds water/lava above its solid ground (pond, spring, waterfall sheet or
            // interior pool). Never plug an existing water body with a containment lip.
            return;
        }
        if (solidTop < need) {
            for (int y = solidTop + 1; y <= need; y++) {
                set(chunk, sections, lx, y, lz, bankFillBlock(style, x, y, z));
            }
        }
    }

    /** Highest neighbouring water-surface Y around a bank column (so banks contain adjacent higher water). */
    private static int maxNearWaterY(RiverField.ColumnSample[][] grid, int gx, int gz, int radius) {
        int max = Integer.MIN_VALUE;
        int dim = grid.length;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int nx = gx + dx;
                int nz = gz + dz;
                if (nx < 0 || nz < 0 || nx >= dim || nz >= dim) {
                    continue;
                }
                RiverField.ColumnSample s = grid[nx][nz];
                if (s != null && s.mode() == RiverField.Mode.CHANNEL) {
                    max = Math.max(max, s.waterY());
                }
            }
        }
        return max;
    }

    /**
     * Rivers follow terrain, so adjacent water columns can step down by 1 block (waterY high -> low). A source block
     * at the higher level must not see air at the same Y above the lower column; otherwise the game updates water
     * later. This pass pre-bakes the vanilla post-update states for every transition layer, including corners:
     * cells touched by exactly one higher source become flowing water (block LEVEL 1, fluid amount 7); cells touched
     * by two or more higher sources become sources (vanilla source conversion) and cascade to their neighbours.
     * Banks next to higher water are raised by applyColumn/bank containment, so no lip water hangs over land.
     */
    private static void applyHeightTransitionStates(ChunkAccess chunk, LevelChunkSection[] sections,
                                                    RiverField.ColumnSample[][] grid, int minX, int minZ,
                                                    ColumnProtector protector) {
        int dim = grid.length;
        int minWaterY = Integer.MAX_VALUE;
        int maxWaterY = Integer.MIN_VALUE;
        for (int gx = 0; gx < dim; gx++) {
            for (int gz = 0; gz < dim; gz++) {
                RiverField.ColumnSample s = grid[gx][gz];
                if (s != null && s.mode() == RiverField.Mode.CHANNEL) {
                    minWaterY = Math.min(minWaterY, s.waterY());
                    maxWaterY = Math.max(maxWaterY, s.waterY());
                }
            }
        }
        if (minWaterY == Integer.MAX_VALUE) {
            return;
        }
        for (int y = minWaterY + 1; y <= maxWaterY; y++) {
            boolean[][] source = new boolean[dim][dim];
            boolean[][] candidate = new boolean[dim][dim];
            for (int gx = 0; gx < dim; gx++) {
                for (int gz = 0; gz < dim; gz++) {
                    RiverField.ColumnSample s = grid[gx][gz];
                    if (s == null || s.mode() != RiverField.Mode.CHANNEL) {
                        continue;
                    }
                    if (protector != null && protector.protect(minX + gx - SAMPLE_MARGIN, minZ + gz - SAMPLE_MARGIN)) {
                        continue;
                    }
                    if (s.waterY() >= y) {
                        source[gx][gz] = true;
                    } else {
                        candidate[gx][gz] = true;
                    }
                }
            }
            int[][] sourceNeighbors = new int[dim][dim];
            boolean[][] converted = new boolean[dim][dim];
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            for (int gx = 0; gx < dim; gx++) {
                for (int gz = 0; gz < dim; gz++) {
                    if (!candidate[gx][gz]) {
                        continue;
                    }
                    int count = 0;
                    if (gx > 0 && source[gx - 1][gz]) count++;
                    if (gx + 1 < dim && source[gx + 1][gz]) count++;
                    if (gz > 0 && source[gx][gz - 1]) count++;
                    if (gz + 1 < dim && source[gx][gz + 1]) count++;
                    sourceNeighbors[gx][gz] = count;
                    if (count >= 2) {
                        converted[gx][gz] = true;
                        queue.add(gz * dim + gx);
                    }
                }
            }
            while (!queue.isEmpty()) {
                int cur = queue.poll();
                int gx = cur % dim;
                int gz = cur / dim;
                int[] dxs = {1, -1, 0, 0};
                int[] dzs = {0, 0, 1, -1};
                for (int d = 0; d < 4; d++) {
                    int nx = gx + dxs[d];
                    int nz = gz + dzs[d];
                    if (nx < 0 || nz < 0 || nx >= dim || nz >= dim || !candidate[nx][nz]) {
                        continue;
                    }
                    sourceNeighbors[nx][nz]++;
                    if (sourceNeighbors[nx][nz] >= 2 && !converted[nx][nz]) {
                        converted[nx][nz] = true;
                        queue.add(nz * dim + nx);
                    }
                }
            }
            for (int lx = 0; lx < 16; lx++) {
                int gx = lx + SAMPLE_MARGIN;
                for (int lz = 0; lz < 16; lz++) {
                    int gz = lz + SAMPLE_MARGIN;
                    if (sourceNeighbors[gx][gz] <= 0) {
                        continue;
                    }
                    if (protector != null && protector.protect(minX + lx, minZ + lz)) {
                        continue;
                    }
                    RiverField.ColumnSample s = grid[gx][gz];
                    if (s == null || s.mode() != RiverField.Mode.CHANNEL || s.waterY() >= y) {
                        continue;
                    }
                    if (!get(chunk, sections, lx, y - 1, lz).is(Blocks.WATER)
                        || !get(chunk, sections, lx, y, lz).isAir()) {
                        continue;
                    }
                    set(chunk, sections, lx, y, lz, converted[gx][gz] ? WATER : WATER_FLOW_1);
                }
            }
        }
    }
    private static void applyColumn(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz,
                                    int x, int z, RiverField.ColumnSample sample, long seed, BankStyle style,
                                    int maxNearWaterY) {
        int highest = highestNonAir(chunk, sections, lx, lz);
        int solidTop = highestSolid(chunk, sections, lx, lz, highest);
        switch (sample.mode()) {
            case CHANNEL -> {
                int bedY = sample.bedY();
                int waterY = sample.waterY();
                int clearTo = Math.max(highest, Math.max(bedY, waterY));
                for (int y = bedY + 1; y <= clearTo; y++) {
                    set(chunk, sections, lx, y, lz, AIR);
                }
                // Support the new bed down to real solid below it, not to the highest overhang/shelf in the column.
                int floorBelow = highestSolidAtOrBelow(chunk, sections, lx, lz, bedY - 2);
                for (int y = Math.max(MIN_Y, floorBelow + 1); y <= bedY - 1; y++) {
                    set(chunk, sections, lx, y, lz,
                        style == BankStyle.DESERT ? SANDSTONE : (style == BankStyle.SWAMP ? MUD : DIRT));
                }
                set(chunk, sections, lx, bedY - 1, lz, bedSubBlock(seed, x, z, bedY - 1, style));
                set(chunk, sections, lx, bedY, lz, bedBlock(seed, x, z, style));
                for (int y = bedY + 1; y <= waterY; y++) {
                    set(chunk, sections, lx, y, lz, WATER);
                }
            }
            case ISLAND -> {
                int bedY = sample.bedY();
                int islandTop = sample.islandTop();
                int clearTo = Math.max(highest, islandTop);
                for (int y = islandTop + 1; y <= clearTo; y++) {
                    set(chunk, sections, lx, y, lz, AIR);
                }
                // Connect the island column continuously down to solid terrain (overhang/cave gaps must not float).
                int floorBelow = highestSolidAtOrBelow(chunk, sections, lx, lz, bedY - 1);
                for (int y = Math.max(MIN_Y, floorBelow + 1); y < bedY; y++) {
                    set(chunk, sections, lx, y, lz,
                        style == BankStyle.DESERT ? SANDSTONE : (style == BankStyle.SWAMP ? MUD : DIRT));
                }
                for (int y = bedY; y <= islandTop; y++) {
                    set(chunk, sections, lx, y, lz, islandFillBlock(style, x, y, z, islandTop));
                }
            }
            case BANK -> {
                int waterY = sample.waterY();
                int shoreY = waterY;
                double factor = sample.bankFactor();
                int targetTop;
                if (solidTop < shoreY) {
                    // Low shore: a 1-block containment lip at the water edge that then descends smoothly to the natural
                    // terrain height by factor=1 (old formula kept raising the outer bank above waterY, creating a
                    // raised dirt shelf with a vertical cliff at its outer edge).
                    double lipTop = shoreY + 1.0;
                    int blended = (int) Math.round(lipTop + (solidTop - lipTop) * factor);
                    targetTop = Math.max(shoreY, blended);
                } else {
                    targetTop = (int) Math.round(shoreY + (solidTop - shoreY) * factor);
                }
                if (maxNearWaterY > targetTop) {
                    // Higher adjacent channel water: keep a containment lip near the water and fade it into the
                    // natural bank toward the outer slope instead of holding a flat raised shelf.
                    double fade = Math.max(0.0, 1.0 - factor);
                    targetTop = Math.max(targetTop, (int) Math.round(targetTop + (maxNearWaterY - targetTop) * fade));
                }
                int clearTo = Math.max(highest, Math.max(solidTop, targetTop));
                if (targetTop > solidTop) {
                    for (int y = solidTop + 1; y <= targetTop; y++) {
                        set(chunk, sections, lx, y, lz, bankFillBlock(style, x, y, z));
                    }
                } else {
                    // Overhang/shelf columns can have air underneath solidTop. Never place the bank top into that void:
                    // if the gap below targetTop is deep, drop the bank surface to the grounded floor instead.
                    int support = highestSolidAtOrBelow(chunk, sections, lx, lz, targetTop - 1);
                    if ((targetTop - 1) - support > 3) {
                        targetTop = Math.max(MIN_Y, support);
                    }
                    for (int y = targetTop + 1; y <= clearTo; y++) {
                        set(chunk, sections, lx, y, lz, AIR);
                    }
                    int supportAfter = highestSolidAtOrBelow(chunk, sections, lx, lz, targetTop - 1);
                    for (int y = Math.max(MIN_Y, supportAfter + 1); y <= targetTop - 1; y++) {
                        set(chunk, sections, lx, y, lz, bankFillBlock(style, x, y, z));
                    }
                }
                BlockState top = factor < 0.30 ? shoreBlock(seed, x, z, style) : bankTopBlock(style, x, z);
                set(chunk, sections, lx, targetTop, lz, top);
            }
            default -> {
            }
        }
    }

    private static final int MIN_Y = RedwoodsField.MIN_Y;

    private static int highestNonAir(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz) {
        for (int y = RedwoodsField.MAX_Y; y >= MIN_Y; y--) {
            if (!get(chunk, sections, lx, y, lz).isAir()) {
                return y;
            }
        }
        return MIN_Y;
    }

    private static int highestSolidAtOrBelow(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz,
                                             int fromY) {
        int start = Math.min(fromY, RedwoodsField.MAX_Y);
        for (int y = start; y >= MIN_Y; y--) {
            BlockState state = get(chunk, sections, lx, y, lz);
            if (!state.isAir() && !state.is(Blocks.WATER) && !state.is(Blocks.LAVA)) {
                return y;
            }
        }
        return MIN_Y - 1;
    }
    private static int highestSolid(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz, int from) {
        for (int y = from; y >= MIN_Y; y--) {
            BlockState state = get(chunk, sections, lx, y, lz);
            if (!state.isAir() && !state.is(Blocks.WATER) && !state.is(Blocks.LAVA)) {
                return y;
            }
        }
        return MIN_Y;
    }

    private static BlockState bedBlock(long seed, int x, int z, BankStyle style) {
        long h = mix(seed ^ 0x51A7EEDL, x, z, 0L);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (style == BankStyle.FOREST) {
            if (roll < 0.42) {
                return GRAVEL;
            }
            if (roll < 0.54) {
                return CLAY;
            }
            if (roll < 0.76) {
                return COARSE_DIRT;
            }
            if (roll < 0.92) {
                return DIRT;
            }
            return SAND;
        }
        if (style == BankStyle.TUNDRA) {
            if (roll < 0.42) {
                return GRAVEL;
            }
            if (roll < 0.60) {
                return STONE_BRIDGE;
            }
            if (roll < 0.72) {
                return CLAY;
            }
            if (roll < 0.90) {
                return COARSE_DIRT;
            }
            return DIRT;
        }
        if (style == BankStyle.SWAMP) {
            if (roll < 0.44) {
                return MUD;
            }
            if (roll < 0.66) {
                return CLAY;
            }
            if (roll < 0.82) {
                return GRAVEL;
            }
            if (roll < 0.92) {
                return COARSE_DIRT;
            }
            return ROOTED_DIRT;
        }
        if (roll < 0.68) {
            return SAND;
        }
        if (roll < 0.90) {
            return GRAVEL;
        }
        return CLAY;
    }

    private static BlockState bedSubBlock(long seed, int x, int z, int y, BankStyle style) {
        long h = mix(seed ^ 0x51A7EEDL, x, z, y);
        if (style == BankStyle.SWAMP) {
            int pick = (int) ((h >>> 11) & 3L);
            return pick <= 1 ? MUD : (pick == 2 ? CLAY : GRAVEL);
        }
        return ((h >>> 11) & 1L) == 0L ? GRAVEL : (style == BankStyle.DESERT ? SANDSTONE : DIRT);
    }

    private static BlockState islandFillBlock(BankStyle style, int x, int y, int z, int topY) {
        if (y == topY) {
            return topSurfaceBlock(style, x, z);
        }
        if (y >= topY - 2) {
            if (style == BankStyle.DESERT) {
                return SAND;
            }
            if (style == BankStyle.SWAMP) {
                return ((x + y + z) & 1) == 0 ? MUD : DIRT;
            }
            return DIRT;
        }
        return style == BankStyle.DESERT ? SANDSTONE : STONE;
    }

    private static BlockState bankFillBlock(BankStyle style, int x, int y, int z) {
        long h = mix(0xBA4C6F11L, x, y, z);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (style == BankStyle.FOREST) {
            if (roll < 0.09) {
                return GRAVEL;
            }
            if (roll < 0.12) {
                return MOSSY_BRIDGE;
            }
            return DIRT;
        }
        if (style == BankStyle.TUNDRA) {
            if (roll < 0.18) {
                return GRAVEL;
            }
            if (roll < 0.26) {
                return STONE_BRIDGE;
            }
            if (roll < 0.56) {
                return COARSE_DIRT;
            }
            return DIRT;
        }
        if (style == BankStyle.SWAMP) {
            if (roll < 0.28) {
                return MUD;
            }
            if (roll < 0.42) {
                return CLAY;
            }
            if (roll < 0.55) {
                return GRAVEL;
            }
            if (roll < 0.67) {
                return ROOTED_DIRT;
            }
            if (roll < 0.74) {
                return MOSSY_BRIDGE;
            }
            return DIRT;
        }
        if (roll < 0.18) {
            return SANDSTONE;
        }
        if (roll < 0.22) {
            return GRAVEL;
        }
        return SAND;
    }

    private static BlockState shoreBlock(long seed, int x, int z, BankStyle style) {
        long h = mix(seed ^ 0x0BAA4C0L, x, z, 0L);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (style == BankStyle.FOREST) {
            if (roll < 0.26) {
                return DIRT;
            }
            if (roll < 0.50) {
                return COARSE_DIRT;
            }
            if (roll < 0.64) {
                return MOSS;
            }
            if (roll < 0.76) {
                return PODZOL;
            }
            if (roll < 0.92) {
                return GRAVEL;
            }
            if (roll < 0.96) {
                return CLAY;
            }
            return SAND;
        }
        if (style == BankStyle.TUNDRA) {
            if (roll < 0.36) {
                return GRAVEL;
            }
            if (roll < 0.46) {
                return STONE_BRIDGE;
            }
            if (roll < 0.70) {
                return COARSE_DIRT;
            }
            if (roll < 0.86) {
                return MOSS;
            }
            if (roll < 0.94) {
                return PODZOL;
            }
            return SNOW_BLOCK;
        }
        if (style == BankStyle.SWAMP) {
            if (roll < 0.34) {
                return MUD;
            }
            if (roll < 0.52) {
                return CLAY;
            }
            if (roll < 0.68) {
                return GRAVEL;
            }
            if (roll < 0.82) {
                return MOSS;
            }
            if (roll < 0.92) {
                return ROOTED_DIRT;
            }
            return TUFF;
        }
        if (roll < 0.62) {
            return SAND;
        }
        if (roll < 0.88) {
            return GRAVEL;
        }
        return SANDSTONE;
    }

    private static BlockState bankTopBlock(BankStyle style, int x, int z) {
        if (style == BankStyle.DESERT) {
            return SAND;
        }
        long h = mix(0x7EED5L, x, z, 0L);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (style == BankStyle.TUNDRA) {
            if (roll < 0.26) {
                return GRASS;
            }
            if (roll < 0.54) {
                return MOSS;
            }
            if (roll < 0.76) {
                return PODZOL;
            }
            if (roll < 0.90) {
                return COARSE_DIRT;
            }
            return SNOW_BLOCK;
        }
        if (style == BankStyle.SWAMP) {
            if (roll < 0.40) {
                return MOSS;
            }
            if (roll < 0.65) {
                return GRASS;
            }
            if (roll < 0.80) {
                return PODZOL;
            }
            if (roll < 0.90) {
                return ROOTED_DIRT;
            }
            return MUD;
        }
        if (roll < 0.48) {
            return GRASS;
        }
        if (roll < 0.72) {
            return PODZOL;
        }
        if (roll < 0.88) {
            return MOSS;
        }
        return COARSE_DIRT;
    }

    private static BlockState topSurfaceBlock(BankStyle style, int x, int z) {
        return bankTopBlock(style, x, z);
    }

    private static void placeRiparianPlants(ChunkAccess chunk, LevelChunkSection[] sections, RiverField rivers,
                                            int minX, int minZ, int maxX, int maxZ, ColumnProtector protector) {
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                if (protector != null && protector.protect(x, z)) {
                    continue;
                }
                RiverField.ColumnSample sample = rivers.sample(x, z);
                if (sample == null || sample.mode() != RiverField.Mode.CHANNEL) {
                    continue;
                }
                long h = mix(0x5EA6A55L, x, z, 0L);
                double roll = (h >>> 11) * 0x1.0p-53;
                int topWater = sample.waterY();
                if (get(chunk, sections, lx, topWater, lz).is(Blocks.WATER)) {
                    int bottom = Math.max(RedwoodsField.MIN_Y + 1, sample.bedY() + 1);
                    if (roll < 0.045 && topWater - bottom >= 1
                        && get(chunk, sections, lx, bottom, lz).is(Blocks.WATER)) {
                        BlockState below = get(chunk, sections, lx, bottom - 1, lz);
                        if (!below.isAir() && !below.is(Blocks.WATER)) {
                            set(chunk, sections, lx, bottom, lz, Blocks.SEAGRASS.defaultBlockState());
                        }
                    } else if (roll < 0.085 && get(chunk, sections, lx, topWater + 1, lz).isAir()) {
                        // Keep lily pads away from the deepest middle of large lakes? sparse everywhere is fine.
                        set(chunk, sections, lx, topWater + 1, lz, Blocks.LILY_PAD.defaultBlockState());
                    }
                }
            }
        }
    }

    private static void placeBridge(ChunkAccess chunk, LevelChunkSection[] sections, RiverField.RiverBridge bridge,
                                    int minX, int minZ, int maxX, int maxZ, long seed, BankStyle style,
                                    ColumnProtector protector) {
        int fromX = Math.max(minX, (int) Math.floor(bridge.minX));
        int toX = Math.min(maxX, (int) Math.ceil(bridge.maxX));
        int fromZ = Math.max(minZ, (int) Math.floor(bridge.minZ));
        int toZ = Math.min(maxZ, (int) Math.ceil(bridge.maxZ));
        int fromY = Math.max(RedwoodsField.MIN_Y, (int) Math.floor(bridge.minY));
        int toY = Math.min(RedwoodsField.MAX_Y, (int) Math.ceil(bridge.maxY));
        for (int x = fromX; x <= toX; x++) {
            int lx = x - minX;
            for (int z = fromZ; z <= toZ; z++) {
                int lz = z - minZ;
                if (protector != null && protector.protect(x, z)) {
                    continue;
                }
                for (int y = fromY; y <= toY; y++) {
                    if (!bridge.contains(x + 0.5, y + 0.5, z + 0.5)) {
                        continue;
                    }
                    BlockState existing = get(chunk, sections, lx, y, lz);
                    if (!existing.isAir() && !existing.is(Blocks.WATER)) {
                        continue;
                    }
                    set(chunk, sections, lx, y, lz, bridgeBlock(seed, x, y, z, style));
                }
            }
        }
    }

    private static BlockState bridgeBlock(long seed, int x, int y, int z, BankStyle style) {
        long h = mix(seed ^ 0xB21D6E57L, x, y, z);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (style == BankStyle.FOREST) {
            if (roll < 0.20) {
                return GRASS;
            }
            if (roll < 0.36) {
                return MOSS;
            }
            if (roll < 0.50) {
                return PODZOL;
            }
            if (roll < 0.64) {
                return COARSE_DIRT;
            }
            if (roll < 0.76) {
                return GRAVEL;
            }
            if (roll < 0.86) {
                return DIRT;
            }
            if (roll < 0.94) {
                return MOSSY_BRIDGE;
            }
            return STONE_BRIDGE;
        }
        if (style == BankStyle.TUNDRA) {
            if (roll < 0.20) {
                return GRASS;
            }
            if (roll < 0.42) {
                return MOSS;
            }
            if (roll < 0.58) {
                return PODZOL;
            }
            if (roll < 0.72) {
                return COARSE_DIRT;
            }
            if (roll < 0.84) {
                return GRAVEL;
            }
            if (roll < 0.92) {
                return STONE_BRIDGE;
            }
            return SNOW_BLOCK;
        }
        if (style == BankStyle.SWAMP) {
            if (roll < 0.24) {
                return MOSS;
            }
            if (roll < 0.40) {
                return GRASS;
            }
            if (roll < 0.54) {
                return PODZOL;
            }
            if (roll < 0.68) {
                return ROOTED_DIRT;
            }
            if (roll < 0.80) {
                return COARSE_DIRT;
            }
            if (roll < 0.90) {
                return MUD;
            }
            if (roll < 0.96) {
                return MOSSY_BRIDGE;
            }
            return STONE_BRIDGE;
        }
        if (roll < 0.38) {
            return SAND;
        }
        if (roll < 0.56) {
            return RED_SAND;
        }
        if (roll < 0.76) {
            return SANDSTONE_BRIDGE;
        }
        if (roll < 0.88) {
            return SMOOTH_SANDSTONE_BRIDGE;
        }
        if (roll < 0.95) {
            return GRAVEL;
        }
        return STONE_BRIDGE;
    }

    private static BlockState get(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return AIR;
        }
        LevelChunkSection section = sections[chunk.getSectionIndex(y)];
        return section.getBlockState(lx, SectionPos.sectionRelative(y), lz);
    }

    private static void set(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz, BlockState state) {
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        LevelChunkSection section = sections[chunk.getSectionIndex(y)];
        section.setBlockState(lx, SectionPos.sectionRelative(y), lz, state, false);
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
}
