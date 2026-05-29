package org.daylight.sonariaworld.neoforge.datagen;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistrySetBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider;
import org.daylight.sonariaworld.SonariaWorld;
import org.daylight.sonariaworld.worldgen.ModBiomes;
import org.daylight.sonariaworld.worldgen.ModWorldPresets;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

//public class ModDatapackProvider extends DatapackBuiltinEntriesProvider {
//    public static final RegistrySetBuilder BUILDER = new RegistrySetBuilder()
//            .add(Registries.BIOME, ModBiomes::bootstrap)
//            .add(Registries.WORLD_PRESET, ModWorldPresets::bootstrap);
//
//    public ModDatapackProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
//        super(output, registries, BUILDER, Set.of(SonariaWorld.MOD_ID));
//    }
//}
