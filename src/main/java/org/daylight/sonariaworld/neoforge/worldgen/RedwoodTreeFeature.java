package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Tall conifer / redwood tree built only from vanilla blocks. Trunks use bark-sided mangrove wood (mangrove log ends
 * showed red ring patterns that read as fruit from a distance); crowns are built from
 * radial drooping leaf boughs around a central core instead of flat cone discs, with visible log branches in lower
 * tiers. Some trees are giant 2x2-trunk redwoods with their true 2x2 crown centre and broad crowns.
 */
public record RedwoodTreeFeature() implements Feature {
    public static final MapCodec<RedwoodTreeFeature> CODEC = MapCodec.unit(RedwoodTreeFeature::new);

    private static final BlockState LOG = Blocks.MANGROVE_WOOD.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState LEAF = Blocks.SPRUCE_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);

    @Override
    public MapCodec<RedwoodTreeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!isForestGround(level.getBlockState(origin.below())) || !level.getBlockState(origin).isAir()) {
            return false;
        }
        boolean giant = random.nextDouble() < 0.34;
        if (giant) {
            for (int ox = 0; ox <= 1; ox++) {
                for (int oz = 0; oz <= 1; oz++) {
                    BlockPos base = origin.offset(ox, 0, oz);
                    if (!isForestGround(level.getBlockState(base.below())) || !level.getBlockState(base).isAir()) {
                        return false;
                    }
                }
            }
        }
        int height = giant ? 27 + random.nextInt(12) : 16 + random.nextInt(11);
        for (int y = 0; y < height; y++) {
            if (giant) {
                for (int ox = 0; ox <= 1; ox++) {
                    for (int oz = 0; oz <= 1; oz++) {
                        if (!canOverwriteForTrunk(level.getBlockState(origin.offset(ox, y, oz)))) {
                            return false;
                        }
                    }
                }
            } else if (!canOverwriteForTrunk(level.getBlockState(origin.above(y)))) {
                return false;
            }
        }

        if (giant) {
            for (int y = 0; y < height; y++) {
                for (int ox = 0; ox <= 1; ox++) {
                    for (int oz = 0; oz <= 1; oz++) {
                        level.setBlock(origin.offset(ox, y, oz), LOG, Block.UPDATE_CLIENTS);
                    }
                }
            }
            placeRoot(level, origin.offset(-1, 0, 0));
            placeRoot(level, origin.offset(2, 0, 1));
            placeRoot(level, origin.offset(0, 0, 2));
            placeRoot(level, origin.offset(1, 0, -1));
        } else {
            for (int y = 0; y < height; y++) {
                level.setBlock(origin.above(y), LOG, Block.UPDATE_CLIENTS);
            }
        }

        double centerX = origin.getX() + (giant ? 1.0 : 0.5);
        double centerZ = origin.getZ() + (giant ? 1.0 : 0.5);
        int topY = origin.getY() + height;
        int canopyBase = origin.getY() + Math.max(5, (int) Math.round(height * (giant ? 0.40 : 0.36)));
        double maxRadius = giant ? 8.6 + random.nextDouble() * 1.6 : 4.5 + random.nextDouble() * 1.2;
        int tiers = (giant ? 6 : 5) + random.nextInt(2);

        for (int tier = 0; tier < tiers; tier++) {
            double frac = tier / (double) (tiers - 1);
            int tierY = (int) Math.round(canopyBase + (topY - canopyBase) * Math.pow(frac, 0.92));
            if (tier > 0 && tier < tiers - 1) {
                tierY += random.nextInt(3) - 1;
            }
            double baseR = maxRadius * Math.pow(1.0 - frac, 0.86) + (giant ? 1.0 : 0.65);
            if (frac > 0.88) {
                baseR *= 0.42;
            } else if (frac > 0.76) {
                baseR *= 0.66;
            }
            double coreR = Math.max(0.8, baseR * 0.44);
            int boughs = (giant ? 6 : 4) + random.nextInt(giant ? 3 : 2);
            if (frac > 0.78) {
                boughs = Math.max(2, (int) Math.round(boughs * 0.65));
            }
            double[] angles = new double[boughs];
            double[] lengths = new double[boughs];
            double[] droops = new double[boughs];
            double[] widths = new double[boughs];
            double startAngle = random.nextDouble() * Math.PI * 2.0;
            for (int b = 0; b < boughs; b++) {
                double stepAngle = Math.PI * 2.0 / boughs;
                angles[b] = startAngle + b * stepAngle + (random.nextDouble() - 0.5) * stepAngle * 0.55;
                lengths[b] = baseR * (0.82 + random.nextDouble() * 0.34) * (frac > 0.76 ? 0.74 : 1.0);
                droops[b] = (frac < 0.90 ? 1.0 + random.nextDouble() * 2.1 : 0.55 + random.nextDouble() * 0.7)
                    * (giant ? 1.12 : 0.86);
                widths[b] = Math.max(1.05, lengths[b] * (0.22 + random.nextDouble() * 0.08));
            }

            // Visible branch logs only in the lower/middle crown; no floating log tables above the canopy.
            if (frac < 0.66) {
                for (int b = 0; b < boughs; b++) {
                    if (random.nextDouble() > 0.72) {
                        continue;
                    }
                    int logLen = Math.max(1, (int) Math.round(lengths[b] * 0.62));
                    double dx = Math.cos(angles[b]);
                    double dz = Math.sin(angles[b]);
                    Direction.Axis axis = Math.abs(dx) >= Math.abs(dz) ? Direction.Axis.X : Direction.Axis.Z;
                    for (int step = 1; step <= logLen; step++) {
                        double t = step / (double) logLen;
                        int wx = (int) Math.floor(centerX + dx * step);
                        int wz = (int) Math.floor(centerZ + dz * step);
                        int wy = tierY - (int) Math.round(droops[b] * 0.30 * t * t);
                        BlockPos bp = new BlockPos(wx, wy, wz);
                        BlockState existing = level.getBlockState(bp);
                        if (existing.isAir() || isLeaf(existing)) {
                            level.setBlock(bp, LOG.setValue(RotatedPillarBlock.AXIS, axis), Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }

            int maxR = (int) Math.ceil(baseR * 1.20 + 1.0);
            for (int dx = -maxR; dx <= maxR; dx++) {
                for (int dz = -maxR; dz <= maxR; dz++) {
                    double px = origin.getX() + dx + 0.5;
                    double pz = origin.getZ() + dz + 0.5;
                    double ddx = px - centerX;
                    double ddz = pz - centerZ;
                    double d = Math.sqrt(ddx * ddx + ddz * ddz);
                    if (d > baseR * 1.20 + 0.9) {
                        continue;
                    }
                    double theta = Math.atan2(ddz, ddx);
                    double coreEdge = coreR * (1.0 + 0.12 * Math.sin(3.0 * theta + tier * 1.7 + startAngle));
                    if (d <= coreEdge) {
                        placeLeaf(level, new BlockPos(origin.getX() + dx, tierY, origin.getZ() + dz));
                        if (frac < 0.84 && d <= coreEdge * 0.80) {
                            placeLeaf(level, new BlockPos(origin.getX() + dx, tierY + 1, origin.getZ() + dz));
                        }
                        continue;
                    }
                    if (d < coreR * 0.45) {
                        continue;
                    }
                    // Radial boughs with drooping tips and tapering lateral leaf width.
                    for (int b = 0; b < boughs; b++) {
                        double diff = theta - angles[b];
                        while (diff > Math.PI) {
                            diff -= Math.PI * 2.0;
                        }
                        while (diff < -Math.PI) {
                            diff += Math.PI * 2.0;
                        }
                        double cosDiff = Math.cos(diff);
                        if (cosDiff <= 0.05) {
                            continue;
                        }
                        double proj = d * cosDiff;
                        if (proj < coreR * 0.40 || proj > lengths[b]) {
                            continue;
                        }
                        double lateral = Math.abs(d * Math.sin(diff));
                        double t = proj / lengths[b];
                        double boughWidth = Math.max(1.05, widths[b] * (1.06 - 0.58 * t));
                        if (lateral > boughWidth) {
                            continue;
                        }
                        int yBase = (int) Math.floor(tierY - droops[b] * t * t);
                        placeLeaf(level, new BlockPos(origin.getX() + dx, yBase, origin.getZ() + dz));
                        if (t < 0.64 || lateral < boughWidth * 0.52) {
                            placeLeaf(level, new BlockPos(origin.getX() + dx, yBase + 1, origin.getZ() + dz));
                        }
                        break;
                    }
                }
            }
        }

        // Pointed leafy spires. Giant 2x2 redwoods get an irregular multi-peaked fork instead of one flat cap.
        int spireX = origin.getX() + (giant ? 1 : 0);
        int spireZ = origin.getZ() + (giant ? 1 : 0);
        if (giant) {
            placeLeafSpire(level, spireX, topY - 3, spireZ, 2.35 + random.nextDouble() * 0.45, 5 + random.nextInt(3));
            int peaks = 2 + random.nextInt(2);
            double peakAngle = random.nextDouble() * Math.PI * 2.0;
            for (int p = 0; p < peaks; p++) {
                double angle = peakAngle + p * (Math.PI * 2.0 / peaks) + (random.nextDouble() - 0.5) * 0.9;
                double dist = 2.0 + random.nextDouble() * 2.0;
                int px = (int) Math.floor(centerX + Math.cos(angle) * dist);
                int pz = (int) Math.floor(centerZ + Math.sin(angle) * dist);
                int peakTop = topY - 1 + random.nextInt(4);
                int peakHeight = 3 + random.nextInt(3);
                placeLeafSpire(level, px, peakTop - peakHeight, pz, 1.55 + random.nextDouble() * 0.65, peakHeight);
            }
        } else {
            placeLeafSpire(level, spireX, topY - 1, spireZ, 1.45 + random.nextDouble() * 0.35, 3 + random.nextInt(2));
        }
        return true;
    }

    private static void placeLeafSpire(WorldGenLevel level, int centerX, int baseY, int centerZ,
                                       double baseRadius, int height) {
        for (int i = 0; i <= height; i++) {
            double t = i / (double) Math.max(1, height);
            double r = Math.max(0.38, baseRadius * (1.0 - 0.82 * t));
            int ir = (int) Math.ceil(r);
            int y = baseY + i;
            for (int dx = -ir; dx <= ir; dx++) {
                for (int dz = -ir; dz <= ir; dz++) {
                    if (dx * dx + dz * dz <= r * r + 0.35) {
                        placeLeaf(level, new BlockPos(centerX + dx, y, centerZ + dz));
                    }
                }
            }
        }
    }

    private static void placeRoot(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || isLeaf(state)) {
            level.setBlock(pos, LOG, Block.UPDATE_CLIENTS);
        }
    }

    private static void placeLeaf(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            level.setBlock(pos, LEAF, Block.UPDATE_CLIENTS);
        }
    }

    private static boolean canOverwriteForTrunk(BlockState state) {
        return state.isAir() || isLeaf(state);
    }

    private static boolean isLeaf(BlockState state) {
        return state.is(Blocks.SPRUCE_LEAVES) || state.is(Blocks.DARK_OAK_LEAVES)
            || state.is(Blocks.AZALEA_LEAVES) || state.is(Blocks.FLOWERING_AZALEA_LEAVES)
            || state.is(Blocks.JUNGLE_LEAVES);
    }

    static boolean isForestGround(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.COARSE_DIRT)
            || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.DIRT);
    }
}
