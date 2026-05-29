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
import java.util.List;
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
    public Holder<Biome> getNoiseBiome(
            int biomeX,
            int biomeY,
            int biomeZ,
            Climate.Sampler sampler
    ) {

        int scale = 16;

        int px = Math.floorMod(biomeX / scale, image.getWidth());
        int pz = Math.floorMod(biomeZ / scale, image.getHeight());

        int color = image.getPixel(px, pz);

        int r = ARGB.red(color);
        int g = ARGB.green(color);
        int b = ARGB.blue(color);

        if (b > 150) return this.ocean;
        if (r > 180) return this.desert;
        if (g > 120) return this.forest;

        return this.plains;
    }
}
