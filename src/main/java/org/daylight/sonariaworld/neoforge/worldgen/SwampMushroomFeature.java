package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Giant swamp mushroom built from vanilla blocks: a teal warped-wart cap with pale glowing sea-lantern spots on a
 * warped stem, or a red mushroom-block cap on a mushroom stem. Caps only fill air so they never carve through tree
 * canopies; stems need a clear column.
 */
public record SwampMushroomFeature() implements Feature {
    public static final MapCodec<SwampMushroomFeature> CODEC = MapCodec.unit(SwampMushroomFeature::new);

    private static final BlockState WARPED_STEM = Blocks.WARPED_STEM.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState WARPED_WART = Blocks.WARPED_WART_BLOCK.defaultBlockState();
    private static final BlockState SEA_LANTERN = Blocks.SEA_LANTERN.defaultBlockState();
    private static final BlockState MUSHROOM_STEM = Blocks.MUSHROOM_STEM.defaultBlockState();
    private static final BlockState RED_CAP = Blocks.RED_MUSHROOM_BLOCK.defaultBlockState();

    @Override
    public MapCodec<SwampMushroomFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!SwampTreeFeature.isSwampGround(level.getBlockState(origin.below()))
            || !level.getBlockState(origin).isAir()) {
            return false;
        }
        boolean blue = random.nextDouble() < 0.64;
        int stemHeight = 3 + random.nextInt(3);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // The stem column and the cap centre need open air; this keeps mushrooms out of dense leaf cover.
        for (int y = 0; y <= stemHeight + 2; y++) {
            if (!level.getBlockState(pos.set(origin.getX(), origin.getY() + y, origin.getZ())).isAir()) {
                return false;
            }
        }
        BlockState stem = blue ? WARPED_STEM : MUSHROOM_STEM;
        BlockState cap = blue ? WARPED_WART : RED_CAP;
        int capY = origin.getY() + stemHeight;
        double rx = (blue ? 2.3 : 2.1) + random.nextDouble() * 1.2;
        double rz = (blue ? 2.3 : 2.1) + random.nextDouble() * 1.2;
        int ceilX = (int) Math.ceil(rx);
        int ceilZ = (int) Math.ceil(rz);
        for (int dx = -ceilX; dx <= ceilX; dx++) {
            for (int dz = -ceilZ; dz <= ceilZ; dz++) {
                double nx = dx / rx;
                double nz = dz / rz;
                double r = Math.sqrt(nx * nx + nz * nz);
                if (r >= 1.0) {
                    continue;
                }
                int top = capY + (r < 0.36 ? 2 : (r < 0.72 ? 1 : 0));
                int bottom = capY - (r > 0.62 ? 1 : 0);
                boolean lantern = blue && r < 0.84 && random.nextDouble() < 0.15;
                for (int y = bottom; y <= top; y++) {
                    pos.set(origin.getX() + dx, y, origin.getZ() + dz);
                    if (!level.getBlockState(pos).isAir()) {
                        continue;
                    }
                    BlockState state = (y == top && lantern) ? SEA_LANTERN : cap;
                    level.setBlock(pos, state, Block.UPDATE_CLIENTS);
                }
            }
        }
        for (int y = 0; y < stemHeight; y++) {
            level.setBlock(pos.set(origin.getX(), origin.getY() + y, origin.getZ()), stem, Block.UPDATE_CLIENTS);
        }
        return true;
    }
}
