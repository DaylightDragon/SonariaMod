package org.daylight.sonariaworld.common.creature;

import net.minecraft.world.entity.Entity;
import org.daylight.sonariaworld.common.core.animation.AnimationClip;
import org.daylight.sonariaworld.common.core.animation.SkeletonPose;
import org.daylight.sonariaworld.common.core.hitbox.HitboxDefinition;
import org.daylight.sonariaworld.common.core.hitbox.HitboxKind;
import org.daylight.sonariaworld.common.core.math.Obb;
import org.daylight.sonariaworld.common.core.math.Transform;
import org.daylight.sonariaworld.common.creature.pose.PoseDeltas;
import org.daylight.sonariaworld.common.creature.pose.ProceduralPoseController;
import org.daylight.sonariaworld.common.creature.pose.ProceduralPoseInput;
import org.daylight.sonariaworld.common.creature.pose.ProceduralPoseState;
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
    private ProceduralPoseState secondaryPose = ProceduralPoseState.ZERO;
    private PoseDeltas proceduralDeltas = PoseDeltas.EMPTY;
    private boolean secondarySyncDirty = true;
    private int ticksSinceSecondarySync;
    private ProceduralPoseState lastSyncedSecondaryPose = ProceduralPoseState.ZERO;
    private double lastOwnerX;
    private double lastOwnerZ;
    private boolean hasLastOwnerPos;
    private float lastBodyYaw;
    private boolean hasLastBodyYaw;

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
        this.secondaryPose = ProceduralPoseState.ZERO;
        this.proceduralDeltas = PoseDeltas.EMPTY;
        this.secondarySyncDirty = true;
        this.ticksSinceSecondarySync = 0;
        this.lastSyncedSecondaryPose = ProceduralPoseState.ZERO;
        this.hasLastOwnerPos = false;
        this.hasLastBodyYaw = false;
    }

    /** Smoothed procedural pose currently applied to this creature (server-authoritative). */
    public ProceduralPoseState secondaryPose() {
        return secondaryPose;
    }

    /**
     * True on the first tick after creation/definition change, when the pose changed since the last sync,
     * or once per second while a non-zero pose is held so observers that start tracking later catch up.
     */
    public boolean needsSecondaryPoseSync() {
        return secondarySyncDirty
            || !secondaryPose.equals(lastSyncedSecondaryPose)
            || (!secondaryPose.isZero() && ticksSinceSecondarySync >= 20);
    }

    public void markSecondaryPoseSynced(ProceduralPoseState sent) {
        this.lastSyncedSecondaryPose = sent;
        this.secondarySyncDirty = false;
        this.ticksSinceSecondarySync = 0;
    }

    /** Horizontal speed in blocks/second from the owner's actual server-side position delta. */
    public float updateHorizontalSpeed(Entity owner, float deltaSeconds) {
        if (owner == null) {
            return 0.0f;
        }
        double x = owner.getX();
        double z = owner.getZ();
        if (!hasLastOwnerPos) {
            lastOwnerX = x;
            lastOwnerZ = z;
            hasLastOwnerPos = true;
            return 0.0f;
        }
        double dx = x - lastOwnerX;
        double dz = z - lastOwnerZ;
        lastOwnerX = x;
        lastOwnerZ = z;
        float dt = Math.max(1.0e-4f, deltaSeconds);
        return (float) (Math.sqrt(dx * dx + dz * dz) / dt);
    }

    /** Signed body yaw change in degrees since the previous tick (positive = turning right). */
    public float updateBodyYawDelta(float bodyYaw) {
        if (!hasLastBodyYaw) {
            lastBodyYaw = bodyYaw;
            hasLastBodyYaw = true;
            return 0.0f;
        }
        float delta = bodyYaw - lastBodyYaw;
        delta %= 360.0f;
        if (delta >= 180.0f) {
            delta -= 360.0f;
        }
        if (delta < -180.0f) {
            delta += 360.0f;
        }
        lastBodyYaw = bodyYaw;
        if (Math.abs(delta) > 90.0f) {
            // Teleport/respawn/mode reset snap rather than an actual turn.
            return 0.0f;
        }
        return delta;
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
        tick(deltaSeconds, moving, rootTransform, ProceduralPoseInput.ZERO);
    }

    public void tick(float deltaSeconds, boolean moving, Transform rootTransform, ProceduralPoseInput poseInput) {
        this.moving = moving;
        if (this.ticksSinceSecondarySync < Integer.MAX_VALUE) {
            this.ticksSinceSecondarySync++;
        }
        this.secondaryPose = ProceduralPoseController.tick(this.secondaryPose, poseInput, deltaSeconds);
        this.proceduralDeltas = definition.proceduralRig().computeDeltas(this.secondaryPose);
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
        this.pose = SkeletonPose.evaluate(
            definition.model(),
            clip,
            animationTime,
            this.proceduralDeltas.rotations(),
            this.proceduralDeltas.translations()
        );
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
