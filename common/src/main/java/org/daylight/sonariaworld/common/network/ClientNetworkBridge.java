package org.daylight.sonariaworld.common.network;

import org.daylight.sonariaworld.common.network.payload.MorphRequestPayload;
import org.daylight.sonariaworld.common.network.payload.MorphRotationRequestPayload;
import org.daylight.sonariaworld.common.network.payload.PlayerAttackPayload;

public interface ClientNetworkBridge {
    void sendMorphRequest(MorphRequestPayload payload);
    void sendMorphRotation(MorphRotationRequestPayload morphRotationRequestPayload);
    void sendAttackRequest(PlayerAttackPayload payload);
}
