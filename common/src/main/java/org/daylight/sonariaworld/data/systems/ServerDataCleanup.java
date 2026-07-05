package org.daylight.sonariaworld.data.systems;

import org.daylight.sonariaworld.data.PlayerStateService;
import org.daylight.sonariaworld.util.PlayerLookup;

public class ServerDataCleanup {
    public static void cleanup() {
        PlayerStateService.fullCleanup();
        PlayerLookup.clear();
    }
}
