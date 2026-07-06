package org.daylight.sonariaworld.common.morph;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.common.Services;
import org.daylight.sonariaworld.common.data.AbstractPlayerState;
import org.daylight.sonariaworld.common.data.ClientPlayerState;
import org.daylight.sonariaworld.common.data.MorphVisualsInfo;
import org.daylight.sonariaworld.common.data.PlayerStateService;
import org.daylight.sonariaworld.common.mixinrelated.IdHolder;

import java.util.HashMap;
import java.util.Map;

public final class ClientMorphManager {
    private static final Map<String, LivingEntity> CACHE =
            new HashMap<>();

    public static LivingEntity getRenderEntity(
            Player player
    ) {
        if(Services.DIST_DETECTOR.isServer()) return null;
        ClientPlayerState state = (ClientPlayerState) PlayerStateService.get(player);

        if (!state.isMorphed() || state.getEntityIdentifier() == null) {
            CACHE.remove(((IdHolder)player).sonaria$getId());
            return null;
        }

        LivingEntity existing =
                CACHE.get(((IdHolder)player).sonaria$getId());

        if (existing != null) {

            Identifier currentId =
                    BuiltInRegistries.ENTITY_TYPE
                            .getKey(existing.getType());

            if (currentId.equals(state.getEntityIdentifier())) {
                return existing;
            }
        }

        EntityType<?> type =
                BuiltInRegistries.ENTITY_TYPE
                        .getValue(state.getEntityIdentifier());

        if (!(type.create(
                player.level(),
                EntitySpawnReason.LOAD
        ) instanceof LivingEntity entity)) {
            return null;
        }

        onEntityCreation(entity, player);

//        System.out.println("Put cache: " + ((IdHolder)player).sonaria$getId() + " " + entity);
        CACHE.put(((IdHolder)player).sonaria$getId(), entity);

        state.getMorphVisualsInfo().updateHitboxes();

        return entity;
    }

    private static void onEntityCreation(LivingEntity entity, Player player) {
        entity.setYRot(player.getYRot());
        entity.yRotO = player.yRotO;
        entity.getXRot(player.getXRot());
        entity.xRotO = player.xRotO;
        entity.setYBodyRot(player.yBodyRot);
        entity.yBodyRotO = player.yBodyRotO;
        entity.setYHeadRot(player.getYHeadRot());
        entity.yHeadRotO = player.yHeadRotO;

        AbstractPlayerState state = PlayerStateService.get(player);
        MorphVisualsInfo visualsInfo = state.getMorphVisualsInfo();

        visualsInfo.getMorphPosition().getYaw().setValues(player.getYRot(), player.yRotO); // yaw just as the player's body
        visualsInfo.getMorphPosition().getPitch().setAll(0f); // body stays at 0 pitch unless falling down or smth
        visualsInfo.getMorphPosition().getRoll().setAll(0f); // roll is 0 if not Q/E spinning

        // Head values
        visualsInfo.getMorphHeadYaw().setValues(player.getYHeadRot(), player.yHeadRotO); // yaw of player's head
        visualsInfo.getMorphHeadPitch().setValues(player.getXRot(), player.xRotO); // same as normal player pitch
    }

    public static void fullCleanup() {
        CACHE.clear();
    }
}
