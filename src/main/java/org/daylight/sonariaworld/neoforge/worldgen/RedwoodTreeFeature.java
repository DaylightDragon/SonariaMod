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
 * Tall conifer / redwood tree built only from vanilla blocks. Trunks use reddish mangrove logs; canopies are layered
 * persistent spruce-leaf cones. Some trees are giant 2x2-trunk redwoods with broad tiered crowns, the rest are slimmer
 * single-trunk conifers. Only placed on forest ground (grass/podzol/moss/dirt variants) so ponds and bare rock stay
 * clear.
 */
public record RedwoodTreeFeature() implements Feature {
    public static final MapCodec<RedwoodTreeFeature> CODEC = MapCodec.unit(RedwoodTreeFeature::new);

    private static final BlockState LOG = Blocks.MANGROVE_LOG.defaultBlockState()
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
        // Require a clear trunk column (leaves from a neighbouring tree may be overwritten).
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

        // Trunks.
        if (giant) {
            for (int y = 0; y < height; y++) {
                for (int ox = 0; ox <= 1; ox++) {
                    for (int oz = 0; oz <= 1; oz++) {
                        level.setBlock(origin.offset(ox, y, oz), LOG, Block.UPDATE_CLIENTS);
                    }
                }
            }
            // Small root flare at the base corners.
            placeRoot(level, origin.offset(-1, 0, 0));
            placeRoot(level, origin.offset(2, 0, 1));
            placeRoot(level, origin.offset(0, 0, 2));
            placeRoot(level, origin.offset(1, 0, -1));
        } else {
            for (int y = 0; y < height; y++) {
                level.setBlock(origin.above(y), LOG, Block.UPDATE_CLIENTS);
            }
        }

        // Ragged, multi-tiered redwood crown. Giant 2x2 trees get their true 2x2 centre and a noticeably wider,
        // fuller crown; every tier has irregular lobes, small upward cones, branch logs and drooping leaf skirts
        // so the canopy does not read as a single flat cone from below.
        double centerX = origin.getX() + (giant ? 1.0 : 0.5);
        double centerZ = origin.getZ() + (giant ? 1.0 : 0.5);
        int topY = origin.getY() + height;
        int canopyBase = origin.getY() + Math.max(4, (int) Math.round(height * (giant ? 0.40 : 0.36)));
        double maxRadius = giant ? 8.2 + random.nextDouble() * 1.8 : 4.1 + random.nextDouble() * 1.1;
        int tiers = (giant ? 7 : 5) + random.nextInt(giant ? 3 : 2);
        for (int tier = 0; tier < tiers; tier++) {
            double frac = tier / (double) (tiers - 1);
            int tierY = (int) Math.round(canopyBase + (topY + 1 - canopyBase) * Math.pow(frac, 0.92));
            if (tier > 0 && tier < tiers - 1) {
                tierY += random.nextInt(3) - 1;
            }
            double layerRadius = maxRadius * (1.0 - 0.88 * frac) + (giant ? 1.15 : 0.65);
            double phase1 = random.nextDouble() * Math.PI * 2.0;
            double phase2 = random.nextDouble() * Math.PI * 2.0;
            double phaseDroop = random.nextDouble() * Math.PI * 2.0;
            double lobeAmp1 = 0.10 + random.nextDouble() * 0.11 + (giant ? 0.03 : 0.0);
            double lobeAmp2 = 0.05 + random.nextDouble() * 0.08;
            int layers = frac < 0.58 ? (giant ? 3 : 2) : 1;
            int maxR = (int) Math.ceil(layerRadius * (1.0 + lobeAmp1 + lobeAmp2) + 2.0);
            // Short horizontal branch logs give the crown interior visible structure from below.
            if (frac < (giant ? 0.86 : 0.78)) {
                int branches = giant ? 3 + random.nextInt(2) : 2 + random.nextInt(2);
                for (int b = 0; b < branches; b++) {
                    double a = random.nextDouble() * Math.PI * 2.0;
                    double bx = Math.cos(a);
                    double bz = Math.sin(a);
                    int len = Math.max(2, (int) Math.round(layerRadius * (0.48 + random.nextDouble() * 0.28)));
                    for (int step = 1; step <= len; step++) {
                        int wx = (int) Math.floor(centerX + bx * step);
                        int wz = (int) Math.floor(centerZ + bz * step);
                        BlockPos bp = new BlockPos(wx, tierY - 1 + (step == len && random.nextBoolean() ? 1 : 0), wz);
                        BlockState existing = level.getBlockState(bp);
                        if (existing.isAir() || isLeaf(existing)) {
                            Direction.Axis axis = Math.abs(bx) >= Math.abs(bz) ? Direction.Axis.X : Direction.Axis.Z;
                            level.setBlock(bp, LOG.setValue(RotatedPillarBlock.AXIS, axis), Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
            for (int dx = -maxR; dx <= maxR; dx++) {
                for (int dz = -maxR; dz <= maxR; dz++) {
                    double px = origin.getX() + dx + 0.5;
                    double pz = origin.getZ() + dz + 0.5;
                    double ddx = px - centerX;
                    double ddz = pz - centerZ;
                    double d = Math.sqrt(ddx * ddx + ddz * ddz);
                    if (d > layerRadius * (1.0 + lobeAmp1 + lobeAmp2)) {
                        continue;
                    }
                    double theta = Math.atan2(ddz, ddx);
                    double edge = layerRadius * (1.0
                        + lobeAmp1 * Math.sin(2.0 * theta + phase1)
                        + lobeAmp2 * Math.sin(5.0 * theta + phase2));
                    if (d > edge) {
                        continue;
                    }
                    for (int layer = 0; layer < layers; layer++) {
                        double layerEdge = edge * (1.0 - 0.20 * layer);
                        if (d <= layerEdge) {
                            placeLeaf(level, new BlockPos(origin.getX() + dx, tierY + layer, origin.getZ() + dz));
                        }
                    }
                    // Ragged drooping skirts under outer lobes (smooth angular lobes, no per-block speckle).
                    if (frac > 0.05 && frac < 0.95 && d > edge * 0.56) {
                        double droop = Math.sin(theta * 3.0 + phaseDroop) * 0.5 + 0.5;
                        if (d > edge * (0.80 - 0.14 * droop)) {
                            placeLeaf(level, new BlockPos(origin.getX() + dx, tierY - 1, origin.getZ() + dz));
                        }
                        if (layerRadius > 3.5 && d > edge * 0.86
                            && Math.sin(theta * 5.0 + phase1 + phaseDroop) > 0.18) {
                            placeLeaf(level, new BlockPos(origin.getX() + dx, tierY - 2, origin.getZ() + dz));
                        }
                    }
                }
            }
        }
        // Small spiky spire at the very top (centred on 2x2 trunks too).
        int spireX = origin.getX() + (giant ? 1 : 0);
        int spireZ = origin.getZ() + (giant ? 1 : 0);
        placeLeaf(level, new BlockPos(spireX, topY + 1, spireZ));
        placeLeaf(level, origin.above(height + 2));
        return true;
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
