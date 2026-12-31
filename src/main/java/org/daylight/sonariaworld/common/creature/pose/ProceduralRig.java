package org.daylight.sonariaworld.common.creature.pose;

import org.daylight.sonariaworld.common.core.animation.GeoModel;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Automatically derived procedural rig for a {@link GeoModel}.
 *
 * <p>No per-creature bone lists or hand authored weights: the rig is inferred from the rest skeleton and
 * cube bounds. Every procedural modifier is a smooth 3-D rotation field over the model's longitudinal
 * coordinate (forward = -Z, head end positive, tail end negative). For each bone the desired global
 * (model space) orientation is computed first; the local delta is then obtained relative to the parent
 * field orientation and converted into GeckoLib/Bedrock rotation-channel degrees. That makes the same
 * offsets usable by the server {@code SkeletonPose} (hitboxes) and the client GeckoLib bone snapshots.</p>
 *
 * <p>The body anchor is found structurally: it is the hub where the head-most and tail-most mesh subtrees
 * meet (the torso in ordinary rigs); if that hub carries no cubes of its own, the mesh-bearing descendant
 * closest to the head-tail midpoint is used. The head assembly is found by walking up from the head-most
 * mesh bone through front mesh branch hubs (skull with jaw/eyes/crests): all of its members share one field
 * sample so the head, jaw and eyes stay rigid relative to each other. Front and tail extents are normalised
 * separately, so both ends reach full bend strength even when a long tail makes the body asymmetric.</p>
 *
 * <p>Bones with no cubes (organisational helpers), or bones whose pivot is suspiciously far from their
 * geometry (broken/legacy rigs), keep identity local delta and inherit their parent's rotation; their
 * children compensate automatically, so the field still follows the intended bend without wild orbiting.</p>
 */
public final class ProceduralRig {
    /** Pivot offset (in body-length units) above which a bone's own pivot is considered unreliable. */
    private static final float PIVOT_EXCLUDE_RATIO = 0.45f;
    /** Look-at blends in from this longitudinal coordinate (0 = torso anchor, 1 = head joint). */
    private static final float LOOK_START = 0.30f;
    /** A mesh-bearing ancestor in the front quarter with several mesh children can be the head assembly root. */
    private static final float HEAD_HUB_FRONT_SHARE = 0.25f;
    /** Fallback half-length used only when the skeleton has no usable mesh centres at all. */
    private static final float MIN_HALF_LENGTH = 0.05f;

    private final List<BoneRig> bones;
    private final Vector3f anchor = new Vector3f();
    private final float frontExtent;
    private final float tailExtent;
    private final String debugSummary;

    public ProceduralRig(GeoModel model) {
        List<GeoModel.Bone> ordered = model.orderedBones();
        int n = ordered.size();
        this.bones = new ArrayList<>(n);
        Map<String, Integer> indexByName = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            indexByName.put(ordered.get(i).name, i);
            this.bones.add(new BoneRig(ordered.get(i).name));
        }

        // 1) Own geometry centres and bounds in rest pose.
        Vector3f worldMin = new Vector3f(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
        Vector3f worldMax = new Vector3f(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
        int headMeshIndex = -1;
        int tailMeshIndex = -1;
        for (int i = 0; i < n; i++) {
            GeoModel.Bone bone = ordered.get(i);
            BoneRig rig = this.bones.get(i);
            rig.parentIndex = bone.parent == null ? -1 : indexByName.getOrDefault(bone.parent, -1);
            GeoModel.Bone parentBone = bone.parent == null ? null : model.bone(bone.parent);
            rig.parentRest.set(parentBone == null ? new Quaternionf() : restRotation(parentBone.restWorld));
            rig.parentRestInv.set(rig.parentRest).conjugate();

            if (bone.geometryMin != null && bone.geometryMax != null) {
                Vector3f centerLocal = new Vector3f(bone.geometryMin).add(bone.geometryMax).mul(0.5f);
                bone.restWorld.transformPosition(centerLocal, rig.geometryCenter);
                rig.hasGeometry = true;
                if (headMeshIndex < 0 || rig.geometryCenter.z < this.bones.get(headMeshIndex).geometryCenter.z) {
                    headMeshIndex = i;
                }
                if (tailMeshIndex < 0 || rig.geometryCenter.z > this.bones.get(tailMeshIndex).geometryCenter.z) {
                    tailMeshIndex = i;
                }
                expandBounds(bone, worldMin, worldMax);
            }
        }

        // 2) Subtree sample centres for bones without own cubes (debug/fallback only; such bones are excluded).
        double[] sumX = new double[n];
        double[] sumY = new double[n];
        double[] sumZ = new double[n];
        int[] geomCount = new int[n];
        for (int i = 0; i < n; i++) {
            BoneRig rig = this.bones.get(i);
            if (rig.hasGeometry) {
                sumX[i] = rig.geometryCenter.x;
                sumY[i] = rig.geometryCenter.y;
                sumZ[i] = rig.geometryCenter.z;
                geomCount[i] = 1;
            }
        }
        for (int i = n - 1; i >= 0; i--) {
            int p = this.bones.get(i).parentIndex;
            if (p >= 0) {
                sumX[p] += sumX[i];
                sumY[p] += sumY[i];
                sumZ[p] += sumZ[i];
                geomCount[p] += geomCount[i];
            }
        }

        // 3) Body anchor: the hub where the head-most and tail-most mesh subtrees meet (ordinary rigs put the
        //    torso there). If that hub has no cubes itself, take its mesh bone closest to the head-tail midpoint.
        int anchorIndex = findBodyAnchorIndex(headMeshIndex, tailMeshIndex);
        if (anchorIndex >= 0) {
            this.anchor.set(this.bones.get(anchorIndex).geometryCenter);
        } else if (worldMin.x < worldMax.x) {
            this.anchor.set((worldMin.x + worldMax.x) * 0.5f, (worldMin.y + worldMax.y) * 0.5f, (worldMin.z + worldMax.z) * 0.5f);
        }

        // 4) Head assembly: from the head-most mesh bone, climb through mesh-bearing branch hubs in the front
        //    region (skull with jaw/eyes/crests). All its members share one field sample so the head turns rigidly.
        int[] meshChildren = new int[n];
        for (int i = 0; i < n; i++) {
            BoneRig rig = this.bones.get(i);
            if (rig.hasGeometry && rig.parentIndex >= 0) {
                meshChildren[rig.parentIndex]++;
            }
        }
        int headBone = headMeshIndex;
        if (headMeshIndex >= 0) {
            float rawFront = Math.max(MIN_HALF_LENGTH, this.anchor.z - this.bones.get(headMeshIndex).geometryCenter.z);
            int current = headMeshIndex;
            for (int hop = 0; hop < 8; hop++) {
                int p = this.bones.get(current).parentIndex;
                if (p < 0 || !this.bones.get(p).hasGeometry || meshChildren[p] < 2) {
                    break;
                }
                if (this.anchor.z - this.bones.get(p).geometryCenter.z < rawFront * HEAD_HUB_FRONT_SHARE) {
                    break;
                }
                current = p;
            }
            headBone = current;
        }

        // 5) Longitudinal extents: the head joint is s = +1, tail mesh centres reach s = -1.
        float front = headBone >= 0 ? this.anchor.z - this.bones.get(headBone).geometryCenter.z : 0.0f;
        float tail = 0.0f;
        for (int i = 0; i < n; i++) {
            BoneRig rig = this.bones.get(i);
            if (rig.hasGeometry) {
                tail = Math.max(tail, rig.geometryCenter.z - this.anchor.z);
            }
        }
        this.frontExtent = Math.max(MIN_HALF_LENGTH, front);
        this.tailExtent = Math.max(MIN_HALF_LENGTH, tail);
        // Pivot sanity uses a body-scale length rather than the full tail length so broken tail/neck pivots stay caught.
        float pivotScale = Math.max(this.frontExtent, Math.min(this.tailExtent, 2.0f * this.frontExtent));

        // 6) Longitudinal sample, look weight + pivot sanity check for every bone.
        List<String> excludedNames = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            GeoModel.Bone bone = ordered.get(i);
            BoneRig rig = this.bones.get(i);
            Vector3f worldPivot = bone.restWorld.transformPosition(new Vector3f(bone.pivot));
            Vector3f sample;
            if (rig.hasGeometry) {
                sample = rig.geometryCenter;
            } else if (geomCount[i] > 0) {
                sample = new Vector3f(
                    (float) (sumX[i] / geomCount[i]),
                    (float) (sumY[i] / geomCount[i]),
                    (float) (sumZ[i] / geomCount[i])
                );
            } else {
                sample = worldPivot;
            }
            rig.headAssembly = headBone >= 0 && isDescendantOf(i, headBone);
            if (rig.headAssembly) {
                rig.longitudinal = 1.0f;
                rig.lookWeight = 1.0f;
            } else {
                float dz = this.anchor.z - sample.z;
                float normalized = dz >= 0.0f ? dz / this.frontExtent : dz / this.tailExtent;
                rig.longitudinal = clamp(normalized, -1.0f, 1.0f);
                rig.lookWeight = rig.longitudinal > LOOK_START
                    ? smoothstep(LOOK_START, 1.0f, rig.longitudinal)
                    : 0.0f;
            }
            float pivotOffset = worldPivot.distance(sample) / pivotScale;
            rig.excluded = !rig.hasGeometry || pivotOffset > PIVOT_EXCLUDE_RATIO;
            if (rig.excluded) {
                excludedNames.add(bone.name + String.format(Locale.ROOT, "(s=%.2f,off=%.2f)", rig.longitudinal, pivotOffset));
            }
        }

        StringBuilder summary = new StringBuilder();
        summary.append("ProceduralRig anchor=(")
            .append(fmt(this.anchor.x)).append(',')
            .append(fmt(this.anchor.y)).append(',')
            .append(fmt(this.anchor.z)).append(") head=")
            .append(headBone >= 0 ? ordered.get(headBone).name : "none")
            .append(" front=").append(fmt(this.frontExtent))
            .append(" tail=").append(fmt(this.tailExtent)).append(" bones=").append(n)
            .append(" excluded=").append(excludedNames);
        for (int i = 0; i < n; i++) {
            BoneRig rig = this.bones.get(i);
            if (!rig.excluded) {
                summary.append(' ').append(rig.name).append(":s=").append(fmt(rig.longitudinal));
            }
        }
        this.debugSummary = summary.toString();
    }

    private int findBodyAnchorIndex(int headMeshIndex, int tailMeshIndex) {
        if (headMeshIndex < 0 || tailMeshIndex < 0) {
            return -1;
        }
        // Lowest common ancestor of the head-most and tail-most mesh bones.
        java.util.Set<Integer> ancestors = new java.util.HashSet<>();
        for (int i = headMeshIndex; i >= 0; i = this.bones.get(i).parentIndex) {
            ancestors.add(i);
        }
        int lca = tailMeshIndex;
        while (lca >= 0 && !ancestors.contains(lca)) {
            lca = this.bones.get(lca).parentIndex;
        }
        if (lca >= 0 && this.bones.get(lca).hasGeometry) {
            return lca;
        }
        // Hub has no own cubes: pick a mesh-bearing descendant nearest to the midpoint between the two ends.
        Vector3f head = this.bones.get(headMeshIndex).geometryCenter;
        Vector3f tail = this.bones.get(tailMeshIndex).geometryCenter;
        float midX = (head.x + tail.x) * 0.5f;
        float midY = (head.y + tail.y) * 0.5f;
        float midZ = (head.z + tail.z) * 0.5f;
        int best = -1;
        float bestDistance = Float.POSITIVE_INFINITY;
        for (int i = 0; i < this.bones.size(); i++) {
            BoneRig rig = this.bones.get(i);
            if (!rig.hasGeometry) {
                continue;
            }
            if (lca >= 0 && !isDescendantOf(i, lca)) {
                continue;
            }
            float dx = rig.geometryCenter.x - midX;
            float dy = rig.geometryCenter.y - midY;
            float dz = rig.geometryCenter.z - midZ;
            float distance = dx * dx + dy * dy + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private boolean isDescendantOf(int boneIndex, int ancestorIndex) {
        for (int i = boneIndex; i >= 0; i = this.bones.get(i).parentIndex) {
            if (i == ancestorIndex) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        for (BoneRig bone : this.bones) {
            if (!bone.excluded) {
                return false;
            }
        }
        return true;
    }

    public String debugSummary() {
        return this.debugSummary;
    }

    /**
     * Computes per-bone additive rotation-channel deltas (Bedrock/GeckoLib degrees: X/Y are negated relative to
     * JOML, Z positive) for the given smoothed pose state. Keys are only bones with a non-identity delta.
     */
    public Map<String, Vector3f> computeDeltas(ProceduralPoseState state) {
        if (state == null || state.isZero() || this.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Vector3f> result = new LinkedHashMap<>();
        int n = this.bones.size();
        Quaternionf[] actualGlobal = new Quaternionf[n];
        Quaternionf identity = new Quaternionf();
        Quaternionf rel = new Quaternionf();
        Quaternionf localDelta = new Quaternionf();
        for (int i = 0; i < n; i++) {
            BoneRig bone = this.bones.get(i);
            Quaternionf parentGlobal = bone.parentIndex >= 0 ? actualGlobal[bone.parentIndex] : identity;
            if (parentGlobal == null) {
                parentGlobal = identity;
            }
            if (bone.excluded) {
                actualGlobal[i] = parentGlobal;
                continue;
            }
            Quaternionf target = new Quaternionf();
            computeFieldRotation(bone, state, target);
            rel.set(parentGlobal).conjugate().mul(target);
            localDelta.set(bone.parentRestInv).mul(rel).mul(bone.parentRest).normalize();
            Vector3f euler = toRawPoseEulerDegrees(localDelta);
            if (Math.abs(euler.x) > 1.0e-4f || Math.abs(euler.y) > 1.0e-4f || Math.abs(euler.z) > 1.0e-4f) {
                result.put(bone.name, euler);
            }
            actualGlobal[i] = target;
        }
        return result;
    }

    private static void computeFieldRotation(BoneRig bone, ProceduralPoseState state, Quaternionf dest) {
        float s = clamp(bone.longitudinal, -1.0f, 1.0f);
        // Odd increasing profile: zero at the torso anchor, weak near the centre, full at both ends.
        float steerProfile = s * (0.35f + 0.65f * s * s);
        float steerYaw = (float) Math.toRadians(-state.steer() * ProceduralPoseController.MAX_STEER_BEND_DEGREES * steerProfile);

        float lookYaw = (float) Math.toRadians(-state.lookYawDeg() * bone.lookWeight);
        float lookPitch = (float) Math.toRadians(-state.lookPitchDeg() * bone.lookWeight);

        dest.rotationY(steerYaw + lookYaw);
        if (Math.abs(lookPitch) > 1.0e-7f) {
            dest.mul(new Quaternionf().rotationX(lookPitch));
        }
    }

    /** Converts a local JOML quaternion (D = Rz*Ry*Rx) to raw GeckoLib/Bedrock rotation channel degrees. */
    private static Vector3f toRawPoseEulerDegrees(Quaternionf q) {
        Vector3f e = q.getEulerAnglesZYX(new Vector3f());
        return new Vector3f(
            -(float) Math.toDegrees(e.x),
            -(float) Math.toDegrees(e.y),
            (float) Math.toDegrees(e.z)
        );
    }

    private static Quaternionf restRotation(Matrix4f matrix) {
        Quaternionf q = matrix.getNormalizedRotation(new Quaternionf());
        if (q.lengthSquared() < 1.0e-8f) {
            q.identity();
        } else {
            q.normalize();
        }
        return q;
    }

    private static void expandBounds(GeoModel.Bone bone, Vector3f worldMin, Vector3f worldMax) {
        Vector3f min = bone.geometryMin;
        Vector3f max = bone.geometryMax;
        Vector3f corner = new Vector3f();
        for (int c = 0; c < 8; c++) {
            corner.set(
                (c & 1) == 0 ? min.x : max.x,
                (c & 2) == 0 ? min.y : max.y,
                (c & 4) == 0 ? min.z : max.z
            );
            bone.restWorld.transformPosition(corner);
            worldMin.min(corner);
            worldMax.max(corner);
        }
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String fmt(float value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static final class BoneRig {
        final String name;
        int parentIndex = -1;
        float longitudinal;
        float lookWeight;
        boolean hasGeometry;
        boolean headAssembly;
        boolean excluded = true;
        final Vector3f geometryCenter = new Vector3f();
        final Quaternionf parentRest = new Quaternionf();
        final Quaternionf parentRestInv = new Quaternionf();

        BoneRig(String name) {
            this.name = name;
        }
    }
}
