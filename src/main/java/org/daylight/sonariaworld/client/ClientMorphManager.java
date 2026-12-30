package org.daylight.sonariaworld.client;

import com.geckolib.animatable.GeoEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.SonariaWorldCommon;

import java.util.HashMap;
import java.util.Map;

/**
 * Client-only dummy render entities used to draw a morphed player's creature model.
 * Gameplay state (position, animation, hitboxes) is owned by the server.
 */
public final class ClientMorphManager {
    private static final Map<Integer, LivingEntity> CACHE = new HashMap<>();

    private ClientMorphManager() {
    }

    public static LivingEntity getRenderEntity(Player player) {
        ClientMorphState state = ClientMorphService.get(player);
        if (!state.morphed()) {
            CACHE.remove(player.getId());
            return null;
        }

        LivingEntity existing = CACHE.get(player.getId());
        if (existing != null) {
            Identifier existingId = BuiltInRegistries.ENTITY_TYPE.getKey(existing.getType());
            Identifier wantedId = Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, state.species());
            if (wantedId.equals(existingId)) {
                return existing;
            }
        }

        Identifier typeId = Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, state.species());
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(typeId);
        if (type == null) {
            return null;
        }
        if (!(type.create(player.level(), EntitySpawnReason.LOAD) instanceof LivingEntity entity)) {
            return null;
        }
        if (entity instanceof net.minecraft.world.entity.Mob mob) {
            mob.setNoAi(true);
        }
        entity.setSilent(true);
        entity.setInvisible(false);
        // Dummy entities are not added to the world, so give each one a unique id for GeckoLib animation caches.
        entity.setId(-1000 - player.getId());
        CACHE.put(player.getId(), entity);
        return entity;
    }

    public static void clear() {
        CACHE.clear();
    }

    public static void evict(int entityId) {
        CACHE.remove(entityId);
    }

    public static void tickClient(ClientLevel level) {
        if (level == null) {
            return;
        }
        for (Player player : level.players()) {
            LivingEntity morph = getRenderEntity(player);
            if (morph == null) {
                continue;
            }
            morph.tickCount = player.tickCount;
            morph.xOld = player.xOld;
            morph.yOld = player.yOld;
            morph.zOld = player.zOld;
            morph.setPos(player.getX(), player.getY(), player.getZ());
            morph.xRotO = player.xRotO;
            morph.setXRot(player.getXRot());
            float bodyYaw;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null && player.getId() == minecraft.player.getId()) {
                bodyYaw = ClientMovementState.getOrInitBodyYaw(player.getId(), player.yBodyRot);
            } else {
                bodyYaw = ClientBodyYawService.get(player.getId(), player.yBodyRot);
            }
            morph.yRotO = morph.getYRot();
            morph.setYRot(bodyYaw);
            morph.yHeadRotO = morph.yHeadRot;
            morph.yHeadRot = bodyYaw;
            morph.yBodyRotO = morph.yBodyRot;
            morph.yBodyRot = bodyYaw;
            morph.setPose(player.getPose());
            morph.setSprinting(player.isSprinting());
            morph.setSwimming(player.isSwimming());
            morph.setShiftKeyDown(player.isShiftKeyDown());
            morph.setDeltaMovement(player.getDeltaMovement());
            // Mirror the player's vanilla walk-animation state: remote players' deltaMovement can stay stale,
            // while their LivingEntity.walkAnimation is updated from real position changes every tick.
            morph.walkAnimation.update(player.walkAnimation.speed(), 1.0f, 1.0f);
        }
    }

    public static void triggerAttackAnimation(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        LivingEntity morph = CACHE.get(entityId);
        if (morph instanceof GeoEntity geo) {
            geo.triggerAnim("Main", "attack");
        }
        if (mc.level != null) {
            var entity = mc.level.getEntity(entityId);
            if (entity instanceof GeoEntity geo) {
                geo.triggerAnim("Main", "attack");
            }
        }
    }
}
