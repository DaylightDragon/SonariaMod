package org.daylight.sonariaworld;

//? if fabric {
import net.fabricmc.api.ModInitializer;

public class SonariaWorldFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SonariaWorldCommon.LOGGER.info("Initializing {} on Fabric", SonariaWorldCommon.MOD_ID);
    }
}
//?}
