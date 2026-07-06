package org.daylight.sonariaworld.fabric;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.daylight.sonariaworld.common.DistDetector;

public class FabricDistDetector implements DistDetector {
    private final boolean client = FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;

    @Override
    public boolean isClient() {
        return client;
    }

    @Override
    public boolean isServer() {
        return !client;
    }
}

