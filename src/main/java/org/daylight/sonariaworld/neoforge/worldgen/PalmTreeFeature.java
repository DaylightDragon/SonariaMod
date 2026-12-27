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

import java.util.ArrayList;
import java.util.List;

/**
 * Small oasis palm built entirely from vanilla blocks (stripped jungle log trunk, persistent jungle leaves).
 * Placed only on pale sand within a few blocks of water, so it naturally rings the Arch Desert oases.
 */
public record PalmTreeFeature() implements Feature {
    public static final MapCodec<PalmTreeFeature> CODEC = MapCodec.unit(PalmTreeFeature::new);

    private static final BlockState TRUNK = Blocks.STRIPPED_JUNGLE_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState LEAF = Blocks.JUNGLE_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);

    @Override
    public MapCodec<PalmTreeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        BlockPos.MutableBlockPos probe = origin.mutable();

        // OCEAN_FLOOR_WG heightmap: origin is the first free block above solid ground (inside a pond it is water).
        if (!level.getBlockState(origin.below()).is(Blocks.SAND)) {
            return false;
        }
        if (!level.getBlockState(origin).isAir()) {
            return false;
        }
        if (!hasWaterNear(level, probe, origin)) {
            return false;
        }
        if (hasNearbyTrunk(level, probe, origin)) {
            return false;
        }

        int height = 6 + random.nextInt(3);
        double leanAngle = random.nextDouble() * Math.PI * 2.0;
        double lean = 1.2 + random.nextDouble() * 1.4;
        List<BlockPos> trunk = new ArrayList<>(height);
        for (int i = 0; i < height; i++) {
            double t = i / (double) (height - 1);
            double offset = lean * t * t;
            int ox = (int) Math.round(Math.cos(leanAngle) * offset);
            int oz = (int) Math.round(Math.sin(leanAngle) * offset);
            BlockPos pos = origin.offset(ox, i, oz);
            BlockState existing = level.getBlockState(pos);
            if (!existing.isAir() && !existing.is(Blocks.JUNGLE_LEAVES)) {
                return false;
            }
            trunk.add(pos);
        }

        for (BlockPos pos : trunk) {
            level.setBlock(pos, TRUNK, Block.UPDATE_CLIENTS);
        }

        BlockPos top = trunk.get(trunk.size() - 1);
        BlockPos crown = top.above();
        placeLeaf(level, crown);
        placeLeaf(level, crown.north());
        placeLeaf(level, crown.south());
        placeLeaf(level, crown.east());
        placeLeaf(level, crown.west());

        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4.0;
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            int length = (i % 2 == 0) ? 4 : 3;
            for (int step = 1; step <= length; step++) {
                int ox = (int) Math.round(dirX * step);
                int oz = (int) Math.round(dirZ * step);
                int dy = step <= 2 ? 1 : (step == 3 ? 0 : -1);
                placeLeaf(level, top.offset(ox, dy, oz));
                if (step == 2 || step == 3) {
                    for (int side = -1; side <= 1; side += 2) {
                        int sx = (int) Math.round(dirX * step + (-dirZ) * 0.75 * side);
                        int sz = (int) Math.round(dirZ * step + dirX * 0.75 * side);
                        placeLeaf(level, top.offset(sx, dy, sz));
                    }
                }
            }
            if (length == 3) {
                // Slight drooping tip for diagonal fronds.
                placeLeaf(level, top.offset((int) Math.round(dirX * 4.0), -1, (int) Math.round(dirZ * 4.0)));
            }
        }
        return true;
    }

    private static void placeLeaf(WorldGenLevel level, BlockPos pos) {
        if (level.getBlockState(pos).isAir()) {
            level.setBlock(pos, LEAF, Block.UPDATE_CLIENTS);
        }
    }

    private static boolean hasWaterNear(WorldGenLevel level, BlockPos.MutableBlockPos probe, BlockPos origin) {
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                if (dx * dx + dz * dz > 49) {
                    continue;
                }
                for (int dy = -5; dy <= 0; dy++) {
                    probe.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (level.getBlockState(probe).is(Blocks.WATER)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasNearbyTrunk(WorldGenLevel level, BlockPos.MutableBlockPos probe, BlockPos origin) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = 0; dy <= 8; dy++) {
                    probe.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (level.getBlockState(probe).is(Blocks.STRIPPED_JUNGLE_LOG)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
