package org.daylight.sonariaworld.common.core.animation;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Evaluated skeleton pose (model-space matrices for each bone).
 */
public final class SkeletonPose {
    private final Map<String, Matrix4f> boneMatrices;

    public SkeletonPose(Map<String, Matrix4f> boneMatrices) {
        this.boneMatrices = Collections.unmodifiableMap(new LinkedHashMap<>(boneMatrices));
    }

    public Map<String, Matrix4f> boneMatrices() {
        return boneMatrices;
    }

    public Matrix4f bone(String name) {
        return boneMatrices.get(name);
    }

    public static SkeletonPose ofRest(GeoModel model) {
        Map<String, Matrix4f> matrices = new LinkedHashMap<>();
        for (GeoModel.Bone bone : model.orderedBones()) {
            matrices.put(bone.name, new Matrix4f(bone.restWorld));
        }
        return new SkeletonPose(matrices);
    }

    public static SkeletonPose evaluate(GeoModel model, AnimationClip clip, double timeSeconds) {
        return evaluate(model, clip, timeSeconds, Collections.emptyMap(), Collections.emptyMap());
    }

    /**
     * Evaluates the skeleton with an additional per-bone additive rotation layer (Bedrock/GeckoLib rotation
     * channel degrees, same convention as clip rotation channels). Used by procedural pose fields shared with
     * the client renderer; hitboxes built from this pose therefore follow bends and head look automatically.
     */
    public static SkeletonPose evaluate(GeoModel model, AnimationClip clip, double timeSeconds,
                                        Map<String, Vector3f> additiveRotationDegrees) {
        return evaluate(model, clip, timeSeconds, additiveRotationDegrees, Collections.emptyMap());
    }

    /**
     * Full variant with additive translation channels as well (Bedrock position pixels, same convention as
     * clip position keys). Limb roots use translation to stay attached to the bending body segment they follow.
     */
    public static SkeletonPose evaluate(GeoModel model, AnimationClip clip, double timeSeconds,
                                        Map<String, Vector3f> additiveRotationDegrees,
                                        Map<String, Vector3f> additiveTranslationPixels) {
        Map<String, Matrix4f> matrices = new LinkedHashMap<>();
        double time = clip == null ? 0 : clip.sampleTime(timeSeconds);

        for (GeoModel.Bone bone : model.orderedBones()) {
            AnimationClip.BoneChannels channels = clip == null ? null : clip.channelsFor(bone.name);
            Vector3f position = channels == null ? new Vector3f() : channels.position(time);
            Vector3f rotation = channels == null ? new Vector3f() : channels.rotation(time);
            Vector3f scale = channels == null ? new Vector3f(1, 1, 1) : channels.scale(time);
            if (additiveRotationDegrees != null) {
                Vector3f delta = additiveRotationDegrees.get(bone.name);
                if (delta != null) {
                    rotation.add(delta);
                }
            }
            if (additiveTranslationPixels != null) {
                Vector3f translation = additiveTranslationPixels.get(bone.name);
                if (translation != null) {
                    position.add(translation);
                }
            }

            // GeckoLib snapshot conventions: translation (-x, y, z)/16; rotation X/Y negated, Z positive.
            float tx = -position.x / 16.0f;
            float ty = position.y / 16.0f;
            float tz = position.z / 16.0f;
            float rx = (float) Math.toRadians(-rotation.x);
            float ry = (float) Math.toRadians(-rotation.y);
            float rz = (float) Math.toRadians(rotation.z);

            Matrix4f local = GeoModel.localMatrix(bone, tx, ty, tz, rx, ry, rz, scale.x, scale.y, scale.z);
            Matrix4f parentWorld = bone.parent == null ? new Matrix4f() : matrices.getOrDefault(bone.parent, new Matrix4f());
            matrices.put(bone.name, new Matrix4f(parentWorld).mul(local));
        }
        return new SkeletonPose(matrices);
    }

    /**
     * Delta matrix that moves a rest-space point according to the current bone pose.
     */
    public Matrix4f boneDelta(GeoModel model, String boneName) {
        GeoModel.Bone bone = model.bone(boneName);
        if (bone == null) {
            return new Matrix4f();
        }
        Matrix4f current = boneMatrices.getOrDefault(boneName, bone.restWorld);
        Matrix4f restInverse = new Matrix4f(bone.restWorld).invert();
        return new Matrix4f(current).mul(restInverse);
    }
}
