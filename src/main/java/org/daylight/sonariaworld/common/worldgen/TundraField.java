package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java analytic model for the Tundra biome: cold rolling olive-green hills, long layered mountains built from
 * stacked tilted rounded-ellipse rock shelves (wider cap layers create overhangs/shelves, nearby layers form sloped
 * stepped strata), flat organic tundra ponds, sparse snow caps (more on high shelves/peaks) and gray-green rock strata.
 * Overhang gaps under shelves give open flat-floored shelters; the shared river system can also carve tundra rivers.
 */
public final class TundraField {
    public static final int MIN_Y = -64;
    public static final int MAX_Y = 200;
    public static final int GEN_DEPTH = 384;
    public static final int SEA_LEVEL = 63;

    public static final int AIR = 0;
    public static final int BEDROCK = 1;
    public static final int STONE = 2;
    public static final int ANDESITE = 3;
    public static final int TUFF = 4;
    public static final int DEEPSLATE = 5;
    public static final int MOSSY_COBBLE = 6;
    public static final int DIRT = 7;
    public static final int GRASS = 8;
    public static final int MOSS = 9;
    public static final int PODZOL = 10;
    public static final int COARSE_DIRT = 11;
    public static final int GRAVEL = 12;
    public static final int CLAY = 13;
    public static final int SNOW_BLOCK = 14;
    public static final int WATER = 15;
    public static final int MATERIAL_COUNT = 16;

    public static final int RIDGE_CELL = 240;
    public static final double RIDGE_CHANCE = 0.72;
    public static final int POND_CELL = 176;
    public static final double POND_CHANCE = 0.26;
    private static final double POND_INFLUENCE = 1.6;
    private static final double POND_HEIGHT_INFLUENCE = 2.3;
    private static final int RIDGE_QUERY_MARGIN = 195;
    private static final int CACHE_LIMIT = 2048;

    private static final long SALT = 0x7D4A2C19L;
    private static final long RIDGE_SALT = 0x3B1E9A71L;
    private static final long POND_SALT = 0x6C2D8E53L;
    private static final ConcurrentHashMap<Long, TundraField> RAW_SAMPLERS = new ConcurrentHashMap<>();

    private final long seed;
    private final int borderGrid;
    private final ArchDesertField.SeedNoise noise;
    private final ConcurrentHashMap<Long, Optional<LayeredRidge>> ridgeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Optional<TundraPond>> pondCache = new ConcurrentHashMap<>();

    public TundraField(long seed) {
        this(seed, 0);
    }

    public TundraField(long seed, int borderGrid) {
        this.seed = seed;
        this.borderGrid = borderGrid;
        this.noise = new ArchDesertField.SeedNoise(mix(seed, SALT, 0x1234L, 0x5678L));
    }

    public long seed() {
        return this.seed;
    }

    public static double rawCombinedHeight(long seed, int x, int z) {
        TundraField field = RAW_SAMPLERS.computeIfAbsent(seed, s -> new TundraField(s, 0));
        return field.rawBaseHeight(x, z);
    }

    public double baseHeight(int x, int z) {
        if (this.borderGrid > 0) {
            return CombinedTerrainHeight.height(this.seed, x, z);
        }
        return this.rawBaseHeight(x, z);
    }

    private double rawBaseHeight(int x, int z) {
        double wx = x + 32.0 * fbm2(x * 0.0031 + 9.7, z * 0.0031 - 4.3, 2);
        double wz = z + 32.0 * fbm2(x * 0.0031 - 19.3, z * 0.0031 + 6.8, 2);
        double macro = fbm2(wx * 0.0034, wz * 0.0034, 3);
        double medium = fbm2(wx * 0.0100 + 27.3, wz * 0.0100 - 11.1, 2);
        double detail = this.noise.noise2(wx * 0.035 + 5.2, wz * 0.035 - 8.8);
        return 76.0 + 11.0 * macro + 4.2 * medium + 1.4 * detail;
    }

    private double fbm2(double x, double z, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amplitude * this.noise.noise2(x * frequency, z * frequency);
            norm += amplitude;
            amplitude *= 0.5;
            frequency *= 2.0;
        }
        return sum / norm;
    }

    // ---------------------------------------------------------------------------------------------
    // Layered ridges / mountains
    // ---------------------------------------------------------------------------------------------

    public static final class LayeredRidge {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        private final double cos;
        private final double sin;
        public final Layer[] layers;
        public final double minX;
        public final double maxX;
        public final double minZ;
        public final double maxZ;
        public final double minY;
        public final double maxY;
        public final int topMax;

        LayeredRidge(long cellX, long cellZ, double centerX, double centerZ, double yaw, Layer[] layers) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.cos = Math.cos(yaw);
            this.sin = Math.sin(yaw);
            this.layers = layers;
            double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z0 = Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
            double y0 = Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
            for (Layer l : layers) {
                double lobeMax = 1.0 + Math.abs(l.lobe2Amp) + Math.abs(l.lobe3Amp) + Math.abs(l.lobe4Amp);
                double ruEff = l.radiusU * lobeMax + Math.abs(l.offsetU);
                double rvEff = l.radiusV * lobeMax + Math.abs(l.offsetV);
                double ex = Math.abs(this.cos) * ruEff + Math.abs(this.sin) * rvEff;
                double ez = Math.abs(this.sin) * ruEff + Math.abs(this.cos) * rvEff;
                x0 = Math.min(x0, centerX - ex);
                x1 = Math.max(x1, centerX + ex);
                z0 = Math.min(z0, centerZ - ez);
                z1 = Math.max(z1, centerZ + ez);
                double tilt = Math.abs(l.tiltU) * l.radiusU + Math.abs(l.tiltV) * l.radiusV;
                y0 = Math.min(y0, l.topCenterY - l.thickness - tilt);
                y1 = Math.max(y1, l.topCenterY + tilt);
            }
            this.minX = x0 - 1.0;
            this.maxX = x1 + 1.0;
            this.minZ = z0 - 1.0;
            this.maxZ = z1 + 1.0;
            this.minY = y0 - 1.0;
            this.maxY = y1 + 1.0;
            this.topMax = (int) Math.floor(y1);
        }

        public boolean intersectsXZ(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        private double u(double px, double pz) {
            return (px - this.centerX) * this.cos + (pz - this.centerZ) * this.sin;
        }

        private double v(double px, double pz) {
            return -(px - this.centerX) * this.sin + (pz - this.centerZ) * this.cos;
        }

        /** Top solid block Y at a column (MIN_Y if no layer covers it). */
        public int topBlockY(int x, int z) {
            double px = x + 0.5;
            double pz = z + 0.5;
            double u = this.u(px, pz);
            double v = this.v(px, pz);
            int best = Integer.MIN_VALUE;
            for (Layer l : this.layers) {
                double lu = u - l.offsetU;
                double lv = v - l.offsetV;
                if (l.covers(lu, lv)) {
                    double top = l.topCenterY + l.tiltU * lu + l.tiltV * lv;
                    int topY = (int) Math.floor(top - 0.5);
                    if (topY > best) {
                        best = topY;
                    }
                }
            }
            return best;
        }

        /** True if the point (block x,y,z) lies inside any solid shelf slab. */
        public boolean containsBlock(int x, int y, int z) {
            double px = x + 0.5;
            double py = y + 0.5;
            double pz = z + 0.5;
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ
                || py < this.minY || py > this.maxY) {
                return false;
            }
            double u = this.u(px, pz);
            double v = this.v(px, pz);
            for (Layer l : this.layers) {
                double lu = u - l.offsetU;
                double lv = v - l.offsetV;
                if (!l.covers(lu, lv)) {
                    continue;
                }
                double top = l.topCenterY + l.tiltU * lu + l.tiltV * lv;
                if (py <= top && py >= top - l.thickness) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Layer {
        final double offsetU;
        final double offsetV;
        final double radiusU;
        final double radiusV;
        final double topCenterY;
        final double thickness;
        final double tiltU;
        final double tiltV;
        final double lobe2Amp;
        final double lobe2Phase;
        final double lobe3Amp;
        final double lobe3Phase;
        final double lobe4Amp;
        final double lobe4Phase;

        Layer(double offsetU, double offsetV, double radiusU, double radiusV, double topCenterY, double thickness,
              double tiltU, double tiltV, double lobe2Amp, double lobe2Phase, double lobe3Amp, double lobe3Phase,
              double lobe4Amp, double lobe4Phase) {
            this.offsetU = offsetU;
            this.offsetV = offsetV;
            this.radiusU = radiusU;
            this.radiusV = radiusV;
            this.topCenterY = topCenterY;
            this.thickness = thickness;
            this.tiltU = tiltU;
            this.tiltV = tiltV;
            this.lobe2Amp = lobe2Amp;
            this.lobe2Phase = lobe2Phase;
            this.lobe3Amp = lobe3Amp;
            this.lobe3Phase = lobe3Phase;
            this.lobe4Amp = lobe4Amp;
            this.lobe4Phase = lobe4Phase;
        }

        /** Arc/lobe-modulated elliptical footprint: creates curved protruding balconies and indented turns. */
        boolean covers(double lu, double lv) {
            double qu = lu / this.radiusU;
            double qv = lv / this.radiusV;
            double rad2 = qu * qu + qv * qv;
            if (rad2 < 1.0e-9) {
                return true;
            }
            double rad = Math.sqrt(rad2);
            double theta = Math.atan2(qv, qu);
            double edge = 1.0
                + this.lobe2Amp * Math.cos(2.0 * theta + this.lobe2Phase)
                + this.lobe3Amp * Math.cos(3.0 * theta + this.lobe3Phase)
                + this.lobe4Amp * Math.cos(4.0 * theta + this.lobe4Phase);
            return rad < Math.max(0.55, edge);
        }
    }

    private LayeredRidge ridgeAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<LayeredRidge> cached = this.ridgeCache.get(key);
        if (cached == null) {
            if (this.ridgeCache.size() > CACHE_LIMIT) {
                this.ridgeCache.clear();
            }
            cached = Optional.ofNullable(computeRidge(cellX, cellZ));
            this.ridgeCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private LayeredRidge computeRidge(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, RIDGE_SALT, cellX, cellZ), 0x51ED270BL, 0L, 0L));
        if (rng.nextDouble() > RIDGE_CHANCE) {
            return null;
        }
        double centerX = cellX * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 16.0;
        double centerZ = cellZ * RIDGE_CELL + RIDGE_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 16.0;
        // Broad, strongly elongated ridges (~3..5:1) with wide tops: long stepped mesa/range shapes, not spires.
        double halfLen = 85.0 + rng.nextDouble() * 45.0;
        double halfWid = 26.0 + rng.nextDouble() * 18.0;
        if (this.borderGrid > 0) {
            int tundraIdx = BiomeBorderField.tundraIndex();
            int count = BiomeBorderField.biomeCount();
            if (tundraIdx >= 0 && count > 1
                && BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != tundraIdx) {
                return null;
            }
            // Ridges may protrude a little past the smooth Tundra border; CombinedSonariaChunkGenerator routes any
            // chunk intersecting a ridge to the Tundra delegate, so the complete ridge is always generated.
        }
        double yaw = rng.nextDouble() * Math.PI;
        double base = this.rawBaseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        int baseFloor = (int) Math.floor(base);
        int count = 6 + rng.nextInt(4);
        double step = 4.5 + rng.nextDouble() * 2.5;
        Layer[] layers = new Layer[count];
        double ru = halfLen;
        double rv = halfWid;
        double offU = 0.0;
        double offV = 0.0;
        for (int k = 0; k < count; k++) {
            double topCenterY;
            double thickness;
            if (k == 0) {
                // Wide low foothill/apron shelf around the base, softening the first cliff into a curved step.
                ru = halfLen * (1.14 + rng.nextDouble() * 0.10);
                rv = halfWid * (1.16 + rng.nextDouble() * 0.12);
                topCenterY = baseFloor + 2.0;
                thickness = 3.2;
            } else {
                // Alternate between steep rises and protruding arc-shaped balconies; some levels are almost just
                // the transition to the next floor, others bulge outward as overhanging shelves.
                if (k > 1) {
                    double roll = rng.nextDouble();
                    double shrink;
                    if (roll < 0.34) {
                        shrink = 1.06 + rng.nextDouble() * 0.13; // balcony / caprock bulge
                    } else if (roll < 0.62) {
                        shrink = 0.74 + rng.nextDouble() * 0.10; // steep inset transition
                    } else {
                        shrink = 0.86 + rng.nextDouble() * 0.10; // gentle terrace
                    }
                    ru = Math.max(16.0, Math.min(halfLen * 1.04, ru * shrink));
                    rv = Math.max(10.0, Math.min(halfWid * 1.04, rv * shrink));
                    offU = clamp(offU + (rng.nextDouble() * 2.0 - 1.0) * 6.0, -16.0, 16.0);
                    offV = clamp(offV + (rng.nextDouble() * 2.0 - 1.0) * 4.5, -12.0, 12.0);
                } else {
                    ru = halfLen;
                    rv = halfWid;
                }
                topCenterY = baseFloor + 2.0 + k * step;
                thickness = step + 2.2;
            }
            double tiltU = (rng.nextDouble() * 2.0 - 1.0) * 0.07;
            double tiltV = (rng.nextDouble() * 2.0 - 1.0) * 0.06;
            double l2 = 0.07 + rng.nextDouble() * 0.09;
            double l3 = 0.05 + rng.nextDouble() * 0.08;
            double l4 = 0.02 + rng.nextDouble() * 0.05;
            layers[k] = new Layer(offU, offV, ru, rv, topCenterY, thickness, tiltU, tiltV,
                l2, rng.nextDouble() * Math.PI * 2.0,
                l3, rng.nextDouble() * Math.PI * 2.0,
                l4, rng.nextDouble() * Math.PI * 2.0);
        }
        return new LayeredRidge(cellX, cellZ, centerX, centerZ, yaw, layers);
    }

    public List<LayeredRidge> ridgesNear(int minX, int minZ, int maxX, int maxZ) {
        List<LayeredRidge> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX - RIDGE_QUERY_MARGIN, RIDGE_CELL);
        int cellMaxX = Math.floorDiv(maxX + RIDGE_QUERY_MARGIN, RIDGE_CELL);
        int cellMinZ = Math.floorDiv(minZ - RIDGE_QUERY_MARGIN, RIDGE_CELL);
        int cellMaxZ = Math.floorDiv(maxZ + RIDGE_QUERY_MARGIN, RIDGE_CELL);
        for (int cx = cellMinX; cx <= cellMaxX; cx++) {
            for (int cz = cellMinZ; cz <= cellMaxZ; cz++) {
                LayeredRidge ridge = ridgeAt(cx, cz);
                if (ridge != null && ridge.intersectsXZ(minX, minZ, maxX, maxZ)) {
                    out.add(ridge);
                }
            }
        }
        return out;
    }

    /** Nearest ridge site centre (for the /sonaria worldgen tundra command). */
    public LayeredRidge nearestRidge(int x, int z, int maxCellRadius) {
        int baseX = Math.floorDiv(x, RIDGE_CELL);
        int baseZ = Math.floorDiv(z, RIDGE_CELL);
        LayeredRidge best = null;
        double bestD = Double.MAX_VALUE;
        for (int r = 0; r <= maxCellRadius; r++) {
            for (int cx = baseX - r; cx <= baseX + r; cx++) {
                for (int cz = baseZ - r; cz <= baseZ + r; cz++) {
                    if (r > 0 && Math.abs(cx - baseX) != r && Math.abs(cz - baseZ) != r) {
                        continue;
                    }
                    LayeredRidge ridge = ridgeAt(cx, cz);
                    if (ridge == null) {
                        continue;
                    }
                    double dx = ridge.centerX - x;
                    double dz = ridge.centerZ - z;
                    double d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = ridge;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------------------------------------
    // Ponds
    // ---------------------------------------------------------------------------------------------

    public final class TundraPond {
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        public final double radius;
        public final double aspect;
        private final double cos;
        private final double sin;
        public final int waterLevel;
        private final double floorY;
        private final double offX;
        private final double offZ;
        private final double off2X;
        private final double off2Z;
        private final double phase;
        private final double outerRadius;

        TundraPond(long cellX, long cellZ, double centerX, double centerZ, double radius, double aspect, double cos,
                   double sin, int waterLevel, double floorY, double offX, double offZ, double off2X, double off2Z,
                   double phase) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.aspect = aspect;
            this.cos = cos;
            this.sin = sin;
            this.waterLevel = waterLevel;
            this.floorY = floorY;
            this.offX = offX;
            this.offZ = offZ;
            this.off2X = off2X;
            this.off2Z = off2Z;
            this.phase = phase;
            this.outerRadius = Math.max(radius, radius * aspect) * (POND_HEIGHT_INFLUENCE / 0.78) + 8.0;
        }

        public double shapeDistance(double px, double pz) {
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double a = u / this.radius;
            double b = v / (this.radius * this.aspect);
            double rad = Math.sqrt(a * a + b * b);
            if (rad < 1.0e-6) {
                return 0.0;
            }
            double theta = Math.atan2(v / (this.radius * this.aspect), u / this.radius);
            double shape = 1.0
                + 0.17 * TundraField.this.noise.noise2(px * 0.060 + this.offX, pz * 0.060 + this.offZ)
                + 0.08 * TundraField.this.noise.noise2(px * 0.14 + this.off2X, pz * 0.14 + this.off2Z)
                + 0.07 * Math.sin(3.0 * theta + this.phase);
            return rad * Math.max(0.78, Math.min(1.30, shape));
        }

        public double adjustHeight(double base, double s) {
            if (s >= POND_HEIGHT_INFLUENCE) {
                return base;
            }
            double bank = Math.max(this.waterLevel, Math.min(base, this.waterLevel + 2.4));
            if (s < 0.84) {
                double t = smoothstep(0.18, 0.84, s);
                return this.floorY + (this.waterLevel - 0.9 - this.floorY) * t;
            }
            if (s < 1.04) {
                double t = smoothstep(0.84, 1.04, s);
                return (this.waterLevel - 0.9) + (bank - (this.waterLevel - 0.9)) * t;
            }
            double shoreFloor = Math.max(base, this.waterLevel);
            if (s < POND_INFLUENCE) {
                double t = smoothstep(1.04, POND_INFLUENCE, s);
                return bank + (shoreFloor - bank) * t;
            }
            double t = smoothstep(POND_INFLUENCE, POND_HEIGHT_INFLUENCE, s);
            return shoreFloor + (base - shoreFloor) * t;
        }

        boolean mayAffect(int minX, int minZ, int maxX, int maxZ) {
            double cx = clamp(this.centerX, minX, maxX + 1.0);
            double cz = clamp(this.centerZ, minZ, maxZ + 1.0);
            double dx = cx - this.centerX;
            double dz = cz - this.centerZ;
            return dx * dx + dz * dz <= this.outerRadius * this.outerRadius;
        }
    }

    private TundraPond pondAt(long cellX, long cellZ) {
        long key = (cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Optional<TundraPond> cached = this.pondCache.get(key);
        if (cached == null) {
            if (this.pondCache.size() > CACHE_LIMIT) {
                this.pondCache.clear();
            }
            cached = Optional.ofNullable(computePond(cellX, cellZ));
            this.pondCache.put(key, cached);
        }
        return cached.orElse(null);
    }

    private TundraPond computePond(long cellX, long cellZ) {
        SiteRandom rng = new SiteRandom(mix(mix(this.seed, POND_SALT, cellX, cellZ), 0x7F4A7C15L, 0L, 0L));
        if (rng.nextDouble() > POND_CHANCE) {
            return null;
        }
        double centerX = cellX * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 26.0;
        double centerZ = cellZ * POND_CELL + POND_CELL * 0.5 + (rng.nextDouble() * 2.0 - 1.0) * 26.0;
        double sizeRoll = rng.nextDouble();
        double radius;
        if (sizeRoll < 0.48) {
            radius = 9.0 + rng.nextDouble() * 5.0;
        } else if (sizeRoll < 0.82) {
            radius = 14.0 + rng.nextDouble() * 7.0;
        } else {
            radius = 20.0 + rng.nextDouble() * 7.0;
        }
        double aspect = 0.55 + rng.nextDouble() * 0.42;
        double reach = Math.max(radius, radius * aspect) * 2.6 + 22.0;
        if (this.borderGrid > 0 && BiomeBorderField.withinBorderClearance(centerX, centerZ, this.borderGrid, reach)) {
            return null;
        }
        double angle = rng.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double minRim = Double.MAX_VALUE;
        double rimScale = radius * 1.48;
        for (int i = 0; i < 32; i++) {
            double theta = i * (Math.PI * 2.0 / 32.0);
            double u = Math.cos(theta) * rimScale;
            double v = Math.sin(theta) * rimScale * aspect;
            double px = centerX + u * cos - v * sin;
            double pz = centerZ + u * sin + v * cos;
            minRim = Math.min(minRim, this.baseHeight((int) Math.floor(px), (int) Math.floor(pz)));
        }
        int waterLevel = (int) Math.floor(minRim) - 1;
        double centerHeight = this.baseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        double floorY = Math.min(waterLevel - 2.4, centerHeight - 0.7);
        double offX = rng.nextDouble() * 200.0 - 100.0;
        double offZ = rng.nextDouble() * 200.0 - 100.0;
        double off2X = rng.nextDouble() * 200.0 - 100.0;
        double off2Z = rng.nextDouble() * 200.0 - 100.0;
        double phase = rng.nextDouble() * Math.PI * 2.0;
        TundraPond pond = new TundraPond(cellX, cellZ, centerX, centerZ, radius, aspect, cos, sin, waterLevel,
            floorY, offX, offZ, off2X, off2Z, phase);
        return pond;
    }

    public List<TundraPond> pondsNear(int minX, int minZ, int maxX, int maxZ) {
        List<TundraPond> out = new ArrayList<>();
        int cellMinX = Math.floorDiv(minX, POND_CELL);
        int cellMaxX = Math.floorDiv(maxX, POND_CELL);
        int cellMinZ = Math.floorDiv(minZ, POND_CELL);
        int cellMaxZ = Math.floorDiv(maxZ, POND_CELL);
        for (int cx = cellMinX - 1; cx <= cellMaxX + 1; cx++) {
            for (int cz = cellMinZ - 1; cz <= cellMaxZ + 1; cz++) {
                TundraPond pond = pondAt(cx, cz);
                if (pond != null && pond.mayAffect(minX, minZ, maxX, maxZ)) {
                    out.add(pond);
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Column planning / terrain materials
    // ---------------------------------------------------------------------------------------------

    public record ColumnPlan(
        double baseHeight,
        double height,
        int groundTop,
        int topSolid,
        int waterLevel,
        TundraPond pond,
        double pondDistance,
        boolean snowTop,
        LayeredRidge[] ridges
    ) {
    }

    public ColumnPlan planColumn(int x, int z, List<TundraPond> ponds, List<LayeredRidge> ridges) {
        double base = this.baseHeight(x, z);
        TundraPond activePond = null;
        double activeS = Double.MAX_VALUE;
        for (TundraPond pond : ponds) {
            double s = pond.shapeDistance(x + 0.5, z + 0.5);
            if (s < POND_HEIGHT_INFLUENCE && s < activeS) {
                activePond = pond;
                activeS = s;
            }
        }
        double height = base;
        if (activePond != null) {
            height = activePond.adjustHeight(base, activeS);
        }
        int groundTop = (int) Math.floor(height);
        int waterLevel = Integer.MIN_VALUE;
        if (activePond != null && activeS < POND_INFLUENCE && groundTop < activePond.waterLevel) {
            waterLevel = activePond.waterLevel;
        }
        List<LayeredRidge> hit = new ArrayList<>();
        int ridgeTop = Integer.MIN_VALUE;
        for (LayeredRidge ridge : ridges) {
            if (x + 0.5 < ridge.minX || x + 0.5 > ridge.maxX || z + 0.5 < ridge.minZ || z + 0.5 > ridge.maxZ) {
                continue;
            }
            int top = ridge.topBlockY(x, z);
            if (top > Integer.MIN_VALUE) {
                hit.add(ridge);
                ridgeTop = Math.max(ridgeTop, top);
            }
        }
        int topSolid = Math.max(groundTop, ridgeTop);
        double altitude = clamp((topSolid - 78.0) / 20.0, 0.0, 1.0);
        double snowNoise = 0.68 * this.noise.noise2(x * 0.018 + 17.3, z * 0.018 - 8.4)
            + 0.27 * this.noise.noise2(x * 0.045 - 4.2, z * 0.045 + 7.1)
            + 0.05 * this.noise.noise2(x * 0.12 + 1.1, z * 0.12 - 5.5);
        boolean snowTop = snowNoise + 0.30 * altitude > 0.38;
        return new ColumnPlan(base, height, groundTop, topSolid, waterLevel, activePond, activeS, snowTop,
            hit.toArray(new LayeredRidge[0]));
    }

    public ColumnPlan planColumn(int x, int z) {
        return this.planColumn(x, z, this.pondsNear(x, z, x, z), this.ridgesNear(x, z, x, z));
    }

    public int terrainMaterial(ColumnPlan plan, int x, int y, int z) {
        if (y <= MIN_Y) {
            return BEDROCK;
        }
        if (y <= MIN_Y + 3) {
            return y == MIN_Y || hashRoll(this.seed ^ 0x51B0A7L, x, y, z) < 0.5 ? BEDROCK : STONE;
        }
        if (y > plan.topSolid) {
            if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
                return WATER;
            }
            return AIR;
        }
        if (y <= plan.groundTop) {
            return this.groundMaterial(plan, x, y, z);
        }
        if (this.ridgeSolid(plan, x, y, z)) {
            if (y == plan.topSolid) {
                return plan.snowTop ? SNOW_BLOCK : this.surfaceSoil(x, z);
            }
            return this.rockBandMaterial(x, y, z);
        }
        if (plan.waterLevel != Integer.MIN_VALUE && y <= plan.waterLevel) {
            return WATER;
        }
        return AIR;
    }

    private boolean ridgeSolid(ColumnPlan plan, int x, int y, int z) {
        for (LayeredRidge ridge : plan.ridges) {
            if (ridge.containsBlock(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    private int groundMaterial(ColumnPlan plan, int x, int y, int z) {
        int depth = plan.groundTop - y;
        if (plan.pond != null && plan.pondDistance < POND_INFLUENCE) {
            if (plan.pondDistance < 1.12) {
                if (depth == 0) {
                    return plan.pondDistance < 0.52 ? CLAY : GRAVEL;
                }
                if (depth <= 2) {
                    return GRAVEL;
                }
                if (depth <= 4) {
                    return CLAY;
                }
                return this.rockBandMaterial(x, y, z);
            }
            if (depth == 0) {
                return this.surfaceSoil(x, z);
            }
            if (depth <= 3) {
                return DIRT;
            }
            if (depth <= 5) {
                return GRAVEL;
            }
            return this.rockBandMaterial(x, y, z);
        }
        if (depth == 0) {
            return plan.snowTop ? SNOW_BLOCK : this.surfaceSoil(x, z);
        }
        if (depth <= 3) {
            double patch = this.noise.noise2(x * 0.06 + 11.0, z * 0.06 - 4.0);
            if (patch > 0.35) {
                return PODZOL;
            }
            if (patch > 0.12) {
                return COARSE_DIRT;
            }
            if (patch < -0.42) {
                return GRAVEL;
            }
            return DIRT;
        }
        if (depth <= 5) {
            return DIRT;
        }
        return this.rockBandMaterial(x, y, z);
    }

    private int surfaceSoil(int x, int z) {
        double broad = this.noise.noise2(x * 0.026 + 17.3, z * 0.026 - 8.4);
        double patch = this.noise.noise2(x * 0.075 - 5.6, z * 0.075 + 12.1);
        if (broad > 0.34) {
            return MOSS;
        }
        if (broad > 0.12) {
            return GRASS;
        }
        if (broad < -0.36) {
            return PODZOL;
        }
        if (patch > 0.48) {
            return COARSE_DIRT;
        }
        if (patch < -0.46) {
            return GRAVEL;
        }
        return GRASS;
    }

    private int rockBandMaterial(int x, int y, int z) {
        double band = y + 2.6 * this.noise.noise2(x * 0.013 + 5.7, z * 0.013 - 2.1)
            + 0.8 * this.noise.noise2(x * 0.042 - 8.3, z * 0.042 + 3.9);
        int idx = Math.floorMod((int) Math.floor(band), 10);
        int mat = switch (idx) {
            case 1, 8 -> TUFF;
            case 3, 7 -> ANDESITE;
            case 4 -> DEEPSLATE;
            case 6 -> MOSSY_COBBLE;
            default -> STONE;
        };
        if (mat == STONE && this.noise.noise2(x * 0.030 + 31.0, z * 0.030 - 12.0) > 0.44 && y > 78) {
            return MOSSY_COBBLE;
        }
        return mat;
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static double hashRoll(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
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

    private static final class SiteRandom {
        private long state;

        SiteRandom(long seed) {
            this.state = seed;
        }

        long nextLong() {
            this.state += 0x9E3779B97F4A7C15L;
            long z = this.state;
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        double nextDouble() {
            return (this.nextLong() >>> 11) * 0x1.0p-53;
        }

        int nextInt(int bound) {
            return (int) Math.floorMod(this.nextLong(), (long) bound);
        }
    }
}
