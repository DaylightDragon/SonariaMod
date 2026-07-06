package org.daylight.sonariaworld.neoforge;

import net.neoforged.fml.loading.FMLEnvironment;
import org.daylight.sonariaworld.common.DistDetector;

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
