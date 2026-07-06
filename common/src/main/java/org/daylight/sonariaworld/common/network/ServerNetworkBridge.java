package org.daylight.sonariaworld.common.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.network.payload.MorphSyncPayload;

public interface ServerNetworkBridge {
    void syncMorph(Player player, MorphSyncPayload payload);
    void sendToPlayersTrackingEntityAndSelf(Player player, CustomPacketPayload payload);
}
