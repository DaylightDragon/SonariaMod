package org.daylight.sonariaworld.neoforge.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.daylight.sonariaworld.SonariaWorldCommon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Dynamic biome source that automatically includes every biome in the {@code sonariaworld} namespace.
 *
 * <p>Newly added mod biomes are picked up from the datapack biome registry without editing any preset JSON.
 * The Overworld is split into 512x512 block regions (multiples of chunks, so no chunk straddles a biome border);
 * region (cx, cz) uses {@code floorMod(cx + cz, biomeCount)} of the sorted mod-biome list, so every mod biome appears
 * in a regular pattern and adjacent regions use different biomes whenever at least two exist.</p>
 *
 * <p>World presets are decoded while the worldgen datapack registry is still loading, at which point the biome
 * context is a {@code ConcurrentHolderGetter} (not a listable {@link HolderLookup}). The actual biome list is
 * therefore resolved on first use at runtime: from the frozen lookup when the preset was loaded with one, or from
 * the active server's frozen registry access otherwise (integrated-server world creation uses the preset instance
 * decoded during datapack loading directly).</p>
 */
public final class AllModBiomesBiomeSource extends BiomeSource {
    /** Block size of one biome region; multiple of 16 so chunks never cross biome borders. */
    public static final int REGION_BLOCKS = 512;
    /** Maximum noise warp applied to chunk-aligned biome region borders (blocks); wider corridors use this margin. */
    public static final double MAX_BORDER_WARP = 44.0;

    public static final MapCodec<AllModBiomesBiomeSource> CODEC = RecordCodecBuilder.mapCodec(
        instance -> instance.group(
            RegistryOps.retrieveGetter(Registries.BIOME)
        ).apply(instance, AllModBiomesBiomeSource::new)
    );

    private final HolderGetter<Biome> getter;
    private volatile Object cachedLookupKey;
    private volatile List<Holder<Biome>> cachedModBiomes;

    public AllModBiomesBiomeSource(HolderGetter<Biome> getter) {
        this.getter = getter;
    }

    public HolderGetter<Biome> getter() {
        return this.getter;
    }

    @Override
    protected MapCodec<AllModBiomesBiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return this.modBiomes().stream();
    }

    /** Biome for a world block position; evaluated at the containing chunk centre so whole chunks stay single-biome. */
    public Holder<Biome> biomeAtBlock(int blockX, int blockZ) {
        return this.biomeAtChunkCenter(blockX, blockZ);
    }

    /** Biome for a noise/quart position; quantised to the containing chunk centre to keep biome borders chunk-aligned. */
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
        return this.biomeAtChunkCenter(quartX << 2, quartZ << 2);
    }

    private Holder<Biome> biomeAtChunkCenter(int blockX, int blockZ) {
        List<Holder<Biome>> biomes = this.modBiomes();
        if (biomes.isEmpty()) {
            throw new IllegalStateException("No sonariaworld biomes are loaded for " + SonariaWorldCommon.MOD_ID);
        }
        int chunkX = Math.floorDiv(blockX, 16);
        int chunkZ = Math.floorDiv(blockZ, 16);
        double centerX = chunkX * 16.0 + 8.0;
        double centerZ = chunkZ * 16.0 + 8.0;
        double wx = centerX + warpX(centerX, centerZ);
        double wz = centerZ + warpZ(centerX, centerZ);
        int cellX = Math.floorDiv((int) Math.floor(wx), REGION_BLOCKS);
        int cellZ = Math.floorDiv((int) Math.floor(wz), REGION_BLOCKS);
        int index = Math.floorMod(cellX + cellZ, biomes.size());
        return biomes.get(index);
    }

    private static double warpX(double x, double z) {
        return 26.0 * valueNoise(x * 0.0045 + 11.3, z * 0.0045 - 7.1)
            + 14.0 * valueNoise(x * 0.0110 - 3.2, z * 0.0110 + 5.8);
    }

    private static double warpZ(double x, double z) {
        return 26.0 * valueNoise(x * 0.0045 - 21.7, z * 0.0045 + 9.4)
            + 14.0 * valueNoise(x * 0.0110 + 7.6, z * 0.0110 - 14.1);
    }

    private static double valueNoise(double x, double z) {
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        double fx = x - xi;
        double fz = z - zi;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);
        double n00 = hashUnit(xi, zi);
        double n10 = hashUnit(xi + 1, zi);
        double n01 = hashUnit(xi, zi + 1);
        double n11 = hashUnit(xi + 1, zi + 1);
        double a = n00 + (n10 - n00) * u;
        double b = n01 + (n11 - n01) * u;
        return a + (b - a) * v;
    }

    private static double hashUnit(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }

    private List<Holder<Biome>> modBiomes() {
        Object key = this.lookupKey();
        List<Holder<Biome>> cached = this.cachedModBiomes;
        if (cached != null && key == this.cachedLookupKey) {
            return cached;
        }
        synchronized (this) {
            cached = this.cachedModBiomes;
            if (cached == null || key != this.cachedLookupKey) {
                HolderLookup<Biome> lookup = resolveLookup(key);
                List<Holder<Biome>> found = new ArrayList<>();
                lookup.listElements()
                    .filter(ref -> ref.key().identifier().getNamespace().equals(SonariaWorldCommon.MOD_ID))
                    .sorted(Comparator.comparing(ref -> ref.key().identifier().toString()))
                    .forEach(found::add);
                cached = List.copyOf(found);
                this.cachedLookupKey = key;
                this.cachedModBiomes = cached;
            }
            return cached;
        }
    }

    /** Stable cache key: the decoded lookup itself, or the active server when decoding used a concurrent getter. */
    private Object lookupKey() {
        if (this.getter instanceof HolderLookup<?>) {
            return this.getter;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            return server;
        }
        throw new IllegalStateException("No biome registry available yet for " + SonariaWorldCommon.MOD_ID + " biome source");
    }

    @SuppressWarnings("unchecked")
    private static HolderLookup<Biome> resolveLookup(Object key) {
        if (key instanceof HolderLookup<?> lookup) {
            return (HolderLookup<Biome>) lookup;
        }
        if (key instanceof MinecraftServer server) {
            return server.registryAccess().lookupOrThrow(Registries.BIOME);
        }
        throw new IllegalStateException("Unexpected biome lookup key: " + key);
    }

    @Override
    public NoiseBiomeResolver createResolver(Climate.Sampler sampler) {
        return (quartX, quartY, quartZ) -> this.biomeAtChunkCenter(quartX << 2, quartZ << 2);
    }
}
