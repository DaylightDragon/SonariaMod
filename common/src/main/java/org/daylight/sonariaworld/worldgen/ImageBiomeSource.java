package org.daylight.sonariaworld.worldgen;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import org.daylight.sonariaworld.SonariaWorld;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public class ImageBiomeSource extends BiomeSource {
    private final Holder<Biome> plains;
    private final Holder<Biome> desert;
    private final Holder<Biome> forest;
    private final Holder<Biome> ocean;

    private NativeImage image;

    public static final MapCodec<ImageBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Biome.CODEC.fieldOf("plains").forGetter(s -> s.plains),
                    Biome.CODEC.fieldOf("desert").forGetter(s -> s.desert),
                    Biome.CODEC.fieldOf("forest").forGetter(s -> s.forest),
                    Biome.CODEC.fieldOf("ocean").forGetter(s -> s.ocean)
            ).apply(instance, ImageBiomeSource::new)
    );

    // Цвета без альфа-канала
    private static final int COLOR_OCEAN  = 0x00A2E8;
    private static final int COLOR_PLAINS = 0xB5E61D;
    private static final int COLOR_FOREST = 0x22B14C;
    private static final int COLOR_DESERT = 0xFFC90E;

    private Map<Integer, Holder<Biome>> colorToBiome;

    private static ImageBiomeSource fromHolderSet(HolderSet<Biome> biomes) {
        List<Holder<Biome>> list = biomes.stream().toList();
        return new ImageBiomeSource(list.get(0), list.get(1), list.get(2), list.get(3));
    }

    public ImageBiomeSource(
            Holder<Biome> plains,
            Holder<Biome> desert,
            Holder<Biome> forest,
            Holder<Biome> ocean
    ) {
        this.plains = plains;
        this.desert = desert;
        this.forest = forest;
        this.ocean = ocean;

        this.colorToBiome = Map.of(
                COLOR_OCEAN,  ocean,
                COLOR_PLAINS, plains,
                COLOR_FOREST, forest,
                COLOR_DESERT, desert
        );

        loadImage();
    }

    private void loadImage() {
        String imagePath = "assets/" + SonariaWorld.MOD_ID + "/textures/worldgen/biome_map.png";

        try (InputStream stream = this.getClass().getClassLoader()
                .getResourceAsStream(imagePath)) {

            if (stream == null) {
                throw new RuntimeException("Biome map not found at: " + imagePath);
            }
            image = NativeImage.read(stream);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load biome map", e);
        }
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.of(plains, desert, forest, ocean);
    }

    @Override
    public Holder<Biome> getNoiseBiome(int biomeX, int biomeY, int biomeZ, Climate.Sampler sampler) {
        int scale = 4; // 1 пиксель = 4 биом-ячейки = 16 блоков (биомы в 4x масштабе)

        // Центральная точка
        float fx = (float) biomeX / scale;
        float fz = (float) biomeZ / scale;

        // Голосование 3x3 соседей с весами
        Map<Holder<Biome>, Float> votes = new HashMap<>();

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int px = Math.floorMod((int)(fx + dx), image.getWidth());
                int pz = Math.floorMod((int)(fz + dz), image.getHeight());

                float weight = (dx == 0 && dz == 0) ? 4f  // центр
                        : (dx == 0 || dz == 0) ? 2f  // стороны
                          : 1f;                          // углы

                Holder<Biome> biome = getBiomeForColor(image.getPixel(px, pz));
                votes.merge(biome, weight, Float::sum);
            }
        }

        // Возвращаем биом с наибольшим весом
        return votes.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(plains);
    }

    private Holder<Biome> getBiomeForColor(int argbPixel) {
        // NativeImage возвращает ABGR, переводим в RGB
        int r = ARGB.red(argbPixel);
        int g = ARGB.green(argbPixel);
        int b = ARGB.blue(argbPixel);
        int rgb = (r << 16) | (g << 8) | b;

        // Точное совпадение
        Holder<Biome> exact = colorToBiome.get(rgb);
        if (exact != null) return exact;

        // Ближайший цвет по евклидову расстоянию
        int bestDist = Integer.MAX_VALUE;
        Holder<Biome> best = plains;
        for (Map.Entry<Integer, Holder<Biome>> entry : colorToBiome.entrySet()) {
            int c = entry.getKey();
            int dr = r - ((c >> 16) & 0xFF);
            int dg = g - ((c >> 8)  & 0xFF);
            int db = b - ( c        & 0xFF);
            int dist = dr*dr + dg*dg + db*db;
            if (dist < bestDist) {
                bestDist = dist;
                best = entry.getValue();
            }
        }
        return best;
    }
}
