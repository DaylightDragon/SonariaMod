package org.daylight.sonariaworld.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java analytic model for the Tundra biome: cold rolling olive-green hills, long layered mountain ridges with
 * twisted angular-lobe terraces and broad curved overhanging arc balconies (flat snowy/sheltered shelves), flat organic
 * tundra ponds, sparse lowland snow patches with heavy snow caps on upper slopes and gray-green rock strata. Overhang
 * gaps under arc balconies give open flat-floored shelters; the shared river system can also carve tundra rivers.
 */
public final class TundraField {
    public static final int MIN_Y = -64;
    public static final int MAX_Y = 240;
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
    private static final int RIDGE_QUERY_MARGIN = 310;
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
        private static final int ARC_SAMPLES = 128;
        public final long cellX;
        public final long cellZ;
        public final double centerX;
        public final double centerZ;
        private final double cos;
        private final double sin;
        private final double halfLen;
        private final double halfWid;
        private final int baseFloor;
        private final double peak;
        private final double step;
        private final double tiltU;
        private final double tiltV;
        private final double bend;
        private final double twist;
        private final double skyPhase1;
        private final double skyPhase2;
        private final double heightPhase2;
        private final double heightPhase3;
        private final double[] lobeAmp;
        private final double[] lobePhase;
        private final Shelf[] shelves;
        private final double[] arcTable;
        private final double[] rampS0;
        private final double[] rampAmp;
        private final double[] rampWidth;
        public final int layerCount;
        public final double minX;
        public final double maxX;
        public final double minZ;
        public final double maxZ;
        public final double minY;
        public final double maxY;
        public final int topMax;

        LayeredRidge(long cellX, long cellZ, double centerX, double centerZ, double yaw, double halfLen,
                     double halfWid, int baseFloor, double peak, double step, double tiltU, double tiltV,
                     double bend, double twist, double skyPhase1, double skyPhase2, double heightPhase2,
                     double heightPhase3, double[] lobeAmp, double[] lobePhase, Shelf[] shelves,
                     double[] rampTheta, double[] rampAmp, double[] rampWidth) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.cos = Math.cos(yaw);
            this.sin = Math.sin(yaw);
            this.halfLen = halfLen;
            this.halfWid = halfWid;
            this.baseFloor = baseFloor;
            this.peak = peak;
            this.step = step;
            this.tiltU = tiltU;
            this.tiltV = tiltV;
            this.bend = bend;
            this.twist = twist;
            this.skyPhase1 = skyPhase1;
            this.skyPhase2 = skyPhase2;
            this.heightPhase2 = heightPhase2;
            this.heightPhase3 = heightPhase3;
            this.lobeAmp = lobeAmp;
            this.lobePhase = lobePhase;
            this.shelves = shelves;
            this.rampAmp = rampAmp;
            this.rampWidth = rampWidth;
            this.arcTable = new double[ARC_SAMPLES + 1];
            double acc = 0.0;
            double stepTheta = Math.PI / ARC_SAMPLES;
            for (int i = 1; i <= ARC_SAMPLES; i++) {
                double t0 = (i - 1) * stepTheta;
                double tm = t0 + stepTheta * 0.5;
                double t1 = i * stepTheta;
                acc += stepTheta / 6.0 * (this.arcRate(t0) + 4.0 * this.arcRate(tm) + this.arcRate(t1));
                this.arcTable[i] = acc;
            }
            this.rampS0 = new double[rampTheta.length];
            for (int i = 0; i < rampTheta.length; i++) {
                this.rampS0[i] = this.arcCoord(rampTheta[i]);
            }
            this.layerCount = Math.max(1, (int) Math.floor(peak / step));
            double lobeMax = 1.0;
            for (double a : lobeAmp) {
                lobeMax += Math.abs(a);
            }
            double maxProtrude = 0.0;
            for (Shelf s : shelves) {
                maxProtrude = Math.max(maxProtrude, s.protrude);
            }
            double extra = maxProtrude + 10.0;
            double uExt = halfLen * lobeMax + extra;
            double vExt = halfWid * lobeMax + Math.abs(bend) + extra;
            double ex = Math.abs(this.cos) * uExt + Math.abs(this.sin) * vExt;
            double ez = Math.abs(this.sin) * uExt + Math.abs(this.cos) * vExt;
            this.minX = centerX - ex;
            this.maxX = centerX + ex;
            this.minZ = centerZ - ez;
            this.maxZ = centerZ + ez;
            double tiltExt = Math.abs(tiltU) * halfLen * lobeMax
                + Math.abs(tiltV) * (halfWid * lobeMax + Math.abs(bend));
            this.minY = baseFloor - 40.0;
            this.maxY = baseFloor + 2.0 + peak + tiltExt + 30.0;
            this.topMax = (int) Math.floor(this.maxY);
        }

        public boolean intersectsXZ(int minX, int minZ, int maxX, int maxZ) {
            return this.maxX >= minX && this.minX <= maxX + 1.0 && this.maxZ >= minZ && this.minZ <= maxZ + 1.0;
        }

        private double arcRate(double theta) {
            double a = this.halfLen * Math.sin(theta);
            double b = this.halfWid * Math.cos(theta);
            return Math.sqrt(a * a + b * b);
        }

        /** Signed physical arc coordinate along the base ellipse from theta=0 (ridge tip); units are blocks. */
        private double arcCoord(double theta) {
            boolean neg = theta < 0.0;
            double abs = Math.min(Math.PI, Math.abs(theta));
            double pos = abs / Math.PI * ARC_SAMPLES;
            int idx = (int) pos;
            if (idx >= ARC_SAMPLES) {
                double v = this.arcTable[ARC_SAMPLES];
                return neg ? -v : v;
            }
            double frac = pos - idx;
            double v = this.arcTable[idx] + (this.arcTable[idx + 1] - this.arcTable[idx]) * frac;
            return neg ? -v : v;
        }

        /** Normalised ellipse coordinates around the bent ridge spine; out[0]=theta, out[1]=rad. */
        private double contourD(double u, double v, double[] out) {
            double un = u / this.halfLen;
            double c = 1.0 - un * un;
            double spine = c > 0.0 ? this.bend * c : 0.0;
            double qu = un;
            double qv = (v - spine) / this.halfWid;
            double rad = Math.sqrt(qu * qu + qv * qv);
            double theta = Math.atan2(qv, qu);
            double edge = this.edgeAt(theta, rad);
            if (out != null) {
                out[0] = theta;
                out[1] = rad;
            }
            return rad / edge;
        }

        /** Angular-lobe contour with a twist: upper/lower contours rotate, so terraces spiral instead of nesting. */
        private double edgeAt(double theta, double rad) {
            double turned = theta + this.twist * rad;
            double edge = 1.0;
            edge += this.lobeAmp[0] * Math.cos(2.0 * turned + this.lobePhase[0]);
            edge += this.lobeAmp[1] * Math.cos(3.0 * turned + this.lobePhase[1]);
            edge += this.lobeAmp[2] * Math.cos(4.0 * turned + this.lobePhase[2]);
            return Math.max(0.55, edge);
        }

        /** Multi-summit longitudinal profile: ridges have 2-3 uneven crests instead of a single round dome. */
        private double skyline(double u) {
            double un = u / this.halfLen;
            return 0.84
                + 0.10 * Math.cos(un * Math.PI * 2.3 + this.skyPhase1)
                + 0.06 * Math.cos(un * Math.PI * 4.4 + this.skyPhase2);
        }

        /** Angular height modulation makes slopes/shelves descend around the flanks instead of staying level rings. */
        private double heightFactor(double theta) {
            return 0.86
                + 0.09 * Math.cos(2.0 * theta + this.heightPhase2)
                + 0.05 * Math.cos(3.0 * theta + this.heightPhase3);
        }

        private double localMax(double u, double theta) {
            return this.peak * this.skyline(u) * this.heightFactor(theta);
        }

        /**
         * Localized ramp bias (in floor units) applied along the mountain's long flanks (not radially from the
         * summit/tips). Smooth cosine bumps are placed in arc-length coordinates along the side contours so
         * selected terrace transitions stretch into ~20-24 degree ramps/descents along the mountain side while
         * the rest of the ridge keeps its stepped floors. Side weight suppresses the effect near ridge tips.
         */
        private double rampBias(double theta, double rad) {
            if (rad <= 1.0e-6) {
                return 0.0;
            }
            double side = smoothstep(0.22, 0.55, Math.abs(Math.sin(theta)));
            if (side <= 0.0) {
                return 0.0;
            }
            double arc = this.arcCoord(theta);
            double bias = 0.0;
            for (int i = 0; i < this.rampS0.length; i++) {
                double ds = rad * (arc - this.rampS0[i]);
                double x = ds / this.rampWidth[i];
                if (x > -1.0 && x < 1.0) {
                    bias += this.rampAmp[i] * 0.5 * (1.0 + Math.cos(Math.PI * x));
                }
            }
            return bias * side;
        }

        private double rawMountainHeight(double u, double theta, double d) {
            if (d >= 1.0) {
                return Double.NEGATIVE_INFINITY;
            }
            return this.localMax(u, theta) * (1.0 - Math.pow(d, 1.12));
        }

        private double terraceHeight(double u, double v, double theta, double rad, double d) {
            double raw = this.rawMountainHeight(u, theta, d);
            if (raw == Double.NEGATIVE_INFINITY) {
                return Double.NEGATIVE_INFINITY;
            }
            double t = raw / this.step + this.rampBias(theta, rad);
            double tier = Math.floor(t);
            double frac = t - tier;
            double riser = smoothstep(0.0, 0.30, frac);
            return 2.0 + this.step * (tier + riser) + this.tiltU * u + this.tiltV * v;
        }

        /**
         * Top Y of an active overhanging arc balcony, or NaN. Balconies follow their terrace contour
         * (including skyline/tilt/warp/ramp bias) and protrude a constant block distance over a curved arc segment.
         */
        private double activeShelfTop(Shelf s, double u, double v, double theta, double rad, double d) {
            double localPeak = this.localMax(u, theta);
            double targetRaw = (s.level - 0.55 - this.rampBias(theta, rad)) * this.step;
            if (targetRaw <= 0.0 || targetRaw >= localPeak * 0.96 || localPeak <= 0.0) {
                return Double.NaN;
            }
            double innerD = Math.pow(Math.max(0.0, 1.0 - targetRaw / localPeak), 1.0 / 1.12);
            if (d < innerD - 0.055) {
                return Double.NaN;
            }
            double arc = Math.cos(s.freq * theta + s.phase);
            double rawMask = (arc - s.threshold) / (1.0 - s.threshold);
            if (rawMask <= 0.0) {
                return Double.NaN;
            }
            double mask = rawMask >= 1.0 ? 1.0 : rawMask * rawMask * (3.0 - 2.0 * rawMask);
            double edge = this.edgeAt(theta, innerD);
            double ct = Math.cos(theta);
            double st = Math.sin(theta);
            double rlen = Math.sqrt(this.halfLen * ct * this.halfLen * ct + this.halfWid * st * this.halfWid * st);
            double allowed = innerD + (s.protrude * mask) / (Math.max(8.0, rlen) * edge);
            if (d > allowed) {
                return Double.NaN;
            }
            return this.baseFloor + 2.0 + s.level * this.step - 0.45 + this.tiltU * u + this.tiltV * v;
        }

        /** Top solid block Y at a column (MIN_VALUE if no ridge terrain/shelf covers it). */
        public int topBlockY(int x, int z) {
            double px = x + 0.5;
            double pz = z + 0.5;
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ) {
                return Integer.MIN_VALUE;
            }
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double[] tr = new double[2];
            double d = this.contourD(u, v, tr);
            double theta = tr[0];
            double rad = tr[1];
            int best = Integer.MIN_VALUE;
            double h = this.terraceHeight(u, v, theta, rad, d);
            if (h != Double.NEGATIVE_INFINITY) {
                best = this.baseFloor + (int) Math.floor(h - 0.5);
            }
            for (Shelf s : this.shelves) {
                double top = this.activeShelfTop(s, u, v, theta, rad, d);
                if (!Double.isNaN(top)) {
                    int sy = (int) Math.floor(top - 0.5);
                    if (sy > best) {
                        best = sy;
                    }
                }
            }
            return best;
        }

        /** True if the point (block x,y,z) lies inside the terraced ridge or one of its arc balconies. */
        public boolean containsBlock(int x, int y, int z) {
            double px = x + 0.5;
            double py = y + 0.5;
            double pz = z + 0.5;
            if (px < this.minX || px > this.maxX || pz < this.minZ || pz > this.maxZ
                || py < this.minY || py > this.maxY) {
                return false;
            }
            double dx = px - this.centerX;
            double dz = pz - this.centerZ;
            double u = dx * this.cos + dz * this.sin;
            double v = -dx * this.sin + dz * this.cos;
            double[] tr = new double[2];
            double d = this.contourD(u, v, tr);
            double theta = tr[0];
            double rad = tr[1];
            double h = this.terraceHeight(u, v, theta, rad, d);
            if (h != Double.NEGATIVE_INFINITY && py <= this.baseFloor + h) {
                return true;
            }
            for (Shelf s : this.shelves) {
                double top = this.activeShelfTop(s, u, v, theta, rad, d);
                if (!Double.isNaN(top) && py <= top && py >= top - s.thickness) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Shelf {
        final int level;
        final double protrude;
        final double freq;
        final double phase;
        final double threshold;
        final double thickness;

        Shelf(int level, double protrude, double freq, double phase, double threshold, double thickness) {
            this.level = level;
            this.protrude = protrude;
            this.freq = freq;
            this.phase = phase;
            this.threshold = threshold;
            this.thickness = thickness;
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
        double halfLen = 125.0 + rng.nextDouble() * 55.0;
        double halfWid = 40.0 + rng.nextDouble() * 20.0;
        if (this.borderGrid > 0) {
            int tundraIdx = BiomeBorderField.tundraIndex();
            int count = BiomeBorderField.biomeCount();
            if (tundraIdx >= 0 && count > 1
                && BiomeBorderField.lowBiomeIndexAt(centerX, centerZ, this.borderGrid, count) != tundraIdx) {
                return null;
            }
        }
        double yaw = rng.nextDouble() * Math.PI;
        double base = this.rawBaseHeight((int) Math.floor(centerX), (int) Math.floor(centerZ));
        int baseFloor = (int) Math.floor(base);
        double peak = 76.0 + rng.nextDouble() * 20.0;
        double step = 8.0 + rng.nextDouble() * 3.0;
        double tiltU = (rng.nextDouble() * 2.0 - 1.0) * 0.065;
        double tiltV = (rng.nextDouble() * 2.0 - 1.0) * 0.040;
        double bend = (rng.nextDouble() * 2.0 - 1.0) * halfLen * 0.18;
        double twist = (rng.nextDouble() * 2.0 - 1.0) * 0.75;
        double skyPhase1 = rng.nextDouble() * Math.PI * 2.0;
        double skyPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double heightPhase2 = rng.nextDouble() * Math.PI * 2.0;
        double heightPhase3 = rng.nextDouble() * Math.PI * 2.0;
        double[] lobeAmp = {
            0.07 + rng.nextDouble() * 0.08,
            0.04 + rng.nextDouble() * 0.06,
            0.015 + rng.nextDouble() * 0.035
        };
        double[] lobePhase = {
            rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0,
            rng.nextDouble() * Math.PI * 2.0
        };
        int maxLevel = Math.max(1, (int) Math.floor(peak / step));
        List<Shelf> shelves = new ArrayList<>();
        for (int k = 2; k <= maxLevel - 1; k++) {
            if (rng.nextDouble() > 0.62) {
                continue;
            }
            double protrude = 10.0 + rng.nextDouble() * 12.0;
            double freq = (rng.nextDouble() < 0.45) ? 1.0 : 2.0;
            double phase = rng.nextDouble() * Math.PI * 2.0;
            double threshold = -0.20 + rng.nextDouble() * 0.50;
            double thickness = 3.5 + rng.nextDouble() * 2.2;
            shelves.add(new Shelf(k, protrude, freq, phase, threshold, thickness));
        }
        double rampSlope = Math.tan(Math.toRadians(20.5));
        double biasSlope = rampSlope * 0.30 / step;
        int rampCount = 2 + rng.nextInt(2);
        double[] rampTheta = new double[rampCount];
        double[] rampAmp = new double[rampCount];
        double[] rampWidth = new double[rampCount];
        double sideSign = rng.nextDouble() < 0.5 ? -1.0 : 1.0;
        for (int i = 0; i < rampCount; i++) {
            if (i > 0) {
                sideSign = -sideSign;
            }
            double along = 0.30 + rng.nextDouble() * 0.40;
            double thetaC = sideSign * Math.PI * along;
            double ampSign = rng.nextDouble() < 0.5 ? -1.0 : 1.0;
            double amp = ampSign * (0.42 + rng.nextDouble() * 0.30);
            double width = Math.PI * Math.abs(amp) / (2.0 * biasSlope);
            rampTheta[i] = thetaC;
            rampAmp[i] = amp;
            rampWidth[i] = Math.max(30.0, Math.min(110.0, width));
        }
        return new LayeredRidge(cellX, cellZ, centerX, centerZ, yaw, halfLen, halfWid, baseFloor, peak, step,
            tiltU, tiltV, bend, twist, skyPhase1, skyPhase2, heightPhase2, heightPhase3, lobeAmp, lobePhase,
            shelves.toArray(new Shelf[0]), rampTheta, rampAmp, rampWidth);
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
        double altitude = clamp((topSolid - 80.0) / 50.0, 0.0, 1.0);
        double snowNoise = 0.68 * this.noise.noise2(x * 0.018 + 17.3, z * 0.018 - 8.4)
            + 0.27 * this.noise.noise2(x * 0.045 - 4.2, z * 0.045 + 7.1)
            + 0.05 * this.noise.noise2(x * 0.12 + 1.1, z * 0.12 - 5.5);
        boolean snowTop = snowNoise + 1.0 * altitude > 0.50;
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
