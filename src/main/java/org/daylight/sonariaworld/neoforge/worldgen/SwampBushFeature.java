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
 * Low rounded swamp shrub: a dense dome of persistent plain or flowering azalea leaves with a sparse moss-carpet
 * skirt on the surrounding swamp ground. Adds leafy understory volume without tall trunks.
 */
public record SwampBushFeature() implements Feature {
    public static final MapCodec<SwampBushFeature> CODEC = MapCodec.unit(SwampBushFeature::new);

    private static final BlockState LEAF = Blocks.AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState FLOWERING = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState MOSS_CARPET = Blocks.MOSS_CARPET.defaultBlockState();

    @Override
    public MapCodec<SwampBushFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!SwampTreeFeature.isSwampGround(level.getBlockState(origin.below()))
            || !level.getBlockState(origin).isAir()) {
            return false;
        }
        double rx = 1.25 + random.nextDouble() * 0.95;
        double rz = 1.25 + random.nextDouble() * 0.95;
        double height = 1.15 + random.nextDouble() * 0.8;
        boolean flowering = random.nextDouble() < 0.28;
        int ceilX = (int) Math.ceil(rx);
        int ceilZ = (int) Math.ceil(rz);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -ceilX; dx <= ceilX; dx++) {
            for (int dz = -ceilZ; dz <= ceilZ; dz++) {
                double nx = dx / rx;
                double nz = dz / rz;
                double r2 = nx * nx + nz * nz;
                if (r2 >= 1.0) {
                    continue;
                }
                int top = Math.max(1, (int) Math.round(height * Math.sqrt(1.0 - r2)));
                for (int y = 0; y <= top; y++) {
                    pos.set(origin.getX() + dx, origin.getY() + y, origin.getZ() + dz);
                    if (!level.getBlockState(pos).isAir()) {
                        continue;
                    }
                    boolean bloom = flowering && random.nextDouble() < 0.30;
                    level.setBlock(pos, bloom ? FLOWERING : LEAF, Block.UPDATE_CLIENTS);
                }
            }
        }
        // Moss carpet skirt around the shrub base on open swamp soil.
        int skirt = Math.max(ceilX, ceilZ) + 2;
        for (int dx = -skirt; dx <= skirt; dx++) {
            for (int dz = -skirt; dz <= skirt; dz++) {
                if (random.nextDouble() >= 0.20) {
                    continue;
                }
                if (dx * dx + dz * dz > (skirt + 0.5) * (skirt + 0.5)) {
                    continue;
                }
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                // Probe the local ground around the feature origin height.
                for (int y = origin.getY() - 2; y <= origin.getY() + 2; y++) {
                    pos.set(x, y, z);
                    BlockState ground = level.getBlockState(pos);
                    if (SwampTreeFeature.isSwampGround(ground)) {
                        pos.set(x, y + 1, z);
                        if (level.getBlockState(pos).isAir()) {
                            level.setBlock(pos, MOSS_CARPET, Block.UPDATE_CLIENTS);
                        }
                        break;
                    }
                    if (!ground.isAir()) {
                        break;
                    }
                }
            }
        }
        return true;
    }
}
