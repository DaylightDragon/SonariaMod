package org.daylight.sonariaworld.data;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.Services;
import org.daylight.sonariaworld.data.coordinatesystems.InterpolatedCoords;
import org.daylight.sonariaworld.mixinrelated.IdHolder;

import java.util.HashMap;
import java.util.Map;

/**
 * Client & Server
 */
public final class PlayerStateService {
    private static final Map<String, AbstractPlayerState> STATES = new HashMap<>();

    private PlayerStateService() {
    }

    public static AbstractPlayerState get(Player player) {
        return get(((IdHolder)player).sonaria$getId());
    }

    public static AbstractPlayerState get(String playerId) {
        return STATES.computeIfAbsent(playerId, id ->
                Services.DIST_DETECTOR.isClient()
                        ? new ClientPlayerState()
                          .setPlayerId(playerId)
                        : new ServerPlayerState()
                          .setPlayerId(playerId)
        );
    }

    public static void setMorph(
            ServerPlayer player,
            Identifier entityIdentifier,
            int variant
    ) {
        AbstractPlayerState state = get(player);

        state.setMorphed(true);
        state.setEntityIdentifier(entityIdentifier);
        state.setEntityVariant(variant);

        player.refreshDimensions();
    }

    public static void clearMorph(ServerPlayer player) {
        AbstractPlayerState state = get(player);

        state.setMorphed(false);
        state.setEntityIdentifier(null);

        player.refreshDimensions();
    }

    public static void fullCleanup() {
        STATES.clear();
    }

    public static void onRealPlayerMovement(ServerPlayer player) {
//        AbstractPlayerState state = get(player);
//
//        InterpolatedCoords playerCoords = state.getRealPlayerCoords();
//        InterpolatedCoords morphCoords = state.getMorphVisualsInfo().getMorphPosition();
//
//        morphCoords.setWorld(playerCoords.getWorld());
//        morphCoords.getX().setNewAndShift(playerCoords.getX().getValue());
//        morphCoords.getY().setNewAndShift(playerCoords.getY().getValue());
//        morphCoords.getZ().setNewAndShift(playerCoords.getZ().getValue());

////        morphCoords.getYaw().setNewAndShift(playerCoords.getYaw().getValue());
////        morphCoords.getPitch().setNewAndShift(playerCoords.getPitch().getValue());

    }
}
