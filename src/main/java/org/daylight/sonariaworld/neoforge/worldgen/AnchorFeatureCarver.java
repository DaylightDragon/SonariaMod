package org.daylight.sonariaworld.neoforge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.daylight.sonariaworld.common.worldgen.AnchorLayout;
import org.daylight.sonariaworld.common.worldgen.AnchorWaterPlan;
import org.daylight.sonariaworld.common.worldgen.BiomeBorderField;
import org.daylight.sonariaworld.common.worldgen.CombinedTerrainHeight;
import org.daylight.sonariaworld.common.worldgen.FloatingIslandsField;
import org.daylight.sonariaworld.common.worldgen.RedwoodsField;


/**
 * Guaranteed anchored water features for the circular anchor world: two hand-anchored lakes and a central river
 * running from the inner sea inlet to the outer ocean. Carved after the biome delegates/rivers and before the border
 * surface override, protecting tall landmark rock (mountains/plateaus/formations) and sea columns.
 */
public final class AnchorFeatureCarver {
    private static final int SEA_LEVEL = FloatingIslandsField.WATER_Y;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState RED_SAND = Blocks.RED_SAND.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState COARSE = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState SNOW = Blocks.SNOW_BLOCK.defaultBlockState();

    private AnchorFeatureCarver() {
    }

    private enum Pal { DESERT, LUSH, SWAMP, TUNDRA, MOUNTAIN, VOLCANO }

    public static void carveChunk(ChunkAccess chunk, long seed, int minX, int minZ) {
        AnchorLayout layout = BiomeBorderField.anchorLayout();
        if (layout == null) {
            return;
        }
        int maxX = minX + 15, maxZ = minZ + 15;
        AnchorWaterPlan.RiverPlan river = AnchorWaterPlan.river(seed, layout);
        boolean riverNear = maxX + 16 >= river.minX() && minX - 16 <= river.maxX()
            && maxZ + 16 >= river.minZ() && minZ - 16 <= river.maxZ();
        AnchorLayout.LakeAnchor[] lakes = layout.lakes();
        boolean lakeNear = false;
        for (int li = 1; li < lakes.length; li++) {
            AnchorLayout.LakeAnchor lake = lakes[li];
            double reachX = lake.rx() + 18.0, reachZ = lake.rz() + 18.0;
            if (maxX + 1 >= lake.x() - reachX && minX <= lake.x() + reachX
                && maxZ + 1 >= lake.z() - reachZ && minZ <= lake.z() + reachZ) {
                lakeNear = true;
                break;
            }
        }
        if (!riverNear && !lakeNear) {
            return;
        }
        ChunkPos pos = chunk.getPos();
        if (pos.getMinBlockX() != minX || pos.getMinBlockZ() != minZ) {
            minX = pos.getMinBlockX();
            minZ = pos.getMinBlockZ();
        }
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
        try {
            if (lakeNear) {
                for (int li = 1; li < lakes.length; li++) {
                    carveLake(chunk, sections, lakes[li], seed, minX, minZ);
                }
            }
            if (riverNear) {
                carveRiver(chunk, sections, river, seed, minX, minZ);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Lake carving
    // ---------------------------------------------------------------------------------------------

    private static void carveLake(ChunkAccess chunk, LevelChunkSection[] sections, AnchorLayout.LakeAnchor lake,
                                  long seed, int minX, int minZ) {
        double rx = lake.rx(), rz = lake.rz();
        // Water level follows the average natural rim rather than the centre dune: the lake sits flush with its
        // surrounding terrain and never becomes a perched bowl above distant low ground.
        double centerX = lake.x(), centerZ = lake.z();
        int centerTop = (int) Math.floor(CombinedTerrainHeight.height(seed, (int) Math.floor(centerX),
            (int) Math.floor(centerZ)));
        double rimSum = 0.0;
        int rimN = 0;
        for (int i = 0; i < 24; i++) {
            double a = i * (Math.PI * 2.0 / 24.0);
            int sx = (int) Math.floor(centerX + Math.cos(a) * rx * 1.28);
            int sz = (int) Math.floor(centerZ + Math.sin(a) * rz * 1.28);
            rimSum += CombinedTerrainHeight.height(seed, sx, sz);
            rimN++;
        }
        double rimAvg = rimSum / rimN;
        int waterY = Math.min(centerTop - 1, (int) Math.floor(rimAvg) - 1);
        double phase = (Math.floor(lake.x()) * 0.73 + Math.floor(lake.z()) * 1.17
            + (seed & 0xFFFFL) * 0.013) % (Math.PI * 2.0);
        // Outward blend extends to ~1.85 lake radii so the sandy shore fades smoothly into dunes/hollows instead of
        // ending in a raised ring or a cliff.
        double reachX = rx * 1.90 + 4.0;
        double reachZ = rz * 1.90 + 4.0;
        int iMinX = Math.max(minX, (int) Math.floor(centerX - reachX));
        int iMaxX = Math.min(minX + 15, (int) Math.ceil(centerX + reachX));
        int iMinZ = Math.max(minZ, (int) Math.floor(centerZ - reachZ));
        int iMaxZ = Math.min(minZ + 15, (int) Math.ceil(centerZ + reachZ));
        for (int x = iMinX; x <= iMaxX; x++) {
            int lx = x - minX;
            for (int z = iMinZ; z <= iMaxZ; z++) {
                int lz = z - minZ;
                double dx = (x + 0.5 - centerX) / rx;
                double dz = (z + 0.5 - centerZ) / rz;
                // Organic multi-lobe shoreline instead of a perfect ellipse.
                double theta = Math.atan2(dz, dx);
                double lobe = 1.0 + 0.11 * Math.sin(3.0 * theta + phase)
                    + 0.065 * Math.sin(5.0 * theta + phase * 1.7)
                    + 0.04 * Math.sin(8.0 * theta + phase * 2.3);
                double s = Math.sqrt(dx * dx + dz * dz) / Math.max(0.70, lobe);
                if (s >= 1.85) {
                    continue;
                }
                if (FloatingIslandsField.combinedWaterLevel(seed, x, z) != Integer.MIN_VALUE) {
                    continue;
                }
                int top = highestSolid(chunk, sections, lx, lz);
                if (top < 0) {
                    continue;
                }
                double natural = CombinedTerrainHeight.height(seed, x, z);
                if (top > natural + 5.0) {
                    continue; // keep landmark rock/plateau/mountain formations intact
                }
                Pal pal = paletteAt(x, z);
                if (s < 1.0) {
                    // Lake basin: water reaches its deepest in the middle, 1 block deep at the shoreline.
                    double q = 1.0 - s;
                    int depth = 1 + (int) Math.round(4.6 * Math.pow(q, 0.78));
                    int bedY = waterY - depth;
                    int clearTop = Math.max(top, waterY) + 3;
                    for (int y = bedY + 1; y <= clearTop; y++) {
                        if (y <= waterY) {
                            set(chunk, sections, lx, y, lz, WATER);
                        } else {
                            set(chunk, sections, lx, y, lz, AIR);
                        }
                    }
                    int support = Math.min(top, bedY);
                    for (int y = support + 1; y <= bedY; y++) {
                        set(chunk, sections, lx, y, lz, fillBlock(pal, x, y, z));
                    }
                    set(chunk, sections, lx, bedY, lz, bedBlock(pal, x, bedY, z));
                    if (bedY - 1 > RedwoodsField.MIN_Y) {
                        set(chunk, sections, lx, bedY - 1, lz, bedBlock(pal, x, bedY - 1, z));
                    }
                    chunk.markPosForPostProcessing(new BlockPos(x, waterY, z));
                } else {
                    // Flush sandy shore at water level blending smoothly into the natural terrain over a wide apron.
                    double t = Math.max(0.0, Math.min(1.0, (s - 1.0) / 0.85));
                    t = t * t * (3.0 - 2.0 * t);
                    int naturalTop = (int) Math.floor(natural);
                    int targetTop = (int) Math.round(waterY * (1.0 - t) + naturalTop * t);
                    if (s < 1.06 && targetTop > waterY) {
                        targetTop = waterY;
                    }
                    int clearTop = Math.max(top, targetTop) + 3;
                    for (int y = targetTop + 1; y <= clearTop; y++) {
                        set(chunk, sections, lx, y, lz, AIR);
                    }
                    if (targetTop > top) {
                        BlockState fill = fillBlock(pal, x, targetTop, z);
                        for (int y = top + 1; y <= targetTop - 1; y++) {
                            set(chunk, sections, lx, y, lz, fill);
                        }
                    }
                    BlockState topState = t < 0.58 ? shoreBlock(pal, x, targetTop, z)
                        : localTopBlock(pal, x, targetTop, z);
                    set(chunk, sections, lx, targetTop, lz, topState);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // River carving
    // ---------------------------------------------------------------------------------------------

    private static void carveRiver(ChunkAccess chunk, LevelChunkSection[] sections, AnchorWaterPlan.RiverPlan river,
                                   long seed, int minX, int minZ) {
        double[] xs = river.xs(), zs = river.zs(), wy = river.waterY(), hw = river.halfWidth();
        int n = xs.length;
        for (int lx = 0; lx < 16; lx++) {
            int x = minX + lx;
            if (x < river.minX() || x > river.maxX()) {
                continue;
            }
            for (int lz = 0; lz < 16; lz++) {
                int z = minZ + lz;
                if (z < river.minZ() || z > river.maxZ()) {
                    continue;
                }
                if (n <= 0) {
                    continue;
                }
                double bestD2 = Double.MAX_VALUE;
                double bestWater = wy[0];
                double bestHalf = hw[0];
                if (n == 1) {
                    double dx = x + 0.5 - xs[0];
                    double dz = z + 0.5 - zs[0];
                    bestD2 = dx * dx + dz * dz;
                } else {
                    // Distance to the continuous polyline (not discrete samples) with interpolated width/water
                    // level, so the channel is unbroken even at sharp bends and in compact worlds.
                    for (int i = 0; i + 1 < n; i++) {
                        double ax = xs[i], az = zs[i];
                        double vx = xs[i + 1] - ax, vz = zs[i + 1] - az;
                        double len2 = vx * vx + vz * vz;
                        double t = len2 < 1.0e-9 ? 0.0 : ((x + 0.5 - ax) * vx + (z + 0.5 - az) * vz) / len2;
                        t = Math.max(0.0, Math.min(1.0, t));
                        double qx = ax + vx * t, qz = az + vz * t;
                        double dx = x + 0.5 - qx, dz = z + 0.5 - qz;
                        double d2 = dx * dx + dz * dz;
                        if (d2 < bestD2) {
                            bestD2 = d2;
                            bestWater = wy[i] + (wy[i + 1] - wy[i]) * t;
                            bestHalf = hw[i] + (hw[i + 1] - hw[i]) * t;
                        }
                    }
                }
                double dist = Math.sqrt(bestD2);
                double half = bestHalf;
                if (dist >= half + 5.2) {
                    continue;
                }
                int centerWater = (int) Math.floor(bestWater);
                if (FloatingIslandsField.combinedWaterLevel(seed, x, z) != Integer.MIN_VALUE) {
                    continue;
                }
                int top = highestSolid(chunk, sections, lx, lz);
                if (top < 0) {
                    continue;
                }
                double natural = CombinedTerrainHeight.height(seed, x, z);
                if (top > natural + 5.0) {
                    continue;
                }
                Pal pal = paletteAt(x, z);
                if (dist < half) {
                    double q = 1.0 - dist / half;
                    int depth = 1 + (int) Math.round(1.6 + 1.6 * q);
                    int bedY = centerWater - depth;
                    int clearTop = Math.max(top, centerWater) + 3;
                    for (int y = bedY + 1; y <= clearTop; y++) {
                        if (y <= centerWater) {
                            set(chunk, sections, lx, y, lz, WATER);
                            if (y == centerWater) {
                                chunk.markPosForPostProcessing(new BlockPos(x, y, z));
                            }
                        } else {
                            set(chunk, sections, lx, y, lz, AIR);
                        }
                    }
                    int support = Math.min(top, bedY);
                    for (int y = support + 1; y <= bedY; y++) {
                        set(chunk, sections, lx, y, lz, fillBlock(pal, x, y, z));
                    }
                    set(chunk, sections, lx, bedY, lz, bedBlock(pal, x, bedY, z));
                } else {
                    double t = (dist - half) / 5.2;
                    t = t * t * (3.0 - 2.0 * t);
                    int innerTop = centerWater + 1;
                    int targetTop = top >= innerTop
                        ? (int) Math.round(innerTop + (top - innerTop) * t)
                        : (int) Math.round(innerTop + 2.0 * t);
                    int clearTop = Math.max(top, Math.max(centerWater, targetTop)) + 3;
                    for (int y = targetTop + 1; y <= clearTop; y++) {
                        set(chunk, sections, lx, y, lz, AIR);
                    }
                    if (targetTop > top) {
                        BlockState fill = fillBlock(pal, x, targetTop, z);
                        for (int y = top + 1; y <= targetTop - 1; y++) {
                            set(chunk, sections, lx, y, lz, fill);
                        }
                    }
                    BlockState topState = t < 0.45 ? shoreBlock(pal, x, targetTop, z)
                        : localTopBlock(pal, x, targetTop, z);
                    set(chunk, sections, lx, targetTop, lz, topState);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Palettes
    // ---------------------------------------------------------------------------------------------

    private static Pal paletteAt(int x, int z) {
        int idx = BiomeBorderField.biomeIndexAt(x + 0.5, z + 0.5, 512, BiomeBorderField.biomeCount());
        if (idx == BiomeBorderField.archIndex() || idx == BiomeBorderField.layeredIndex()) return Pal.DESERT;
        if (idx == BiomeBorderField.volcanoIndex()) return Pal.VOLCANO;
        if (idx == BiomeBorderField.swampIndex()) return Pal.SWAMP;
        if (idx == BiomeBorderField.tundraIndex()) return Pal.TUNDRA;
        if (idx == BiomeBorderField.mountainsIndex()) return Pal.MOUNTAIN;
        return Pal.LUSH;
    }

    private static int hash(int x, int z, int salt) {
        int h = x * 0x9E3779B9 ^ z * 0x85EBCA6B ^ salt * 0xC2B2AE35;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return h & 1023;
    }

    private static BlockState bedBlock(Pal pal, int x, int y, int z) {
        int r = hash(x, z, y) % 10;
        return switch (pal) {
            case DESERT -> r < 6 ? SAND : (r < 8 ? CLAY : GRAVEL);
            case LUSH -> r < 4 ? GRAVEL : (r < 7 ? SAND : (r < 9 ? CLAY : DIRT));
            case SWAMP -> r < 5 ? MUD : (r < 8 ? CLAY : GRAVEL);
            case TUNDRA -> r < 4 ? GRAVEL : (r < 7 ? STONE : CLAY);
            case MOUNTAIN -> r < 5 ? STONE : (r < 8 ? GRAVEL : SAND);
            case VOLCANO -> r < 5 ? BLACKSTONE : (r < 8 ? TUFF : GRAVEL);
        };
    }

    private static BlockState fillBlock(Pal pal, int x, int y, int z) {
        int r = hash(x, z, y * 7 + 3) % 10;
        return switch (pal) {
            case DESERT -> r < 7 ? SAND : STONE;
            case LUSH -> r < 5 ? DIRT : (r < 8 ? GRAVEL : STONE);
            case SWAMP -> r < 5 ? MUD : (r < 8 ? CLAY : DIRT);
            case TUNDRA -> r < 5 ? GRAVEL : (r < 8 ? STONE : DIRT);
            case MOUNTAIN -> r < 6 ? STONE : GRAVEL;
            case VOLCANO -> r < 5 ? BLACKSTONE : (r < 8 ? TUFF : GRAVEL);
        };
    }

    private static BlockState shoreBlock(Pal pal, int x, int y, int z) {
        int r = hash(x, z, y * 5 + 1) % 10;
        return switch (pal) {
            case DESERT -> r < 8 ? SAND : GRAVEL;
            case LUSH -> r < 4 ? SAND : (r < 7 ? GRAVEL : (r < 9 ? GRASS : COARSE));
            case SWAMP -> r < 5 ? MUD : (r < 8 ? CLAY : GRASS);
            case TUNDRA -> r < 4 ? GRAVEL : (r < 7 ? STONE : COARSE);
            case MOUNTAIN -> r < 5 ? GRAVEL : (r < 8 ? STONE : GRASS);
            case VOLCANO -> r < 5 ? BLACKSTONE : (r < 8 ? TUFF : GRAVEL);
        };
    }

    private static BlockState localTopBlock(Pal pal, int x, int y, int z) {
        int r = hash(x, z, y * 3 + 9) % 10;
        return switch (pal) {
            case DESERT -> r < 7 ? SAND : RED_SAND;
            case LUSH -> r < 4 ? GRASS : (r < 6 ? PODZOL : (r < 8 ? MOSS : COARSE));
            case SWAMP -> r < 4 ? GRASS : (r < 7 ? MOSS : MUD);
            case TUNDRA -> r < 4 ? GRASS : (r < 7 ? PODZOL : (r < 9 ? COARSE : SNOW));
            case MOUNTAIN -> r < 4 ? GRASS : (r < 7 ? MOSS : (r < 9 ? PODZOL : STONE));
            case VOLCANO -> r < 4 ? TUFF : (r < 7 ? BLACKSTONE : (r < 9 ? GRASS : PODZOL));
        };
    }

    // ---------------------------------------------------------------------------------------------
    // Section access
    // ---------------------------------------------------------------------------------------------

    private static int highestSolid(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int lz) {
        for (int y = RedwoodsField.MAX_Y; y > RedwoodsField.MIN_Y; y--) {
            BlockState s = get(chunk, sections, lx, y, lz);
            if (!s.isAir() && !s.is(Blocks.WATER) && !s.is(Blocks.LAVA)) {
                return y;
            }
        }
        return -1;
    }

    private static BlockState get(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz) {
        if (chunk.isOutsideBuildHeight(y)) {
            return AIR;
        }
        return sections[chunk.getSectionIndex(y)].getBlockState(lx, SectionPos.sectionRelative(y), lz);
    }

    private static void set(ChunkAccess chunk, LevelChunkSection[] sections, int lx, int y, int lz, BlockState state) {
        if (chunk.isOutsideBuildHeight(y)) {
            return;
        }
        sections[chunk.getSectionIndex(y)].setBlockState(lx, SectionPos.sectionRelative(y), lz, state, false);
    }
}
