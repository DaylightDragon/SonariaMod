package org.daylight.sonariaworld.common.movement;

/**
 * Creature-driven movement parameters shared by the server (which applies them to the player)
 * and the client controllers. Future movement features (acceleration, inertia, swim speed,
 * jump strength, etc.) should be added here and in the creature/profile data instead of
 * hard-coding values in controllers or mixins.
 *
 * movementSpeed is in vanilla movement-speed units (0.1 = vanilla player walk speed).
 * turnSpeedDegreesPerTick is used by steering-based modes such as TANK.
 */
public record CreatureMovementStats(
    float movementSpeed,
    float turnSpeedDegreesPerTick
) {
    public static final float DEFAULT_MOVEMENT_SPEED = 0.1f;
    public static final float DEFAULT_TURN_SPEED_DEGREES_PER_TICK = 6.0f;
    /** Step height applied to creatures (morphed players and creature mobs): one full block. */
    public static final double CREATURE_STEP_HEIGHT = 1.0D;
    public static final CreatureMovementStats DEFAULT = new CreatureMovementStats(
        DEFAULT_MOVEMENT_SPEED,
        DEFAULT_TURN_SPEED_DEGREES_PER_TICK
    );

    public CreatureMovementStats {
        movementSpeed = Math.max(0.001f, movementSpeed);
        turnSpeedDegreesPerTick = Math.max(0.1f, turnSpeedDegreesPerTick);
    }
}
