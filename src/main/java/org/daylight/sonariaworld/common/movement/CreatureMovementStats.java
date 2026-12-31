package org.daylight.sonariaworld.common.movement;

/**
 * Creature-driven movement parameters shared by the server (which applies them to the player) and
 * the client controllers. Future movement features (acceleration, inertia, swim speed,
 * jump strength, etc.) should be added here and in the creature/profile data instead of
 * hard-coding values in controllers or mixins.
 *
 * <p>walkSpeed is used while moving normally, runSpeed while sprinting (independent numbers,
 * in the same vanilla movement-speed units as before: 0.1 = vanilla player walk speed).
 * turnSpeedDegreesPerTick is used by steering-based modes such as TANK.</p>
 */
public record CreatureMovementStats(
    float walkSpeed,
    float runSpeed,
    float turnSpeedDegreesPerTick
) {
    public static final float DEFAULT_WALK_SPEED = 0.1f;
    public static final float DEFAULT_RUN_SPEED = 0.13f;
    /** Fallback run/walk ratio used when a legacy single movement_speed is configured. */
    public static final float DEFAULT_RUN_SPEED_MULTIPLIER = 1.3f;
    public static final float DEFAULT_TURN_SPEED_DEGREES_PER_TICK = 6.0f;
    /** Step height applied to creatures (morphed players and creature mobs): one full block. */
    public static final double CREATURE_STEP_HEIGHT = 1.0D;
    public static final CreatureMovementStats DEFAULT = new CreatureMovementStats(
        DEFAULT_WALK_SPEED,
        DEFAULT_RUN_SPEED,
        DEFAULT_TURN_SPEED_DEGREES_PER_TICK
    );

    public CreatureMovementStats {
        walkSpeed = Math.max(0.001f, walkSpeed);
        runSpeed = Math.max(0.001f, runSpeed);
        turnSpeedDegreesPerTick = Math.max(0.1f, turnSpeedDegreesPerTick);
    }
}
