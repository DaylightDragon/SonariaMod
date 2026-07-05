package org.daylight.sonariaworld;

import net.neoforged.fml.loading.FMLEnvironment;

public class NeoForgeDistDetector implements DistDetector {
    private final boolean client = FMLEnvironment.getDist().isClient();

    @Override
    public boolean isClient() {
        return client;
    }

    @Override
    public boolean isServer() {
        return !client;
    }
}
