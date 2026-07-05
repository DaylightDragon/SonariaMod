package org.daylight.sonariaworld.fabric;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.daylight.sonariaworld.SonariaWorld;
import net.fabricmc.api.ModInitializer;

public final class SonariaWorldFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        // This code runs as soon as Minecraft is in a mod-load-ready state.
        // However, some things (like resources) may still be uninitialized.
        // Proceed with mild caution.

        // Run our common setup.
        SonariaWorld.init();
    }
}
