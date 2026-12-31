package org.daylight.sonariaworld.common.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.core.animation.AnimationAssets;

/**
 * Global (non per-species) tuning stored as a mod asset in
 * {@code assets/sonariaworld/config.json}. Edit that JSON file and rebuild/restart to apply changes.
 */
public final class SonariaConfig {
    public static final String ASSET_PATH = "assets/sonariaworld/config.json";
    public static final double DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER = 0.65D;
    public static final double MIN_HYBRID_TURN_SPEED_MULTIPLIER = 0.05D;
    public static final double MAX_HYBRID_TURN_SPEED_MULTIPLIER = 2.0D;

    private static volatile Double cachedHybridTurnSpeedMultiplier;

    private SonariaConfig() {
    }

    public static float hybridTurnSpeedMultiplier() {
        return (float) hybridTurnSpeedMultiplierValue();
    }

    public static double hybridTurnSpeedMultiplierValue() {
        Double cached = cachedHybridTurnSpeedMultiplier;
        if (cached != null) {
            return cached;
        }
        synchronized (SonariaConfig.class) {
            if (cachedHybridTurnSpeedMultiplier == null) {
                cachedHybridTurnSpeedMultiplier = loadHybridTurnSpeedMultiplier();
            }
            return cachedHybridTurnSpeedMultiplier;
        }
    }

    private static double loadHybridTurnSpeedMultiplier() {
        try {
            JsonObject root = AnimationAssets.readJson(ASSET_PATH);
            JsonElement element = root.get("hybrid_turn_speed_multiplier");
            if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                SonariaWorldCommon.LOGGER.warn(
                    "Missing numeric 'hybrid_turn_speed_multiplier' in {}; using default {}",
                    ASSET_PATH, DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER);
                return DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER;
            }
            double value = element.getAsDouble();
            if (!Double.isFinite(value)) {
                SonariaWorldCommon.LOGGER.warn(
                    "Invalid 'hybrid_turn_speed_multiplier' in {}; using default {}",
                    ASSET_PATH, DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER);
                return DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER;
            }
            double clamped = Math.max(MIN_HYBRID_TURN_SPEED_MULTIPLIER,
                Math.min(MAX_HYBRID_TURN_SPEED_MULTIPLIER, value));
            if (clamped != value) {
                SonariaWorldCommon.LOGGER.warn(
                    "'hybrid_turn_speed_multiplier' {} in {} is outside [{}, {}]; clamped to {}",
                    value, ASSET_PATH, MIN_HYBRID_TURN_SPEED_MULTIPLIER, MAX_HYBRID_TURN_SPEED_MULTIPLIER, clamped);
            }
            return clamped;
        } catch (RuntimeException e) {
            SonariaWorldCommon.LOGGER.warn(
                "Failed to read {}; using default hybrid_turn_speed_multiplier {}",
                ASSET_PATH, DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER, e);
            return DEFAULT_HYBRID_TURN_SPEED_MULTIPLIER;
        }
    }
}
