package org.daylight.sonariaworld.common.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Global (non per-species) tuning stored in {@code config/sonariaworld-startup.toml}.
 * Edit the generated TOML file and restart the game to apply changes.
 */
public final class SonariaConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.DoubleValue HYBRID_TURN_SPEED_MULTIPLIER;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Global movement tuning shared by all creatures.").push("movement");
        HYBRID_TURN_SPEED_MULTIPLIER = builder
            .comment("Multiplier applied to HYBRID body turn speed (creature turn_speed is multiplied by this number).",
                "1.0 = previous HYBRID speed; lower values make HYBRID turn slower and closer to TANK. Default: 0.65.")
            .defineInRange("hybrid_turn_speed_multiplier", 0.65D, 0.05D, 2.0D);
        builder.pop();
        SPEC = builder.build();
    }

    private SonariaConfig() {
    }

    public static float hybridTurnSpeedMultiplier() {
        return HYBRID_TURN_SPEED_MULTIPLIER.get().floatValue();
    }
}
