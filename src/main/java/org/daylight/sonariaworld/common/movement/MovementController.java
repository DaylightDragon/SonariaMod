package org.daylight.sonariaworld.common.movement;

/**
 * Species/vehicle independent movement abstraction.
 * Implementations must not know about rendering, menus or spawning.
 */
public interface MovementController {
    MovementMode mode();

    MovementCommand evaluate(InputState input, float turnSpeedDegreesPerTick);
}
