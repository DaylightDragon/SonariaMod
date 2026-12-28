package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic, unbounded river network shared by the Redwoods biome and the combined all-biomes world.
 *
 * <p>Rivers are level sets of a low-frequency warped 2D noise field. Using the analytic gradient magnitude turns the
 * level set into an approximate block distance to the river centreline, so chunks agree seamlessly across biome
 * borders. River width varies independently from thin creeks (~4 blocks wide) to broad slow rivers (~16+ blocks),
 * wide sections occasionally contain small noise islands, and sparse natural rock bridge sites are placed by
 * projecting deterministic grid candidates onto the centreline and accepting only narrow stretches.</p>
 */
public final class RiverField {
    public static final int WATER_Y = 66;
    public static final double RIVER_LEVEL = 0.0;

    private static final int BRIDGE_CELL = 192;
    private static final double BRIDGE_CHANCE = 0.34;
    private static final double MAX_BRIDGE_HALF_WIDTH = 5.4;

    private static final long RIVER_SALT = 0x52E1A9D3L;
    private static final long BRIDGE_SALT = 0xB21D6E57L;

    private final long seed;
    private final ArchDesertField.SeedNoise noise;

    public RiverField(long seed) {
        this.seed = seed;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, RIVER_SALT, 0L, 0L));
    }

    public enum Mode {
        NONE,
        CHANNEL,
        ISLAND,
        BANK
    }

    /** Per-column river description. {@code bankFactor} is 0 at the water edge and 1 at the outer bank. */
    public record ColumnSample(Mode mode, double distance, double halfWidth, double bankFactor, int bedY,
                               int islandTop, int waterY) {
    }

    /** One natural rock bridge spanning a narrow river stretch. */
    public static final class RiverBridge {
        public final double centerX;
        public final double centerZ;
        /** Unit direction across the river (gradient of the river level set). */
        public final double dirX;
        public final double dirZ;
        public final double halfSpan;
        public final double baseY;
        public final double rise;
        public final double halfWidth;
        public final double halfThick;
        public final double minX;
        public final double maxX;
        public final double minY;
        public final double maxY;
        public final double minZ;
        public final double maxZ;

        RiverBridge(double centerX, double centerZ, double dirX, double dirZ, double halfSpan, double rise,
                    double halfWidth, double halfThick) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.halfSpan = halfSpan;
            this.baseY = WATER_Y + 1.1;
            this.rise = rise;
            this.halfWidth = halfWidth;
            this.halfThick = halfThick;
            double pad = Math.max(halfSpan, halfWidth) + 2.5;
            this.minX = centerX - pad;
            this.maxX = centerX + pad;
            this.minZ = centerZ - pad;
            this.maxZ = centerZ + pad;
            this.minY = this.baseY - halfThick - 2.0;
            this.maxY = this.baseY + rise + halfThick + 2.0;
        }

        public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        public boolean contains(double px, double py, double pz) {
            if (px < this.minX || px > this.maxX || py < this.minY || py > this.maxY
                || pz < this.minZ || pz > this.maxZ) {
                return false;
            }
            double rx = px - this.centerX;
            double rz = pz - this.centerZ;
            double along = rx * this.dirX + rz * this.dirZ;
            double t = along / this.halfSpan;
            if (t < -1.0 || t > 1.0) {
                return false;
            }
            double perp = -rx * this.dirZ + rz * this.dirX;
            double centerY = this.baseY + this.rise * (1.0 - t * t);
            double dy = py - centerY;
            double q = (perp / this.halfWidth) * (perp / this.halfWidth)
                + (dy / this.halfThick) * (dy / this.halfThick);
            return q < 1.0;
        }
    }

    private double riverValue(double x, double z) {
        double wx = x + 72.0 * this.noise.noise2(x * 0.0017 + 17.3, z * 0.0017 - 8.1);
        double wz = z + 72.0 * this.noise.noise2(x * 0.0017 - 29.4, z * 0.0017 + 11.7);
        return 0.78 * this.noise.noise2(wx * 0.00125 + 3.7, wz * 0.00125 - 12.4)
            + 0.22 * this.noise.noise2(wx * 0.0031 - 8.2, wz * 0.0031 + 5.6);
    }

    private double widthFactor(double x, double z) {
        return clamp(0.5 + 0.5 * this.noise.noise2(x * 0.0033 + 41.7, z * 0.0033 - 26.1), 0.0, 1.0);
    }

    private double halfWidthAt(double x, double z) {
        return 1.65 + 7.8 * smoothstep(0.34, 0.84, this.widthFactor(x, z));
    }

    private double gradientX(double x, double z) {
        return (this.riverValue(x + 2.0, z) - this.riverValue(x - 2.0, z)) * 0.25;
    }

    private double gradientZ(double x, double z) {
        return (this.riverValue(x, z + 2.0) - this.riverValue(x, z - 2.0)) * 0.25;
    }

    private double distanceToCenterline(double x, double z, double value, double gx, double gz) {
        double grad = Math.sqrt(gx * gx + gz * gz);
        if (grad < 0.00035) {
            return Double.MAX_VALUE;
        }
        return Math.abs(value - RIVER_LEVEL) / grad;
    }

    /** Samples the river at a world column. */
    public ColumnSample sample(int blockX, int blockZ) {
        double x = blockX + 0.5;
        double z = blockZ + 0.5;
        double value = this.riverValue(x, z);
        // Fast reject: the value can never be closer to the level than the maximum local gradient range.
        double gx = this.gradientX(x, z);
        double gz = this.gradientZ(x, z);
        double dist = this.distanceToCenterline(x, z, value, gx, gz);
        if (dist == Double.MAX_VALUE) {
            return null;
        }
        double halfWidth = this.halfWidthAt(x, z);
        double widthVar = this.widthFactor(x, z);
        double bankWidth = halfWidth + 3.0 + 4.0 * widthVar;
        if (dist >= bankWidth) {
            return null;
        }
        int bedY = WATER_Y - 2 - (int) Math.floor(halfWidth * 0.34);
        if (dist < halfWidth) {
            if (halfWidth >= 4.0 && dist < halfWidth * 0.72) {
                double islandNoise = this.noise.noise2(x * 0.050 + 81.2, z * 0.050 - 13.7)
                    + 0.45 * this.noise.noise2(x * 0.110 - 4.6, z * 0.110 + 29.3);
                if (islandNoise > 0.58) {
                    int islandTop = WATER_Y + 1 + Math.min(3,
                        (int) Math.floor((islandNoise - 0.58) * 4.0));
                    return new ColumnSample(Mode.ISLAND, dist, halfWidth, 0.0, bedY, islandTop, WATER_Y);
                }
            }
            return new ColumnSample(Mode.CHANNEL, dist, halfWidth, 0.0, bedY, 0, WATER_Y);
        }
        double t = smoothstep(halfWidth, bankWidth, dist);
        return new ColumnSample(Mode.BANK, dist, halfWidth, t, bedY, 0, WATER_Y);
    }

    /** Natural rock bridges whose bounds intersect the box. */
    public List<RiverBridge> bridgesNear(int minX, int minZ, int maxX, int maxZ) {
        List<RiverBridge> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX - 18, BRIDGE_CELL);
        int cellMaxX = Math.floorDiv(maxX + 18, BRIDGE_CELL);
        int cellMinZ = Math.floorDiv(minZ - 18, BRIDGE_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + 18, BRIDGE_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                RiverBridge bridge = this.bridgeForCell(cx, cz);
                if (bridge != null && bridge.intersects(minX, minZ, maxX, maxZ)) {
                    out.add(bridge);
                }
            }
        }
        return out;
    }

    private RiverBridge bridgeForCell(long cellX, long cellZ) {
        long h = mix(mix(this.seed, BRIDGE_SALT, cellX, cellZ), 0x51ED270BL, 0L, 0L);
        double roll = (h >>> 11) * 0x1.0p-53;
        if (roll > BRIDGE_CHANCE) {
            return null;
        }
        long cellMinX = cellX * BRIDGE_CELL;
        long cellMinZ = cellZ * BRIDGE_CELL;
        double px = cellMinX + 22.0 + rand(h, 1) * (BRIDGE_CELL - 44.0);
        double pz = cellMinZ + 22.0 + rand(h, 2) * (BRIDGE_CELL - 44.0);
        double x = px;
        double z = pz;
        for (int it = 0; it < 8; it++) {
            double v = this.riverValue(x, z) - RIVER_LEVEL;
            double gx = this.gradientX(x, z);
            double gz = this.gradientZ(x, z);
            double g2 = gx * gx + gz * gz;
            if (g2 < 1.0e-12) {
                return null;
            }
            double sx = v * gx / g2;
            double sz = v * gz / g2;
            double step = Math.sqrt(sx * sx + sz * sz);
            if (step > 24.0) {
                sx *= 24.0 / step;
                sz *= 24.0 / step;
            }
            x -= sx;
            z -= sz;
            if (step < 0.08) {
                break;
            }
        }
        if (x < cellMinX + 14.0 || x > cellMinX + BRIDGE_CELL - 14.0
            || z < cellMinZ + 14.0 || z > cellMinZ + BRIDGE_CELL - 14.0) {
            return null;
        }
        double residual = Math.abs(this.riverValue(x, z) - RIVER_LEVEL);
        double gx = this.gradientX(x, z);
        double gz = this.gradientZ(x, z);
        double grad = Math.sqrt(gx * gx + gz * gz);
        if (residual > 0.01 || grad < 0.00035) {
            return null;
        }
        // Check that the river actually passes through the cell interior and is narrow enough for a bridge.
        double width = this.halfWidthAt(x, z);
        if (width > MAX_BRIDGE_HALF_WIDTH || width < 1.8) {
            return null;
        }
        double dirX = gx / grad;
        double dirZ = gz / grad;
        double halfSpan = width + 2.5;
        double narrowFactor = 1.0 - clamp((width - 2.0) / (MAX_BRIDGE_HALF_WIDTH - 2.0), 0.0, 1.0);
        double rise = 2.3 + 1.6 * narrowFactor + rand(h, 3) * 0.8;
        double halfWidth = 1.15 + rand(h, 4) * 0.45;
        double halfThick = 0.78 + rand(h, 5) * 0.32;
        return new RiverBridge(x, z, dirX, dirZ, halfSpan, rise, halfWidth, halfThick);
    }

    private static double rand(long h, int salt) {
        long z = h ^ (salt * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) * 0x1.0p-53;
    }

    private static long mix(long seed, long salt, long a, long b) {
        long h = seed ^ (salt * 0x9E3779B97F4A7C15L);
        h ^= a * 0xC2B2AE3D27D4EB4FL;
        h = Long.rotateLeft(h, 27) * 0x3C79AC492BA7B653L;
        h ^= b * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        return h ^ (h >>> 33);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    /** Debug/preview helper: samples all columns in a square and returns [channel, island, bank, bridges]. */
    public int[] debugStats(int centerX, int centerZ, int halfSize) {
        int channel = 0;
        int island = 0;
        int bank = 0;
        for (int x = centerX - halfSize; x <= centerX + halfSize; x++) {
            for (int z = centerZ - halfSize; z <= centerZ + halfSize; z++) {
                ColumnSample s = this.sample(x, z);
                if (s == null) {
                    continue;
                }
                switch (s.mode()) {
                    case CHANNEL -> channel++;
                    case ISLAND -> island++;
                    case BANK -> bank++;
                    default -> {
                    }
                }
            }
        }
        return new int[]{channel, island, bank,
            this.bridgesNear(centerX - halfSize, centerZ - halfSize, centerX + halfSize, centerZ + halfSize).size()};
    }
}
