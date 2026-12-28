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
 * Vanilla-block swamp trees with dark crooked trunks and broad lumpy umbrella canopies, decorated with hanging
 * chain-and-lantern bulbs (glowing froglights/shroomlights). Variants: young, umbrella, giant (2x2 trunk, buttress
 * roots) and a rare colossal ancient tree with root crystals. Deliberately not a mangrove-style tree: no prop roots or
 * mud skirts, just rounded floating canopies and warm hanging lights.
 */
public record SwampTreeFeature() implements Feature {
    public static final MapCodec<SwampTreeFeature> CODEC = MapCodec.unit(SwampTreeFeature::new);

    private static final BlockState LOG_Y = Blocks.DARK_OAK_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState LOG_X = Blocks.DARK_OAK_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    private static final BlockState LOG_Z = Blocks.DARK_OAK_LOG.defaultBlockState()
        .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
    private static final BlockState LEAF = Blocks.DARK_OAK_LEAVES.defaultBlockState()
        .setValue(LeavesBlock.DISTANCE, 1)
        .setValue(LeavesBlock.PERSISTENT, true);
    private static final BlockState CHAIN = Blocks.IRON_CHAIN.defaultBlockState();
    private static final BlockState BULB_WARM = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
    private static final BlockState BULB_ORANGE = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState BULB_PALE = Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
    private static final BlockState CRYSTAL_CORE = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState CRYSTAL_TIP = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
    private static final BlockState CRYSTAL_BAND = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState CRYSTAL_RESIN = Blocks.RESIN_BLOCK.defaultBlockState();
    private static final BlockState CRYSTAL_GLASS = Blocks.STAINED_GLASS.orange().defaultBlockState();
    private static final BlockState CRYSTAL_GLASS_PALE = Blocks.STAINED_GLASS.yellow().defaultBlockState();

    @Override
    public MapCodec<SwampTreeFeature> codec() {
        return CODEC;
    }

    static boolean isSwampGround(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL)
            || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.DIRT)
            || state.is(Blocks.MUD);
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (!isSwampGround(level.getBlockState(origin.below())) || !level.getBlockState(origin).isAir()) {
            return false;
        }
        double roll = random.nextDouble();
        int kind; // 0 young, 1 umbrella, 2 giant, 3 colossal
        if (roll < 0.14) {
            kind = 0;
        } else if (roll < 0.81) {
            kind = 1;
        } else if (roll < 0.98) {
            kind = 2;
        } else {
            kind = 3;
        }
        boolean thick = kind >= 2;
        if (thick) {
            for (int ox = 0; ox <= 1; ox++) {
                for (int oz = 0; oz <= 1; oz++) {
                    BlockPos base = origin.offset(ox, 0, oz);
                    if (!isSwampGround(level.getBlockState(base.below())) || !level.getBlockState(base).isAir()) {
                        return false;
                    }
                }
            }
        }
        int trunkHeight;
        if (kind == 0) {
            trunkHeight = 6 + random.nextInt(3);
        } else if (kind == 1) {
            trunkHeight = 10 + random.nextInt(5);
        } else if (kind == 2) {
            trunkHeight = 16 + random.nextInt(6);
        } else {
            trunkHeight = 24 + random.nextInt(7);
        }

        // Optional one-block crooked step in single trunks.
        int shiftAt = 0;
        int shiftDX = 0;
        int shiftDZ = 0;
        if (!thick && trunkHeight > 8 && kind >= 1 && random.nextDouble() < 0.72) {
            shiftAt = 4 + random.nextInt(3);
            int dir = random.nextInt(4);
            if (dir == 0) {
                shiftDX = 1;
            } else if (dir == 1) {
                shiftDX = -1;
            } else if (dir == 2) {
                shiftDZ = 1;
            } else {
                shiftDZ = -1;
            }
        }

        if (thick) {
            for (int y = 0; y < trunkHeight; y++) {
                for (int ox = 0; ox <= 1; ox++) {
                    for (int oz = 0; oz <= 1; oz++) {
                        if (!canOverwriteForTrunk(level.getBlockState(origin.offset(ox, y, oz)))) {
                            return false;
                        }
                    }
                }
            }
        } else {
            for (int y = 0; y < trunkHeight; y++) {
                int cx = origin.getX() + (y >= shiftAt ? shiftDX : 0);
                int cz = origin.getZ() + (y >= shiftAt ? shiftDZ : 0);
                if (!canOverwriteForTrunk(level.getBlockState(new BlockPos(cx, origin.getY() + y, cz)))) {
                    return false;
                }
            }
        }

        // Build the trunk (and buttress roots for thick variants).
        double centerX;
        double centerZ;
        if (thick) {
            for (int y = 0; y < trunkHeight; y++) {
                for (int ox = 0; ox <= 1; ox++) {
                    for (int oz = 0; oz <= 1; oz++) {
                        level.setBlock(origin.offset(ox, y, oz), LOG_Y, Block.UPDATE_CLIENTS);
                    }
                }
            }
            centerX = origin.getX() + 1.0;
            centerZ = origin.getZ() + 1.0;
            placeButtressRoots(level, origin, random, kind == 3 ? 6 : 4, kind == 3 ? 4 : 3);
        } else {
            int cx = origin.getX();
            int cz = origin.getZ();
            for (int y = 0; y < trunkHeight; y++) {
                if (y == shiftAt && (shiftDX != 0 || shiftDZ != 0)) {
                    BlockState horizontal = shiftDX != 0 ? LOG_X : LOG_Z;
                    level.setBlock(new BlockPos(cx, origin.getY() + y, cz), horizontal, Block.UPDATE_CLIENTS);
                    cx += shiftDX;
                    cz += shiftDZ;
                    level.setBlock(new BlockPos(cx, origin.getY() + y, cz), LOG_Y, Block.UPDATE_CLIENTS);
                } else {
                    level.setBlock(new BlockPos(cx, origin.getY() + y, cz), LOG_Y, Block.UPDATE_CLIENTS);
                }
            }
            centerX = cx + 0.5;
            centerZ = cz + 0.5;
            if (kind == 1 && random.nextDouble() < 0.55) {
                placeSmallRoots(level, origin, random, 2);
            }
        }

        double radius;
        double halfThick;
        int lobeCount;
        int bulbTarget;
        if (kind == 0) {
            radius = 2.4 + random.nextDouble() * 1.2;
            halfThick = 1.2 + random.nextDouble() * 0.5;
            lobeCount = 1 + random.nextInt(2);
            bulbTarget = 2 + random.nextInt(2);
        } else if (kind == 1) {
            radius = 4.2 + random.nextDouble() * 1.9;
            halfThick = 1.8 + random.nextDouble() * 0.8;
            lobeCount = 2 + random.nextInt(2);
            bulbTarget = 4 + random.nextInt(4);
        } else if (kind == 2) {
            radius = 6.3 + random.nextDouble() * 2.0;
            halfThick = 2.3 + random.nextDouble() * 0.9;
            lobeCount = 3 + random.nextInt(2);
            bulbTarget = 7 + random.nextInt(5);
        } else {
            radius = 8.6 + random.nextDouble() * 2.1;
            halfThick = 2.8 + random.nextDouble() * 0.9;
            lobeCount = 4 + random.nextInt(2);
            bulbTarget = 10 + random.nextInt(5);
        }
        int canopyY = origin.getY() + trunkHeight - (thick ? 2 : 1);

        // Main rounded umbrella lobe.
        placeLeafLobe(level, centerX, canopyY, centerZ, radius, radius * (0.86 + random.nextDouble() * 0.16),
            halfThick, random);
        // Secondary overlapping lobes around the rim for a lumpy cloud silhouette.
        double startAngle = random.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < lobeCount - 1; i++) {
            double angle = startAngle + i * (Math.PI * 2.0 / Math.max(1, lobeCount - 1))
                + (random.nextDouble() - 0.5) * 0.8;
            double dist = radius * (0.40 + random.nextDouble() * 0.22);
            double lx = centerX + Math.cos(angle) * dist;
            double lz = centerZ + Math.sin(angle) * dist;
            double ly = canopyY + (random.nextDouble() - 0.55) * 1.6 - 0.4;
            double lr = radius * (0.50 + random.nextDouble() * 0.20);
            double lt = halfThick * (0.72 + random.nextDouble() * 0.24);
            placeLeafLobe(level, lx, ly, lz, lr, lr * (0.85 + random.nextDouble() * 0.2), lt, random);
        }

        // Hanging chain lantern bulbs under the canopy.
        placeHangingBulbs(level, centerX, centerZ, canopyY, radius, halfThick, bulbTarget, kind, random);

        // Rare colossal ancient tree gets glowing crystal shards nestled between its roots.
        if (kind == 3) {
            placeRootCrystals(level, centerX, origin.getY(), centerZ, random, 3);
        }
        return true;
    }

    private static void placeLeafLobe(WorldGenLevel level, double cx, double cy, double cz, double rx, double rz,
                                      double halfThick, RandomSource random) {
        int x0 = (int) Math.floor(cx);
        int z0 = (int) Math.floor(cz);
        int rxCeil = (int) Math.ceil(rx);
        int rzCeil = (int) Math.ceil(rz);
        int yCeil = (int) Math.ceil(halfThick) + 1;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -rxCeil; dx <= rxCeil; dx++) {
            double nx = (x0 + dx + 0.5 - cx) / rx;
            if (Math.abs(nx) >= 1.0) {
                continue;
            }
            for (int dz = -rzCeil; dz <= rzCeil; dz++) {
                double nz = (z0 + dz + 0.5 - cz) / rz;
                double r2 = nx * nx + nz * nz;
                if (r2 >= 1.0) {
                    continue;
                }
                double yy = Math.sqrt(1.0 - r2) * halfThick;
                int yMin = (int) Math.round(cy - yy * 0.52);
                int yMax = (int) Math.round(cy + yy);
                if (r2 > 0.80) {
                    yMin -= 1; // soft drooping rim
                }
                if (yMax < yMin) {
                    yMax = yMin;
                }
                for (int y = Math.max(yMin, (int) Math.floor(cy) - yCeil); y <= yMax; y++) {
                    pos.set(x0 + dx, y, z0 + dz);
                    BlockState existing = level.getBlockState(pos);
                    if (existing.isAir() || isLeaf(existing)) {
                        level.setBlock(pos, LEAF, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    private static void placeHangingBulbs(WorldGenLevel level, double centerX, double centerZ, int canopyY,
                                          double radius, double halfThick, int count, int kind,
                                          RandomSource random) {
        int placed = 0;
        int attempts = count * 6;
        int scanBottom = canopyY - (int) Math.ceil(halfThick) - 3;
        int maxChain = kind >= 2 ? 4 : 3;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int tries = 0; tries < attempts && placed < count; tries++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double dist = radius * (0.15 + random.nextDouble() * 0.66);
            int bx = (int) Math.floor(centerX + Math.cos(angle) * dist);
            int bz = (int) Math.floor(centerZ + Math.sin(angle) * dist);
            int leafY = Integer.MIN_VALUE;
            for (int y = canopyY + 2; y >= scanBottom; y--) {
                BlockState state = level.getBlockState(pos.set(bx, y, bz));
                if (isLeaf(state)) {
                    leafY = y;
                    break;
                }
            }
            if (leafY == Integer.MIN_VALUE) {
                continue;
            }
            int chainLen = 1 + random.nextInt(maxChain);
            boolean free = true;
            for (int i = 1; i <= chainLen + 1; i++) {
                if (!level.getBlockState(pos.set(bx, leafY - i, bz)).isAir()) {
                    free = false;
                    break;
                }
            }
            if (!free) {
                continue;
            }
            for (int i = 1; i <= chainLen; i++) {
                level.setBlock(pos.set(bx, leafY - i, bz), CHAIN, Block.UPDATE_CLIENTS);
            }
            double bulbRoll = random.nextDouble();
            BlockState bulb = bulbRoll < 0.68 ? BULB_WARM : (bulbRoll < 0.90 ? BULB_ORANGE : BULB_PALE);
            level.setBlock(pos.set(bx, leafY - chainLen - 1, bz), bulb, Block.UPDATE_CLIENTS);
            placed++;
        }
    }

    private static void placeButtressRoots(WorldGenLevel level, BlockPos origin, RandomSource random, int roots,
                                           int maxLength) {
        double cx = origin.getX() + 1.0;
        double cz = origin.getZ() + 1.0;
        double startAngle = random.nextDouble() * Math.PI * 2.0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int r = 0; r < roots; r++) {
            double angle = startAngle + r * (Math.PI * 2.0 / roots) + (random.nextDouble() - 0.5) * 0.5;
            int dx = (int) Math.round(Math.cos(angle));
            int dz = (int) Math.round(Math.sin(angle));
            if (dx == 0 && dz == 0) {
                continue;
            }
            int len = 1 + random.nextInt(maxLength);
            for (int step = 1; step <= len; step++) {
                int x = (int) Math.floor(cx + dx * (step + 0.1));
                int z = (int) Math.floor(cz + dz * (step + 0.1));
                int y = origin.getY();
                BlockState target = level.getBlockState(pos.set(x, y, z));
                BlockState below = level.getBlockState(pos.set(x, y - 1, z));
                if (!target.isAir() || !isSwampGround(below)) {
                    break;
                }
                BlockState log = dx != 0 && dz == 0 ? LOG_X : (dz != 0 && dx == 0 ? LOG_Z : (dx != 0 ? LOG_X : LOG_Z));
                level.setBlock(pos.set(x, y, z), log, Block.UPDATE_CLIENTS);
                if (step == 1 && random.nextDouble() < 0.6) {
                    BlockState up = level.getBlockState(pos.set(x, y + 1, z));
                    if (up.isAir()) {
                        level.setBlock(pos.set(x, y + 1, z), LOG_Y, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    private static void placeSmallRoots(WorldGenLevel level, BlockPos origin, RandomSource random, int roots) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int r = 0; r < roots; r++) {
            int dx = random.nextInt(3) - 1;
            int dz = random.nextInt(3) - 1;
            if (dx == 0 && dz == 0) {
                continue;
            }
            for (int step = 1; step <= 2; step++) {
                int x = origin.getX() + dx * step;
                int z = origin.getZ() + dz * step;
                int rootY = Integer.MIN_VALUE;
                for (int y = origin.getY() - 2; y <= origin.getY() + 2; y++) {
                    if (isSwampGround(level.getBlockState(pos.set(x, y, z)))
                        && level.getBlockState(pos.set(x, y + 1, z)).isAir()) {
                        rootY = y + 1;
                        break;
                    }
                }
                if (rootY == Integer.MIN_VALUE) {
                    break;
                }
                BlockState log = dx != 0 && dz == 0 ? LOG_X : (dz != 0 && dx == 0 ? LOG_Z : (dx != 0 ? LOG_X : LOG_Z));
                level.setBlock(pos.set(x, rootY, z), log, Block.UPDATE_CLIENTS);
            }
        }
    }

    private static void placeRootCrystals(WorldGenLevel level, double cx, double baseY, double cz,
                                          RandomSource random, int count) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int refY = (int) Math.floor(baseY);
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double dist = 2.0 + random.nextDouble() * 2.2;
            int x = (int) Math.floor(cx + Math.cos(angle) * dist);
            int z = (int) Math.floor(cz + Math.sin(angle) * dist);
            int ground = Integer.MIN_VALUE;
            for (int y = refY - 4; y <= refY + 3; y++) {
                BlockState at = level.getBlockState(pos.set(x, y, z));
                BlockState up = level.getBlockState(pos.set(x, y + 1, z));
                if (isSwampGround(at) && up.isAir()) {
                    ground = y;
                    break;
                }
            }
            if (ground == Integer.MIN_VALUE) {
                continue;
            }
            int height = 2 + random.nextInt(3);
            for (int k = 1; k <= height; k++) {
                BlockState at = level.getBlockState(pos.set(x, ground + k, z));
                if (!at.isAir()) {
                    break;
                }
                BlockState state;
                if (k == height) {
                    state = CRYSTAL_TIP;
                } else if (k == 1) {
                    state = CRYSTAL_RESIN;
                } else if (k == height - 1 && height >= 3) {
                    state = k == 2 ? CRYSTAL_GLASS : CRYSTAL_BAND;
                } else {
                    state = (k & 1) == 0 ? CRYSTAL_RESIN : CRYSTAL_CORE;
                }
                level.setBlock(pos.set(x, ground + k, z), state, Block.UPDATE_CLIENTS);
            }
            // A short side shard next to the main spire.
            int sdx = random.nextBoolean() ? 1 : -1;
            int sdz = random.nextBoolean() ? 1 : -1;
            if (random.nextBoolean()) {
                sdx = 0;
            } else {
                sdz = 0;
            }
            int sx = x + sdx;
            int sz = z + sdz;
            BlockState baseAt = level.getBlockState(pos.set(sx, ground, sz));
            BlockState upAt = level.getBlockState(pos.set(sx, ground + 1, sz));
            BlockState up2 = level.getBlockState(pos.set(sx, ground + 2, sz));
            if (isSwampGround(baseAt) && upAt.isAir() && up2.isAir()) {
                level.setBlock(pos.set(sx, ground + 1, sz), CRYSTAL_RESIN, Block.UPDATE_CLIENTS);
                if (random.nextBoolean()) {
                    level.setBlock(pos.set(sx, ground + 2, sz),
                        random.nextBoolean() ? CRYSTAL_TIP : CRYSTAL_GLASS_PALE, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static boolean canOverwriteForTrunk(BlockState state) {
        return state.isAir() || isLeaf(state);
    }

    private static boolean isLeaf(BlockState state) {
        return state.is(Blocks.DARK_OAK_LEAVES) || state.is(Blocks.AZALEA_LEAVES)
            || state.is(Blocks.FLOWERING_AZALEA_LEAVES) || state.is(Blocks.OAK_LEAVES)
            || state.is(Blocks.JUNGLE_LEAVES);
    }
}
