package org.daylight.sonariaworld.common.movement;

/**
 * Species/vehicle independent movement abstraction.
 */
public interface MovementController {
    MovementMode mode();

    MovementCommand evaluate(InputState input, MovementContext context);
}
