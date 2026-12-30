package org.daylight.sonariaworld.common.creature;

import org.daylight.sonariaworld.common.core.animation.AnimationClip;
import org.daylight.sonariaworld.common.core.animation.SkeletonPose;
import org.daylight.sonariaworld.common.core.hitbox.HitboxDefinition;
import org.daylight.sonariaworld.common.core.hitbox.HitboxKind;
import org.daylight.sonariaworld.common.core.math.Obb;
import org.daylight.sonariaworld.common.core.math.Transform;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Server-authoritative runtime of one creature instance (mob or player morph).
 * Evaluates animations and hitboxes independently of rendering.
 */
public final class CreatureRuntime {
    /** Fallback attack timing used when a species has no usable attack animation clip. */
    public static final float FALLBACK_ATTACK_DURATION_SECONDS = 0.5f;
    public static final float FALLBACK_ATTACK_ACTIVE_FROM_SECONDS = 0.15f;
    public static final float FALLBACK_ATTACK_ACTIVE_TO_SECONDS = 0.45f;

    private final int ownerEntityId;
    private CreatureDefinition definition;
    private SkeletonPose pose;
    private List<WorldHitbox> hitboxes = List.of();
    private String currentAnimation;
    private double animationTime;
    private boolean attacking;
    private double attackTime;
    private String attackAnimation;
    private final Set<Integer> alreadyHit = new HashSet<>();
    private boolean moving;
    private String forcedAnimation;
    private double forcedAnimationTime;

    public CreatureRuntime(int ownerEntityId, CreatureDefinition definition) {
        this.ownerEntityId = ownerEntityId;
        this.definition = definition;
        this.pose = SkeletonPose.ofRest(definition.model());
        this.currentAnimation = definition.defaultAnimation();
    }

    public int ownerEntityId() {
        return ownerEntityId;
    }

    public CreatureDefinition definition() {
        return definition;
    }

    public void setDefinition(CreatureDefinition definition) {
        this.definition = definition;
        this.currentAnimation = definition.defaultAnimation();
        this.animationTime = 0;
        this.attacking = false;
        this.attackTime = 0;
        this.alreadyHit.clear();
        this.pose = SkeletonPose.ofRest(definition.model());
        this.hitboxes = List.of();
    }

    public String currentAnimation() {
        return currentAnimation;
    }

    public SkeletonPose pose() {
        return pose;
    }

    public List<WorldHitbox> hitboxes() {
        return hitboxes;
    }

    public boolean isAttacking() {
        return attacking;
    }

    public double attackTime() {
        return attackTime;
    }

    /** Clip played by the current/last attack, or {@code null} when the fallback timing is used. */
    public String attackAnimation() {
        return attackAnimation;
    }

    private boolean hasUsableAttackAnimation() {
        if (this.attackAnimation == null) {
            return false;
        }
        AnimationClip clip = definition.animation(this.attackAnimation);
        return clip != null && clip.lengthSeconds() > 0.0;
    }

    public boolean hasActiveAttack() {
        if (!attacking) {
            return false;
        }
        for (WorldHitbox hitbox : hitboxes) {
            if (hitbox.active() && hitbox.definition().kind() == HitboxKind.ATTACK) {
                return true;
            }
        }
        return false;
    }

    public boolean startAttack() {
        String clipName = definition.attackAnimation();
        AnimationClip clip = clipName == null ? null : definition.animation(clipName);
        boolean hasClip = clip != null && clip.lengthSeconds() > 0.0;
        // Allow attacks without an animation clip when the species has at least one ATTACK hitbox; the
        // runtime then uses the fallback duration/active window and keeps the base idle/walk animation.
        if (!hasClip && definition.attackboxes().isEmpty()) {
            return false;
        }
        this.forcedAnimation = null;
        this.attacking = true;
        this.attackTime = 0;
        this.attackAnimation = hasClip ? clipName : null;
        this.alreadyHit.clear();
        if (hasClip) {
            this.currentAnimation = clipName;
        }
        return true;
    }

    public boolean debugPlayAnimation(String clipName) {
        if (definition.animation(clipName) == null) {
            return false;
        }
        this.attacking = false;
        this.forcedAnimation = clipName;
        this.forcedAnimationTime = 0;
        this.currentAnimation = clipName;
        this.animationTime = 0;
        return true;
    }

    public void clearForcedAnimation() {
        this.forcedAnimation = null;
    }

    public boolean hasHit(int targetEntityId) {
        return alreadyHit.contains(targetEntityId);
    }

    public void markHit(int targetEntityId) {
        alreadyHit.add(targetEntityId);
    }

    public void tick(float deltaSeconds, boolean moving, Transform rootTransform) {
        this.moving = moving;
        if (attacking) {
            attackTime += deltaSeconds;
            AnimationClip attackClip = attackAnimation == null ? null : definition.animation(attackAnimation);
            double length = attackClip == null ? 0.0 : attackClip.lengthSeconds();
            if (attackClip != null && length > 0.0) {
                currentAnimation = attackAnimation;
                animationTime = attackTime;
            } else {
                // No usable clip: run the normal idle/walk animation while the fallback attack timer advances.
                tickBaseAnimation(deltaSeconds, moving);
                length = FALLBACK_ATTACK_DURATION_SECONDS;
            }
            if (attackTime > length) {
                attacking = false;
                attackTime = 0;
            }
        } else if (forcedAnimation != null) {
            forcedAnimationTime += deltaSeconds;
            currentAnimation = forcedAnimation;
            animationTime = forcedAnimationTime;
        } else {
            tickBaseAnimation(deltaSeconds, moving);
        }

        AnimationClip clip = currentAnimation == null ? null : definition.animation(currentAnimation);
        this.pose = SkeletonPose.evaluate(definition.model(), clip, animationTime);
        rebuildHitboxes(rootTransform);
    }

    private void tickBaseAnimation(float deltaSeconds, boolean moving) {
        String clipName = moving && definition.walkAnimation() != null
            ? definition.walkAnimation()
            : definition.defaultAnimation();
        if (clipName != null && definition.animation(clipName) != null) {
            if (!clipName.equals(currentAnimation)) {
                // Switching from walk to idle: keep phase continuous only when timestamps are compatible.
                currentAnimation = clipName;
            }
            animationTime += deltaSeconds;
        }
    }

    private void rebuildHitboxes(Transform rootTransform) {
        Matrix4f root = rootTransform.toMatrix();
        List<WorldHitbox> result = new ArrayList<>(definition.hitboxes().size());
        for (HitboxDefinition hitbox : definition.hitboxes()) {
            Matrix4f boneWorld = pose.bone(hitbox.bone());
            if (boneWorld == null) {
                boneWorld = new Matrix4f();
            }
            Obb obb = hitbox.toWorldObb(boneWorld, root);
            boolean active = false;
            if (hitbox.kind() == HitboxKind.ATTACK) {
                boolean clipMatches = !attacking || !hasUsableAttackAnimation()
                    || hitbox.attackAnimation() == null || hitbox.attackAnimation().equals(currentAnimation);
                active = attacking
                    && clipMatches
                    && attackTime >= hitbox.activeFromSeconds()
                    && attackTime <= hitbox.activeToSeconds();
            }
            result.add(new WorldHitbox(hitbox, obb, active));
        }
        this.hitboxes = Collections.unmodifiableList(result);
    }
}
