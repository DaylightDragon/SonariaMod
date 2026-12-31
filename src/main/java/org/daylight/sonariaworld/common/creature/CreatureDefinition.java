package org.daylight.sonariaworld.common.creature;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.daylight.sonariaworld.common.core.animation.AnimationAssets;
import org.daylight.sonariaworld.common.core.animation.AnimationClip;
import org.daylight.sonariaworld.common.core.animation.GeoModel;
import org.daylight.sonariaworld.common.core.hitbox.HitboxDefinition;
import org.daylight.sonariaworld.common.core.hitbox.HitboxKind;
import org.daylight.sonariaworld.common.creature.pose.ProceduralRig;
import org.daylight.sonariaworld.common.movement.CreatureMovementStats;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data-driven creature species: model + animations + hitboxes + basic gameplay params.
 */
public final class CreatureDefinition {
    private final String id;
    private final GeoModel model;
    private final Map<String, AnimationClip> animations;
    private final String defaultAnimation;
    private final String walkAnimation;
    private final String attackAnimation;
    /** Optional explicit head assembly root bone override (`head_bone` in creature JSON); null = auto. */
    private final String proceduralHeadBone;
    /** Explicit roots of look-at head/neck subtrees (`head_neck_roots` in JSON); empty = automatic. */
    private final List<String> proceduralHeadNeckRoots;
    private final List<HitboxDefinition> hitboxes;
    private final List<HitboxDefinition> hurtboxes;
    private final List<HitboxDefinition> attackboxes;
    private final ProceduralRig proceduralRig;
    private final float width;
    private final float height;
    private final float walkSpeed;
    private final float runSpeed;
    private final float turnSpeed;

    public CreatureDefinition(String id,
                              GeoModel model,
                              Map<String, AnimationClip> animations,
                              String defaultAnimation,
                              String walkAnimation,
                              String attackAnimation,
                              String proceduralHeadBone,
                              List<String> proceduralHeadNeckRoots,
                              List<HitboxDefinition> hitboxes,
                              float width,
                              float height,
                              float walkSpeed,
                              float runSpeed,
                              float turnSpeed) {
        this.id = id;
        this.model = model;
        this.animations = Collections.unmodifiableMap(new LinkedHashMap<>(animations));
        this.defaultAnimation = defaultAnimation;
        this.walkAnimation = walkAnimation;
        this.attackAnimation = attackAnimation;
        this.proceduralHeadBone = proceduralHeadBone == null || proceduralHeadBone.isBlank()
            ? null
            : proceduralHeadBone.trim();
        this.proceduralHeadNeckRoots = proceduralHeadNeckRoots == null
            ? List.of()
            : proceduralHeadNeckRoots.stream()
                .filter(name -> name != null && !name.isBlank())
                .map(String::trim)
                .toList();
        this.hitboxes = List.copyOf(hitboxes);
        List<HitboxDefinition> hurt = new ArrayList<>();
        List<HitboxDefinition> attack = new ArrayList<>();
        for (HitboxDefinition hitbox : hitboxes) {
            if (hitbox.kind() == HitboxKind.HURT) {
                hurt.add(hitbox);
            } else {
                attack.add(hitbox);
            }
        }
        this.hurtboxes = List.copyOf(hurt);
        this.attackboxes = List.copyOf(attack);
        this.proceduralRig = new ProceduralRig(model, this.proceduralHeadBone, this.proceduralHeadNeckRoots);
        this.width = width;
        this.height = height;
        this.walkSpeed = walkSpeed;
        this.runSpeed = runSpeed;
        this.turnSpeed = turnSpeed;
    }

    public String id() {
        return id;
    }

    public GeoModel model() {
        return model;
    }

    public Map<String, AnimationClip> animations() {
        return animations;
    }

    public AnimationClip animation(String name) {
        return animations.get(name);
    }

    public String defaultAnimation() {
        return defaultAnimation;
    }

    public String walkAnimation() {
        return walkAnimation;
    }

    public String attackAnimation() {
        return attackAnimation;
    }

    public List<HitboxDefinition> hitboxes() {
        return hitboxes;
    }

    public List<HitboxDefinition> hurtboxes() {
        return hurtboxes;
    }

    public List<HitboxDefinition> attackboxes() {
        return attackboxes;
    }

    /** Automatic procedural rig derived from the rest skeleton (bend field, look-at distribution). */
    public ProceduralRig proceduralRig() {
        return proceduralRig;
    }

    public float width() {
        return width;
    }

    public float height() {
        return height;
    }

    public float walkSpeed() {
        return walkSpeed;
    }

    public float runSpeed() {
        return runSpeed;
    }

    public float turnSpeed() {
        return turnSpeed;
    }

    public static CreatureDefinition parse(String id, JsonObject root) {
        String modelPath = root.get("model").getAsString();
        String animationsPath = root.get("animations").getAsString();
        GeoModel model = AnimationAssets.loadModel(modelPath);
        Map<String, AnimationClip> animations = AnimationAssets.loadAnimations(animationsPath);

        String defaultAnimation = root.has("default_animation") ? root.get("default_animation").getAsString() : null;
        String walkAnimation = root.has("walk_animation") ? root.get("walk_animation").getAsString() : null;
        String attackAnimation = root.has("attack_animation") ? root.get("attack_animation").getAsString() : null;
        String headBone = root.has("head_bone") ? root.get("head_bone").getAsString() : null;
        List<String> headNeckRoots = new ArrayList<>();
        if (root.has("head_neck_roots") && root.get("head_neck_roots").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("head_neck_roots")) {
                if (element.isJsonPrimitive()) {
                    String name = element.getAsString().trim();
                    if (!name.isEmpty()) {
                        headNeckRoots.add(name);
                    }
                }
            }
        }

        List<HitboxDefinition> hitboxes = new ArrayList<>();
        JsonArray hitboxArray = root.getAsJsonArray("hitboxes");
        if (hitboxArray != null) {
            for (JsonElement element : hitboxArray) {
                JsonObject object = element.getAsJsonObject();
                String hitboxId = object.get("id").getAsString();
                String bone = object.has("bone") ? object.get("bone").getAsString() : "root";
                Vector3f origin = vec3(object.getAsJsonArray("origin"), new Vector3f());
                Vector3f size = vec3(object.getAsJsonArray("size"), new Vector3f(1, 1, 1));
                Vector3f rotation = vec3(object.getAsJsonArray("rotation"), new Vector3f());
                Vector3f pivot = object.has("pivot")
                    ? vec3(object.getAsJsonArray("pivot"), null)
                    : null;
                HitboxKind kind = HitboxKind.valueOf(object.has("kind") ? object.get("kind").getAsString() : "HURT");
                float damage = object.has("damage") ? object.get("damage").getAsFloat() : 0.0f;
                String attackAnim = object.has("attack_animation")
                    ? object.get("attack_animation").getAsString()
                    : attackAnimation;
                float activeFrom = object.has("active_from")
                    ? object.get("active_from").getAsFloat()
                    : (kind == HitboxKind.ATTACK ? CreatureRuntime.FALLBACK_ATTACK_ACTIVE_FROM_SECONDS : 0.0f);
                float activeTo = object.has("active_to")
                    ? object.get("active_to").getAsFloat()
                    : (kind == HitboxKind.ATTACK ? CreatureRuntime.FALLBACK_ATTACK_ACTIVE_TO_SECONDS : Float.MAX_VALUE);
                hitboxes.add(new HitboxDefinition(hitboxId, bone, origin, size, rotation, pivot, kind, damage, attackAnim, activeFrom, activeTo));
            }
        }

        float width = 0.9f;
        float height = 1.0f;
        if (root.has("dimensions")) {
            JsonObject dims = root.getAsJsonObject("dimensions");
            if (dims.has("width")) {
                width = dims.get("width").getAsFloat();
            }
            if (dims.has("height")) {
                height = dims.get("height").getAsFloat();
            }
        }
        // walk_speed/run_speed are independent; legacy movement_speed sets walk and derives run at 1.3x.
        float walkSpeed = root.has("walk_speed")
            ? root.get("walk_speed").getAsFloat()
            : (root.has("movement_speed")
                ? root.get("movement_speed").getAsFloat()
                : CreatureMovementStats.DEFAULT_WALK_SPEED);
        float runSpeed = root.has("run_speed")
            ? root.get("run_speed").getAsFloat()
            : walkSpeed * CreatureMovementStats.DEFAULT_RUN_SPEED_MULTIPLIER;
        float turnSpeed = root.has("turn_speed")
            ? root.get("turn_speed").getAsFloat()
            : CreatureMovementStats.DEFAULT_TURN_SPEED_DEGREES_PER_TICK;
        return new CreatureDefinition(
            id, model, animations, defaultAnimation, walkAnimation, attackAnimation, headBone, headNeckRoots,
            hitboxes, width, height, walkSpeed, runSpeed, turnSpeed
        );
    }

    private static Vector3f vec3(JsonArray array, Vector3f fallback) {
        if (array == null) {
            return fallback;
        }
        return new Vector3f(
            array.size() > 0 ? array.get(0).getAsFloat() : fallback.x,
            array.size() > 1 ? array.get(1).getAsFloat() : fallback.y,
            array.size() > 2 ? array.get(2).getAsFloat() : fallback.z
        );
    }
}
