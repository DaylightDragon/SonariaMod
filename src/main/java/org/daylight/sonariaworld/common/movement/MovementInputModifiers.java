package org.daylight.sonariaworld.common.movement;

/**
 * Vanilla input modifiers captured by the client adapter so controllers can reproduce
 * LocalPlayer#modifyInput without depending on Minecraft client classes.
 */
public record MovementInputModifiers(
    boolean movingSlowly,
    float sneakingSpeedFactor,
    boolean usingItem,
    float itemUseSpeedMultiplier
) {
    public static final MovementInputModifiers NONE = new MovementInputModifiers(false, 1.0f, false, 1.0f);
}
