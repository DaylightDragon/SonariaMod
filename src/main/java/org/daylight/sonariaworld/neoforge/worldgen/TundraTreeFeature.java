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
 * Small cold tundra tree set built from vanilla blocks: snow-dusted layered spruces, birch/aspen with rounded crowns
 * and occasional low wind-bent pines. Snow layers sit sparsely on upper leaves.
 */
public record TundraTreeFeature() implements Feature {
    public static final MapCodec<TundraTreeFeature> CODEC = MapCodec.unit(TundraTreeFeature::new);

    private static final BlockState SPRUCE_LOG = Blocks.SPRUCE_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState BIRCH_LOG = Blocks.BIRCH_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState SPRUCE_LEAF = Blocks.SPRUCE_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState BIRCH_LEAF = Blocks.BIRCH_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState OAK_LEAF = Blocks.OAK_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState SNOW = Blocks.SNOW.defaultBlockState();

    @Override
    public MapCodec<TundraTreeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!isTundraGround(level.getBlockState(origin.below())) || !level.getBlockState(origin).isAir()) {
            return false;
        }
        double roll = random.nextDouble();
        if (roll < 0.52) {
            return placeConifer(level, random, origin, 8 + random.nextInt(7));
        }
        if (roll < 0.86) {
            return placeBirch(level, random, origin, 6 + random.nextInt(5));
        }
        return placeConifer(level, random, origin, 4 + random.nextInt(3));
    }

    private static boolean isTundraGround(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)
            || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.DIRT)
            || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.SNOW);
    }

    private static boolean canPlaceTrunk(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.is(Blocks.SNOW) || state.is(Blocks.SPRUCE_LEAVES)
            || state.is(Blocks.BIRCH_LEAVES) || state.is(Blocks.OAK_LEAVES);
    }

    private static boolean placeConifer(WorldGenLevel level, RandomSource random, BlockPos origin, int height) {
        for (int y = 0; y < height; y++) {
            if (!canPlaceTrunk(level, origin.above(y))) {
                return false;
            }
        }
        for (int y = 0; y < height; y++) {
            level.setBlock(origin.above(y), SPRUCE_LOG, Block.UPDATE_CLIENTS);
        }
        int crownBase = origin.getY() + Math.max(2, (int) Math.round(height * 0.32));
        int topY = origin.getY() + height;
        double maxRadius = 2.35 + random.nextDouble() * 0.75;
        for (int y = crownBase; y <= topY; y++) {
            double frac = (y - crownBase) / (double) Math.max(1, topY - crownBase);
            double radius = maxRadius * (1.0 - frac * 0.80) + 0.35;
            if (y > topY - 2) {
                radius = Math.min(radius, 0.95);
            }
            for (int dx = -(int) Math.ceil(radius); dx <= (int) Math.ceil(radius); dx++) {
                for (int dz = -(int) Math.ceil(radius); dz <= (int) Math.ceil(radius); dz++) {
                    if (dx * dx + dz * dz > radius * radius + 0.35) {
                        continue;
                    }
                    if (random.nextDouble() < 0.12 && Math.abs(dx) + Math.abs(dz) > 0) {
                        continue;
                    }
                    BlockPos p = new BlockPos(origin.getX() + dx, y, origin.getZ() + dz);
                    BlockState existing = level.getBlockState(p);
                    if (existing.isAir() || existing.is(Blocks.SNOW)) {
                        level.setBlock(p, SPRUCE_LEAF, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        dustSnow(level, random, origin, crownBase + 2, topY, maxRadius);
        return true;
    }

    private static boolean placeBirch(WorldGenLevel level, RandomSource random, BlockPos origin, int height) {
        for (int y = 0; y < height; y++) {
            if (!canPlaceTrunk(level, origin.above(y))) {
                return false;
            }
        }
        for (int y = 0; y < height; y++) {
            level.setBlock(origin.above(y), BIRCH_LOG, Block.UPDATE_CLIENTS);
        }
        int topY = origin.getY() + height;
        double crownRadius = 2.3 + random.nextDouble() * 0.9;
        BlockState leaf = random.nextDouble() < 0.25 ? OAK_LEAF : BIRCH_LEAF;
        int baseY = topY - 3;
        for (int y = baseY; y <= topY + 1; y++) {
            double dy = y - (topY - 1.0);
            double radius = crownRadius * Math.sqrt(Math.max(0.0, 1.0 - (dy * dy) / 12.0));
            int ir = (int) Math.ceil(radius);
            for (int dx = -ir; dx <= ir; dx++) {
                for (int dz = -ir; dz <= ir; dz++) {
                    double d2 = dx * dx + dz * dz;
                    if (d2 > radius * radius + 0.45) {
                        continue;
                    }
                    if (d2 > (radius - 0.8) * (radius - 0.8) && random.nextDouble() < 0.30) {
                        continue;
                    }
                    BlockPos p = new BlockPos(origin.getX() + dx, y, origin.getZ() + dz);
                    BlockState existing = level.getBlockState(p);
                    if (existing.isAir() || existing.is(Blocks.SNOW)) {
                        level.setBlock(p, leaf, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        dustSnow(level, random, origin, topY - 2, topY + 1, crownRadius);
        return true;
    }

    private static void dustSnow(WorldGenLevel level, RandomSource random, BlockPos origin, int fromY, int toY,
                                 double radius) {
        int ir = (int) Math.ceil(radius);
        for (int y = fromY; y <= toY; y++) {
            for (int dx = -ir; dx <= ir; dx++) {
                for (int dz = -ir; dz <= ir; dz++) {
                    if (dx * dx + dz * dz > radius * radius) {
                        continue;
                    }
                    BlockPos p = new BlockPos(origin.getX() + dx, y, origin.getZ() + dz);
                    BlockState state = level.getBlockState(p);
                    if ((state.is(Blocks.SPRUCE_LEAVES) || state.is(Blocks.BIRCH_LEAVES) || state.is(Blocks.OAK_LEAVES))
                        && level.getBlockState(p.above()).isAir() && random.nextDouble() < 0.22) {
                        level.setBlock(p.above(), SNOW, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}
