package org.daylight.sonariaworld.client;

import org.daylight.sonariaworld.common.movement.MovementMode;

public final class ClientMovementState {
    private static volatile MovementMode mode = MovementMode.VANILLA_LIKE;

    private ClientMovementState() {
    }

    public static MovementMode mode() {
        return mode;
    }

    public static void setMode(MovementMode newMode) {
        mode = newMode == null ? MovementMode.VANILLA_LIKE : newMode;
    }
}
