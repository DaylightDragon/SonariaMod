package org.daylight.sonariaworld.common.data.systems;

import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.util.PlayerLookup;

public class ServerDataCleanup {
    public static void cleanup() {
        PlayerStateService.fullCleanup();
        PlayerLookup.clear();
    }
}
