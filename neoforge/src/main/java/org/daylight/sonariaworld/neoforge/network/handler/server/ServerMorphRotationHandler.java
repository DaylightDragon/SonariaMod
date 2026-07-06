package org.daylight.sonariaworld.neoforge.network.handler.server;

import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.daylight.sonariaworld.common.data.AbstractPlayerState;
import org.daylight.sonariaworld.common.data.MorphVisualsInfo;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.network.payload.MorphRotationDistributionPayload;
import org.daylight.sonariaworld.common.network.payload.MorphRotationRequestPayload;

public final class ServerMorphRotationHandler {
    private ServerMorphRotationHandler() {}

    public static void handle(
            MorphRotationRequestPayload payload,
            IPayloadContext context
    ) {
        ServerPlayer player = (ServerPlayer) context.player();
        // player.level().getServer()

        context.enqueueWork(() -> {
            AbstractPlayerState serverState = PlayerStateService.get(player);
            MorphVisualsInfo visualsInfo = serverState.getMorphVisualsInfo();

            visualsInfo.getMorphPosition().setWorld(player.level());

            visualsInfo.getMorphPosition().getYaw().setNewAndShift(payload.yaw());
            visualsInfo.getMorphPosition().getPitch().setNewAndShift(payload.pitch());
            visualsInfo.getMorphPosition().getRoll().setNewAndShift(payload.roll());

            visualsInfo.getMorphHeadYaw().setNewAndShift(payload.headYaw());
            visualsInfo.getMorphHeadPitch().setNewAndShift(payload.headPitch());

            visualsInfo.setDirty(true);
            visualsInfo.updateHitboxes();

//            GhostCreatureManager.syncGhostRotation(
//                    GhostCreatureManager.get(player),
//                    player
//            );

//            System.out.println("Distributing rotation");
            player.level().getChunkSource().sendToTrackingPlayers(
                    player,
                    new ClientboundCustomPayloadPacket(new MorphRotationDistributionPayload(
                            payload.playerId(),
                            payload.yaw(),
                            payload.pitch(),
                            payload.roll(),
                            payload.headYaw(),
                            payload.headPitch()
                    ))
            );
        });
    }
}
