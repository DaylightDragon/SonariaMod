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
        int height = giant ? 24 + random.nextInt(12) : 15 + random.nextInt(11);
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

        // Layered conical spruce canopy.
        double centerX = origin.getX() + (giant ? 0.5 : 0.5);
        double centerZ = origin.getZ() + (giant ? 0.5 : 0.5);
        int canopyBase = Math.max(4, (int) Math.round(height * (giant ? 0.34 : 0.36)));
        double maxRadius = giant ? 5.8 : 4.1;
        int canopyTop = height + 1;
        for (int y = canopyBase; y <= canopyTop; y++) {
            double t = (y - canopyBase) / (double) Math.max(1, canopyTop - canopyBase);
            double radius = maxRadius * (1.0 - t) + 0.75;
            int phase = (y - canopyBase) % 4;
            if (phase == 0) {
                radius += 0.75;
            } else if (phase == 1) {
                radius -= 0.15;
            } else if (phase == 3) {
                radius -= 0.35;
            }
            if (y == canopyTop) {
                radius = 0.9;
            }
            int r = (int) Math.ceil(radius);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    double px = origin.getX() + dx + 0.5;
                    double pz = origin.getZ() + dz + 0.5;
                    double d = Math.sqrt((px - centerX) * (px - centerX) + (pz - centerZ) * (pz - centerZ));
                    if (d <= radius + 0.25) {
                        placeLeaf(level, new BlockPos(origin.getX() + dx, origin.getY() + y, origin.getZ() + dz));
                    }
                }
            }
        }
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
