package org.daylight.sonariaworld.common.data.systems;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.Services;
import org.daylight.sonariaworld.common.SonariaWorld;
import org.daylight.sonariaworld.common.data.AbstractPlayerState;
import org.daylight.sonariaworld.common.data.MorphVisualsInfo;
import org.daylight.sonariaworld.common.entity.hitboxes.SpeciesHitboxes;
import org.daylight.sonariaworld.common.mixinrelated.IdHolder;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.network.payload.MorphSyncPayload;

/***
 * Server-only
 */
public class MorphRequestsManager {
    public static void morphPlayer(ServerPlayer player, Identifier entityId, int variant) {
        if (!BuiltInRegistries.ENTITY_TYPE.containsKey(entityId)) {
            return;
        }

        PlayerStateService.setMorph(
                player,
//                BuiltInRegistries.ENTITY_TYPE.getValue(entityId),
                entityId,
                variant
        );

        saveInitialMorphPos(player, BuiltInRegistries.ENTITY_TYPE.getValue(entityId));

        sync(player);
    }

    private static void saveInitialMorphPos(Player player, EntityType<?> type) {
        MorphVisualsInfo ghostInfo = PlayerStateService.get(player).getMorphVisualsInfo();

        ghostInfo.getMorphPosition().setWorld(player.level());

        ghostInfo.getMorphPosition().getX().setNewAndShift(player.getX());
        ghostInfo.getMorphPosition().getY().setNewAndShift(player.getY());
        ghostInfo.getMorphPosition().getZ().setNewAndShift(player.getZ());

        ghostInfo.getMorphPosition().getYaw().setNewAndShift(player.getYRot());
        ghostInfo.getMorphPosition().getPitch().setNewAndShift(0);
        ghostInfo.getMorphPosition().getRoll().setNewAndShift(0);

        ghostInfo.getMorphHeadYaw().setNewAndShift(player.getYRot());
        ghostInfo.getMorphHeadPitch().setNewAndShift(player.getXRot());

        ghostInfo.setHitboxHolder(SpeciesHitboxes.create(type, ghostInfo));
        ghostInfo.setDirty(true);
        ghostInfo.updateHitboxes();
//        ghostInfo.forceUpdateChildren();
    }

    public static void unmorphPlayer(ServerPlayer player) {
        PlayerStateService.clearMorph(player);
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        AbstractPlayerState state = PlayerStateService.get(player);

        MorphSyncPayload syncPayload = new MorphSyncPayload(
                ((IdHolder)player).sonaria$getId(),
                state.isMorphed() && state.getEntityIdentifier() != null
                        ? state.getEntityIdentifier()
                        : Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "none"),
                state.getEntityVariant(),
                state.isMorphed()
        );

        Services.SERVER_NETWORK.syncMorph(player, syncPayload);

        player.refreshDimensions();
        player.setBoundingBox(player.getBoundingBox());
    }
}
