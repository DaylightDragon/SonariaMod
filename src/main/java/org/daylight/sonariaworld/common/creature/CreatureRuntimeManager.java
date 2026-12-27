package org.daylight.sonariaworld.common.creature;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.daylight.sonariaworld.common.core.hitbox.HitboxKind;
import org.daylight.sonariaworld.common.core.math.Obb;
import org.daylight.sonariaworld.common.core.math.Transform;
import org.daylight.sonariaworld.common.player.PlayerMorphService;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server-side collection of all active creature runtimes, updated once per world tick.
 */
public final class CreatureRuntimeManager {
    private static final Map<Integer, CreatureRuntime> RUNTIMES = new HashMap<>();

    private CreatureRuntimeManager() {
    }

    public static CreatureRuntime runtime(int entityId) {
        return RUNTIMES.get(entityId);
    }

    public static Map<Integer, CreatureRuntime> runtimes() {
        return RUNTIMES;
    }

    public static CreatureRuntime getOrCreate(Entity owner, CreatureDefinition definition) {
        CreatureRuntime existing = RUNTIMES.get(owner.getId());
        if (existing == null) {
            existing = new CreatureRuntime(owner.getId(), definition);
            RUNTIMES.put(owner.getId(), existing);
        } else if (existing.definition() != definition) {
            existing.setDefinition(definition);
        }
        return existing;
    }

    public static void remove(int entityId) {
        RUNTIMES.remove(entityId);
    }

    public static void clear() {
        RUNTIMES.clear();
    }

    public static void tickLevel(ServerLevel level, float deltaSeconds) {
        List<Entity> activeOwners = new ArrayList<>();

        // Morphed players
        for (Player player : level.players()) {
            String species = PlayerMorphService.getSpecies(player);
            if (species == null) {
                continue;
            }
            CreatureDefinition definition = CreatureDefinitions.get(species).orElse(null);
            if (definition == null) {
                continue;
            }
            CreatureRuntime runtime = getOrCreate(player, definition);
            tickRuntime(runtime, player, deltaSeconds);
            activeOwners.add(player);
        }

        // Normal creature mobs
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof CreatureBearer bearer) {
                CreatureDefinition definition = CreatureDefinitions.get(bearer.creatureDefinitionId()).orElse(null);
                if (definition == null) {
                    continue;
                }
                CreatureRuntime runtime = getOrCreate(entity, definition);
                tickRuntime(runtime, entity, deltaSeconds);
                activeOwners.add(entity);
            }
        }

        resolveAttacks(level, activeOwners);
    }

    /**
     * Removes runtimes whose owner entity no longer exists in any loaded level.
     * Must be called after all levels were ticked, because a single runtime map is shared by all dimensions.
     */
    public static void prune(MinecraftServer server) {
        if (RUNTIMES.isEmpty()) {
            return;
        }
        RUNTIMES.keySet().removeIf(id -> {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(id) != null) {
                    return false;
                }
            }
            return true;
        });
    }

    private static void tickRuntime(CreatureRuntime runtime, Entity owner, float deltaSeconds) {
        boolean moving = owner.getDeltaMovement().horizontalDistanceSqr() > 1.0e-4
            || (owner instanceof LivingEntity living && living.walkAnimation.speed() > 0.05f);
        runtime.tick(deltaSeconds, moving, rootTransform(owner));
    }

    public static Transform rootTransform(Entity owner) {
        Transform root = new Transform();
        root.position.set((float) owner.getX(), (float) owner.getY(), (float) owner.getZ());
        float yaw;
        if (owner instanceof Player player && PlayerMorphService.isMorphed(player)) {
            // Creature facing is fully independent from the player's vanilla camera/head/body rotation.
            yaw = PlayerMorphService.getBodyYaw(player);
        } else if (owner instanceof LivingEntity living && living.yBodyRot != 0) {
            yaw = living.yBodyRot;
        } else {
            yaw = owner.getYRot();
        }
        root.rotation.set(new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw)));
        float scale = owner instanceof LivingEntity living2 ? living2.getScale() : 1.0f;
        if (scale <= 0) {
            scale = 1.0f;
        }
        root.scale.set(scale);
        return root;
    }

    private static void resolveAttacks(ServerLevel level, List<Entity> owners) {
        Map<Integer, Entity> byId = new HashMap<>();
        for (Entity owner : owners) {
            byId.put(owner.getId(), owner);
        }

        for (Entity attacker : owners) {
            CreatureRuntime attackerRuntime = RUNTIMES.get(attacker.getId());
            if (attackerRuntime == null || !attackerRuntime.hasActiveAttack()) {
                continue;
            }
            for (Entity target : owners) {
                if (target == attacker || attackerRuntime.hasHit(target.getId())) {
                    continue;
                }
                CreatureRuntime targetRuntime = RUNTIMES.get(target.getId());
                if (targetRuntime == null) {
                    continue;
                }
                if (!attackerRuntime.definition().id().equals(targetRuntime.definition().id())) {
                    // Different species can fight too; no restriction here.
                }
                if (anyActiveHit(attackerRuntime, targetRuntime)) {
                    attackerRuntime.markHit(target.getId());
                    applyDamage(level, attacker, target, attackerRuntime);
                }
            }
            // Also hit normal entities without creature runtime (vanilla mobs/players).
            for (Entity target : level.getAllEntities()) {
                if (target == attacker || target instanceof CreatureBearer
                    || (target instanceof Player targetPlayer && PlayerMorphService.getSpecies(targetPlayer) != null)) {
                    continue;
                }
                if (!(target instanceof LivingEntity living)) {
                    continue;
                }
                if (attackerRuntime.hasHit(target.getId())) {
                    continue;
                }
                Obb targetBox = aabbToObb(living.getBoundingBox());
                if (anyActiveBoxIntersects(attackerRuntime, targetBox)) {
                    attackerRuntime.markHit(target.getId());
                    applyDamage(level, attacker, target, attackerRuntime);
                }
            }
        }
    }

    private static boolean anyActiveHit(CreatureRuntime attacker, CreatureRuntime target) {
        for (WorldHitbox attack : attacker.hitboxes()) {
            if (!attack.active() || attack.definition().kind() != HitboxKind.ATTACK) {
                continue;
            }
            for (WorldHitbox hurt : target.hitboxes()) {
                if (hurt.definition().kind() == HitboxKind.HURT && attack.obb().intersects(hurt.obb())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean anyActiveBoxIntersects(CreatureRuntime attacker, Obb targetBox) {
        for (WorldHitbox attack : attacker.hitboxes()) {
            if (attack.active() && attack.definition().kind() == HitboxKind.ATTACK && attack.obb().intersects(targetBox)) {
                return true;
            }
        }
        return false;
    }

    private static Obb aabbToObb(AABB aabb) {
        Vector3f center = new Vector3f(
            (float) ((aabb.minX + aabb.maxX) * 0.5),
            (float) ((aabb.minY + aabb.maxY) * 0.5),
            (float) ((aabb.minZ + aabb.maxZ) * 0.5)
        );
        Vector3f half = new Vector3f(
            (float) ((aabb.maxX - aabb.minX) * 0.5),
            (float) ((aabb.maxY - aabb.minY) * 0.5),
            (float) ((aabb.maxZ - aabb.minZ) * 0.5)
        );
        return new Obb(center, half, new Quaternionf());
    }

    private static void applyDamage(ServerLevel level, Entity attacker, Entity target, CreatureRuntime attackerRuntime) {
        if (!(target instanceof LivingEntity living)) {
            return;
        }
        float damage = 1.0f;
        for (WorldHitbox hitbox : attackerRuntime.hitboxes()) {
            if (hitbox.active() && hitbox.definition().kind() == HitboxKind.ATTACK && hitbox.definition().damage() > 0) {
                damage = Math.max(damage, hitbox.definition().damage());
            }
        }
        DamageSource source;
        if (attacker instanceof Player player) {
            source = level.damageSources().playerAttack(player);
        } else if (attacker instanceof LivingEntity livingAttacker) {
            source = level.damageSources().mobAttack(livingAttacker);
        } else {
            source = level.damageSources().generic();
        }
        living.hurtServer(level, source, damage);
    }
}
