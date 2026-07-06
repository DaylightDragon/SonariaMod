package org.daylight.sonariaworld.neoforge.network.handler.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.daylight.sonariaworld.common.data.AbstractPlayerState;
import org.daylight.sonariaworld.common.data.MorphVisualsInfo;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.network.payload.MorphRotationDistributionPayload;
import org.daylight.sonariaworld.common.util.PlayerLookup;

public final class ClientMorphRotationHandler {
    private ClientMorphRotationHandler() {}

    public static void handle(
            MorphRotationDistributionPayload payload,
            IPayloadContext context
    ) {
        context.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;

            Player player = PlayerLookup.client(payload.playerId());
            if (player == null) return;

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

//            System.out.println("New rotation set: " + morphVisualsInfo);
        });
    }
}
