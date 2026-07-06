package org.daylight.sonariaworld.common.client.data;

import org.daylight.sonariaworld.common.morph.ClientMorphManager;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.util.PlayerLookup;

public class ClientDataCleanup {
    public static void cleanup() {
        ClientState.setMovementMode(ClientState.MovementMode.PHYSICAL);
        ClientState.setClientSmoothAnimationActive(false);

        PlayerStateService.fullCleanup();
        ClientMorphManager.fullCleanup();
        PlayerLookup.clear();
    }
}
