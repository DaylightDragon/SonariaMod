package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Low persistent-leaf shrub for the Redwoods understory (later replaceable by a dedicated non-colliding bush block).
 * Uses vanilla azalea leaves: mostly plain green, some flowering, placed only on forest ground as small rounded domes.
 */
public record RedwoodBushFeature() implements Feature {
    public static final MapCodec<RedwoodBushFeature> CODEC = MapCodec.unit(RedwoodBushFeature::new);

    private static final BlockState LEAF = Blocks.AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState FLOWERING_LEAF = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);

    @Override
    public MapCodec<RedwoodBushFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!RedwoodTreeFeature.isForestGround(level.getBlockState(origin.below()))
            || !level.getBlockState(origin).isAir()) {
            return false;
        }
        BlockState leaf = random.nextDouble() < 0.24 ? FLOWERING_LEAF : LEAF;
        double radius = 1.25 + random.nextDouble() * 1.35;
        int height = 1 + random.nextInt(2);
        if (random.nextDouble() < 0.35) {
            radius += 0.45;
            height++;
        }
        // Small trunk-ish core of leaves for taller shrubs, then a rounded dome.
        for (int dy = 0; dy <= height; dy++) {
            double rHere = radius * (1.0 - 0.20 * dy) + (dy == 0 ? 0.0 : 0.15);
            int ir = (int) Math.ceil(rHere);
            for (int dx = -ir; dx <= ir; dx++) {
                for (int dz = -ir; dz <= ir; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d <= rHere + 0.25) {
                        BlockPos pos = origin.offset(dx, dy, dz);
                        BlockState existing = level.getBlockState(pos);
                        if (existing.isAir()) {
                            level.setBlock(pos, leaf, Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
        return true;
    }
}
