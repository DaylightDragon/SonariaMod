package org.daylight.sonariaworld.common.network;

import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.SonariaWorldCommon;

public final class NetworkIds {
    private NetworkIds() {
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, path);
    }
}
