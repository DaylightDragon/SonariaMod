package org.daylight.sonariaworld.client.mixin;

import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.daylight.sonariaworld.common.player.SessionFlowService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stages a player into the isolated front-end position before login packets/chunks are sent. */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"))
    private void sonaria$prepareFrontend(Connection connection, ServerPlayer player,
                                         CommonListenerCookie cookie, CallbackInfo ci) {
        SessionFlowService.prepareOnJoin(player);
    }
}
