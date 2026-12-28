package org.daylight.sonariaworld.neoforge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;
import org.daylight.sonariaworld.common.worldgen.RiverField;

/**
 * Applies the shared analytic {@link RiverField} to an already terrain-filled chunk. Used by the Redwoods generator
 * and by the combined all-biomes generator so rivers run continuously across biome borders.
 */
public final class RiverCarver {
    public enum BankStyle {
        FOREST,
        DESERT
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState STONE_BRIDGE = Blocks.STONE.defaultBlockState();
    private static final BlockState MOSSY_BRIDGE = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState ANDESITE_BRIDGE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState SANDSTONE_BRIDGE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState SMOOTH_SANDSTONE_BRIDGE = Blocks.SMOOTH_SANDSTONE.defaultBlockState();

    private RiverCarver() {
    }

    public static void carveChunk(ChunkAccess chunk, RiverField rivers, BankStyle style) {
        long seed = rivers.seed();
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        int maxX = minX + 15;
        int maxZ = minZ + 15;
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            for (int lx = 0; lx < 16; lx++) {
                int x = minX + lx;
                for (int lz = 0; lz < 16; lz++) {
                    int z = minZ + lz;
                    RiverField.ColumnSample sample = rivers.sample(x, z);
                    if (sample == null) {
                        continue;
                    }
                    applyColumn(chunk, sections, lx, lz, x, z, sample, seed, style);
                }
            }
            if (style == BankStyle.FOREST) {
                placeRiparianPlants(chunk, sections, rivers, minX, minZ, maxX, maxZ);
            }
            for (RiverField.RiverBridge bridge : rivers.bridgesNear(minX, minZ, maxX, maxZ)) {
                placeBridge(chunk, sections, bridge, minX, minZ, maxX, maxZ, seed, style);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    private static void applyColumn(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz,
                                    int x, int z, RiverField.ColumnSample sample, long seed, BankStyle style) {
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
                if (solidTop < bedY - 2) {
                    for (int y = solidTop + 1; y <= bedY - 1; y++) {
                        set(chunk, sections, lx, y, lz, style == BankStyle.FOREST ? DIRT : SANDSTONE);
                    }
                }
                set(chunk, sections, lx, bedY - 1, lz, bedSubBlock(seed, x, z, bedY - 1, style));
                set(chunk, sections, lx, bedY, lz, bedBlock(seed, x, z, style));
                for (int y = bedY + 1; y <= waterY; y++) {
                    set(chunk, sections, lx, y, lz, WATER);
                }
                if (clearTo > waterY) {
                    // already cleared to air above the water surface
                }
            }
            case ISLAND -> {
                int bedY = sample.bedY();
                int islandTop = sample.islandTop();
                int clearTo = Math.max(highest, islandTop);
                for (int y = islandTop + 1; y <= clearTo; y++) {
                    set(chunk, sections, lx, y, lz, AIR);
                }
                for (int y = Math.max(MIN_Y, solidTop + 1); y < bedY; y++) {
                    set(chunk, sections, lx, y, lz, style == BankStyle.FOREST ? DIRT : SANDSTONE);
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
                    targetTop = shoreY + (int) Math.round(factor * 1.5);
                } else {
                    targetTop = shoreY + (int) Math.round((solidTop - shoreY) * factor);
                }
                if (targetTop > solidTop) {
                    for (int y = solidTop + 1; y <= targetTop; y++) {
                        set(chunk, sections, lx, y, lz, bankFillBlock(style, x, y, z));
                    }
                } else if (targetTop < solidTop) {
                    int clearTo = Math.max(highest, solidTop);
                    for (int y = targetTop + 1; y <= clearTo; y++) {
                        set(chunk, sections, lx, y, lz, AIR);
                    }
                }
                BlockState top;
                if (factor < 0.30) {
                    top = shoreBlock(seed, x, z, style);
                } else if (targetTop <= solidTop + 1 && solidTop >= shoreY) {
                    top = bankTopBlock(style, x, z);
                } else {
                    top = bankTopBlock(style, x, z);
                }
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
                return SAND;
            }
            if (roll < 0.72) {
                return GRAVEL;
            }
            if (roll < 0.90) {
                return CLAY;
            }
            return MUD;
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
        return ((h >>> 11) & 1L) == 0L ? GRAVEL : (style == BankStyle.FOREST ? DIRT : SANDSTONE);
    }

    private static BlockState islandFillBlock(BankStyle style, int x, int y, int z, int topY) {
        if (y == topY) {
            return topSurfaceBlock(style, x, z);
        }
        if (y >= topY - 2) {
            return style == BankStyle.FOREST ? DIRT : SAND;
        }
        return style == BankStyle.FOREST ? STONE : SANDSTONE;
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
        if (roll < 0.62) {
            return SAND;
        }
        if (roll < 0.88) {
            return GRAVEL;
        }
        return style == BankStyle.FOREST ? CLAY : SANDSTONE;
    }

    private static BlockState bankTopBlock(BankStyle style, int x, int z) {
        if (style == BankStyle.DESERT) {
            return SAND;
        }
        long h = mix(0x7EED5L, x, z, 0L);
        double roll = (h >>> 11) * 0x1.0p-53;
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
                                            int minX, int minZ, int maxX, int maxZ) {
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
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
                                    int minX, int minZ, int maxX, int maxZ, long seed, BankStyle style) {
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
            if (roll < 0.45) {
                return STONE_BRIDGE;
            }
            if (roll < 0.75) {
                return MOSSY_BRIDGE;
            }
            return ANDESITE_BRIDGE;
        }
        if (roll < 0.55) {
            return SANDSTONE_BRIDGE;
        }
        if (roll < 0.80) {
            return SMOOTH_SANDSTONE_BRIDGE;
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
