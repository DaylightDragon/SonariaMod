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
 * Lush Plains tree set built from vanilla blocks: round blob-crown trees, tall flat/umbrella-topped trees and small
 * young blob trees. Canopies are assembled from overlapping ellipsoid leaf lobes with irregular edges, so they echo
 * the rounded stylized trees of the reference plains while staying chunk-safe (only existing air is replaced).
 */
public record PlainsTreeFeature() implements Feature {
    public static final MapCodec<PlainsTreeFeature> CODEC = MapCodec.unit(PlainsTreeFeature::new);

    private static final BlockState OAK_LOG = Blocks.OAK_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState BIRCH_LOG = Blocks.BIRCH_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState OAK_LEAF = Blocks.OAK_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState AZALEA_LEAF = Blocks.AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState FLOWERING_LEAF = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState BIRCH_LEAF = Blocks.BIRCH_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);

    @Override
    public MapCodec<PlainsTreeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!isPlainsGround(level.getBlockState(origin.below())) || !level.getBlockState(origin).isAir()) {
            return false;
        }
        double roll = random.nextDouble();
        if (roll < 0.50) {
            return placeRound(level, random, origin, 5 + random.nextInt(4));
        }
        if (roll < 0.80) {
            return placeUmbrella(level, random, origin, 7 + random.nextInt(5));
        }
        return placeSmall(level, random, origin, 3 + random.nextInt(3));
    }

    private static boolean isPlainsGround(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)
            || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.DIRT);
    }

    private static boolean canPlaceTrunk(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.is(Blocks.OAK_LEAVES) || state.is(Blocks.AZALEA_LEAVES)
            || state.is(Blocks.FLOWERING_AZALEA_LEAVES) || state.is(Blocks.BIRCH_LEAVES);
    }

    private static BlockState pickLeaf(RandomSource random, boolean birch) {
        if (birch) {
            return BIRCH_LEAF;
        }
        double r = random.nextDouble();
        if (r < 0.08) {
            return FLOWERING_LEAF;
        }
        if (r < 0.26) {
            return AZALEA_LEAF;
        }
        return OAK_LEAF;
    }

    private static boolean placeRound(WorldGenLevel level, RandomSource random, BlockPos origin, int height) {
        boolean birch = random.nextDouble() < 0.22;
        BlockState log = birch ? BIRCH_LOG : OAK_LOG;
        boolean bend = random.nextDouble() < 0.45;
        int bendAt = 2 + random.nextInt(Math.max(1, height - 3));
        int bdx = random.nextInt(3) - 1;
        int bdz = bdx == 0 ? (random.nextBoolean() ? 1 : -1) : 0;
        int tx = 0;
        int tz = 0;
        for (int y = 0; y < height; y++) {
            if (bend && y == bendAt) {
                tx += bdx;
                tz += bdz;
            }
            BlockPos p = origin.offset(tx, y, tz);
            if (!canPlaceTrunk(level, p)) {
                return false;
            }
        }
        // place trunk cleanly (with optional single-block kink)
        tx = 0;
        tz = 0;
        for (int y = 0; y < height; y++) {
            if (bend && y == bendAt) {
                tx = bdx;
                tz = bdz;
            }
            level.setBlock(origin.offset(tx, y, tz), log, Block.UPDATE_CLIENTS);
        }
        BlockState leaf = pickLeaf(random, birch);
        double cx = origin.getX() + tx + 0.5;
        double cz = origin.getZ() + tz + 0.5;
        double canopyY = origin.getY() + height - 0.4;
        double r = 2.35 + random.nextDouble() * 1.15;
        double ry = 1.85 + random.nextDouble() * 0.75;
        placeBlob(level, random, cx, canopyY, cz, r, ry, r * (0.86 + random.nextDouble() * 0.24), leaf);
        int extra = 1 + random.nextInt(2);
        for (int i = 0; i < extra; i++) {
            double a = random.nextDouble() * Math.PI * 2.0;
            double d = r * (0.40 + random.nextDouble() * 0.28);
            double ox = Math.cos(a) * d;
            double oz = Math.sin(a) * d;
            double lr = r * (0.52 + random.nextDouble() * 0.20);
            double ly = ry * (0.62 + random.nextDouble() * 0.22);
            placeBlob(level, random, cx + ox, canopyY + (random.nextDouble() - 0.5) * 1.4, cz + oz,
                lr, ly, lr * (0.85 + random.nextDouble() * 0.2), leaf);
        }
        return true;
    }

    private static boolean placeUmbrella(WorldGenLevel level, RandomSource random, BlockPos origin, int height) {
        boolean birch = random.nextDouble() < 0.18;
        BlockState log = birch ? BIRCH_LOG : OAK_LOG;
        boolean kink = random.nextDouble() < 0.35;
        int kinkAt = 2 + random.nextInt(Math.max(1, height - 3));
        int bdx = kink ? (random.nextBoolean() ? 1 : -1) : 0;
        int bdz = kink && random.nextBoolean() ? 0 : (bdx == 0 ? 1 : 0);
        int tx = 0;
        int tz = 0;
        for (int y = 0; y < height; y++) {
            if (kink && y == kinkAt) {
                tx = bdx;
                tz = bdz;
            }
            if (!canPlaceTrunk(level, origin.offset(tx, y, tz))) {
                return false;
            }
        }
        tx = 0;
        tz = 0;
        for (int y = 0; y < height; y++) {
            if (kink && y == kinkAt) {
                tx = bdx;
                tz = bdz;
            }
            level.setBlock(origin.offset(tx, y, tz), log, Block.UPDATE_CLIENTS);
        }
        BlockState leaf = pickLeaf(random, birch);
        double cx = origin.getX() + tx + 0.5;
        double cz = origin.getZ() + tz + 0.5;
        double canopyY = origin.getY() + height - 0.2;
        double r = 3.6 + random.nextDouble() * 1.55;
        double rzScale = 0.74 + random.nextDouble() * 0.26;
        double angle = random.nextDouble() * Math.PI;
        double ry = 1.05 + random.nextDouble() * 0.40;
        placeFlatBlob(level, random, cx, canopyY, cz, r, ry, r * rzScale, angle, leaf);
        int lobes = 1 + random.nextInt(2);
        for (int i = 0; i < lobes; i++) {
            double a = random.nextDouble() * Math.PI * 2.0;
            double d = r * (0.42 + random.nextDouble() * 0.30);
            double lr = r * (0.42 + random.nextDouble() * 0.20);
            placeFlatBlob(level, random, cx + Math.cos(a) * d, canopyY - 0.25 + random.nextDouble() * 0.5,
                cz + Math.sin(a) * d, lr, ry * 0.9, lr * (0.72 + random.nextDouble() * 0.2),
                angle + random.nextDouble() * 0.8, leaf);
        }
        return true;
    }

    private static boolean placeSmall(WorldGenLevel level, RandomSource random, BlockPos origin, int height) {
        BlockState log = OAK_LOG;
        // Keep the base at the validated origin column; a slanted sapling trunk could float over a slope.
        for (int y = 0; y < height; y++) {
            if (!canPlaceTrunk(level, origin.offset(0, y, 0))) {
                return false;
            }
        }
        for (int y = 0; y < height; y++) {
            level.setBlock(origin.offset(0, y, 0), log, Block.UPDATE_CLIENTS);
        }
        BlockState leaf = pickLeaf(random, false);
        double cx = origin.getX() + 0.5;
        double cz = origin.getZ() + 0.5;
        double canopyY = origin.getY() + height - 0.3;
        double r = 1.75 + random.nextDouble() * 0.80;
        placeBlob(level, random, cx, canopyY, cz, r, 1.45 + random.nextDouble() * 0.55,
            r * (0.85 + random.nextDouble() * 0.22), leaf);
        return true;
    }

    private static void placeBlob(WorldGenLevel level, RandomSource random, double cx, double cy, double cz,
                                  double rx, double ry, double rz, BlockState leaf) {
        int irx = (int) Math.ceil(rx);
        int irz = (int) Math.ceil(rz);
        int minY = (int) Math.floor(cy - ry);
        int maxY = (int) Math.ceil(cy + ry);
        for (int y = minY; y <= maxY; y++) {
            double dy = (y + 0.5 - cy) / ry;
            for (int dx = -irx; dx <= irx; dx++) {
                double ux = (dx + 0.5 + Math.floor(cx) - cx) / rx;
                for (int dz = -irz; dz <= irz; dz++) {
                    double uz = (dz + 0.5 + Math.floor(cz) - cz) / rz;
                    double d2 = ux * ux + uz * uz + dy * dy;
                    double edge = d2 <= 1.0 ? 0.0 : d2 - 1.0;
                    if (d2 > 1.10) {
                        continue;
                    }
                    if (d2 > 0.80 && random.nextDouble() < 0.28 + edge * 2.0) {
                        continue;
                    }
                    BlockPos p = new BlockPos((int) Math.floor(cx) + dx, y, (int) Math.floor(cz) + dz);
                    if (level.getBlockState(p).isAir()) {
                        level.setBlock(p, leaf, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    private static void placeFlatBlob(WorldGenLevel level, RandomSource random, double cx, double cy, double cz,
                                      double rx, double ry, double rz, double angle, BlockState leaf) {
        int ir = (int) Math.ceil(Math.max(rx, rz));
        int minY = (int) Math.floor(cy - ry);
        int maxY = (int) Math.ceil(cy + ry);
        double c = Math.cos(angle);
        double s = Math.sin(angle);
        for (int y = minY; y <= maxY; y++) {
            double dy = (y + 0.5 - cy) / ry;
            for (int dx = -ir; dx <= ir; dx++) {
                for (int dz = -ir; dz <= ir; dz++) {
                    double px = dx + 0.5 + Math.floor(cx) - cx;
                    double pz = dz + 0.5 + Math.floor(cz) - cz;
                    double u = px * c + pz * s;
                    double v = -px * s + pz * c;
                    double d2 = (u * u) / (rx * rx) + (v * v) / (rz * rz) + dy * dy;
                    if (d2 > 1.12) {
                        continue;
                    }
                    if (d2 > 0.78 && random.nextDouble() < 0.24 + (d2 - 0.78) * 1.5) {
                        continue;
                    }
                    // slightly wavy rim so the flat canopy is not a perfect disc/ellipse
                    double rim = u * u / (rx * rx) + v * v / (rz * rz);
                    if (rim > 0.70 && Math.sin(Math.atan2(v, u) * 5.0 + cx * 0.21 + cz * 0.17) > 0.62) {
                        continue;
                    }
                    BlockPos p = new BlockPos((int) Math.floor(cx) + dx, y, (int) Math.floor(cz) + dz);
                    if (level.getBlockState(p).isAir()) {
                        level.setBlock(p, leaf, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}
