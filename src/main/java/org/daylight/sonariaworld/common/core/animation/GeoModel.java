package org.daylight.sonariaworld.common.core.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Skeleton parsed from a Bedrock geometry json.
 */
public final class GeoModel {
    public static final class Bone {
        public final String name;
        public final String parent;
        /** Pivot in GeckoLib model space (blocks), already X-mirrored. */
        public final Vector3f pivot;
        /** Rest rotation in radians, GeckoLib convention. */
        public final float restRotX;
        public final float restRotY;
        public final float restRotZ;
        public final List<Bone> children = new ArrayList<>();
        public Matrix4f restLocal;
        public Matrix4f restWorld;

        Bone(String name, String parent, Vector3f pivot, float restRotX, float restRotY, float restRotZ) {
            this.name = name;
            this.parent = parent;
            this.pivot = pivot;
            this.restRotX = restRotX;
            this.restRotY = restRotY;
            this.restRotZ = restRotZ;
        }
    }

    private final String identifier;
    private final Map<String, Bone> bones;
    private final List<Bone> orderedBones;

    public GeoModel(String identifier, Map<String, Bone> bones, List<Bone> orderedBones) {
        this.identifier = identifier;
        this.bones = bones;
        this.orderedBones = orderedBones;
        for (Bone bone : orderedBones) {
            Matrix4f parentWorld = bone.parent == null ? new Matrix4f() : bones.get(bone.parent).restWorld;
            bone.restLocal = localMatrix(bone, 0, 0, 0, 0, 0, 0, 1, 1, 1);
            bone.restWorld = new Matrix4f(parentWorld).mul(bone.restLocal);
        }
    }

    public String identifier() {
        return identifier;
    }

    public Map<String, Bone> bones() {
        return bones;
    }

    public Bone bone(String name) {
        return bones.get(name);
    }

    public List<Bone> orderedBones() {
        return orderedBones;
    }

    public static Matrix4f localMatrix(Bone bone,
                                       float animTxBlocks, float animTyBlocks, float animTzBlocks,
                                       float animRotX, float animRotY, float animRotZ,
                                       float scaleX, float scaleY, float scaleZ) {
        // Matches GeckoLib: T(animOffset) * T(pivot) * R(ZYX: rotZ,rotY,rotX) * S * T(-pivot)
        Matrix4f result = new Matrix4f();
        result.translate(animTxBlocks, animTyBlocks, animTzBlocks);
        result.translate(bone.pivot);
        Quaternionf rotation = new Quaternionf().rotationZYX(
            bone.restRotZ + animRotZ,
            bone.restRotY + animRotY,
            bone.restRotX + animRotX
        );
        result.rotate(rotation);
        result.scale(scaleX, scaleY, scaleZ);
        result.translate(-bone.pivot.x, -bone.pivot.y, -bone.pivot.z);
        return result;
    }

    public static GeoModel parse(String identifier, JsonObject root) {
        JsonArray geometryArray = root.getAsJsonArray("minecraft:geometry");
        if (geometryArray == null || geometryArray.isEmpty()) {
            throw new IllegalArgumentException("No minecraft:geometry in model " + identifier);
        }
        JsonObject geometry = geometryArray.get(0).getAsJsonObject();
        JsonObject description = geometry.has("description") ? geometry.getAsJsonObject("description") : null;
        String geometryId = description != null && description.has("identifier")
            ? description.get("identifier").getAsString()
            : identifier;

        Map<String, Bone> byName = new LinkedHashMap<>();
        List<Bone> ordered = new ArrayList<>();
        JsonArray bonesArray = geometry.getAsJsonArray("bones");
        if (bonesArray != null) {
            for (JsonElement element : bonesArray) {
                JsonObject boneObject = element.getAsJsonObject();
                String name = boneObject.get("name").getAsString();
                String parent = boneObject.has("parent") ? boneObject.get("parent").getAsString() : null;
                Vector3f pivot = readVec(boneObject.getAsJsonArray("pivot"), new Vector3f());
                Vector3f rotation = readVec(boneObject.getAsJsonArray("rotation"), new Vector3f());
                Vector3f posePivot = new Vector3f(-pivot.x / 16.0f, pivot.y / 16.0f, pivot.z / 16.0f);
                float rotX = (float) Math.toRadians(-rotation.x);
                float rotY = (float) Math.toRadians(-rotation.y);
                float rotZ = (float) Math.toRadians(rotation.z);
                Bone bone = new Bone(name, parent, posePivot, rotX, rotY, rotZ);
                byName.put(name, bone);
            }
        }
        // Topological order: add parents before children regardless of JSON ordering.
        for (Bone bone : byName.values()) {
            String parentName = bone.parent;
            while (parentName != null && byName.containsKey(parentName) && !ordered.contains(byName.get(parentName))) {
                ordered.add(byName.get(parentName));
                parentName = byName.get(parentName).parent;
            }
            if (!ordered.contains(bone)) {
                ordered.add(bone);
            }
        }
        for (Bone bone : ordered) {
            if (bone.parent != null && byName.containsKey(bone.parent)) {
                byName.get(bone.parent).children.add(bone);
            }
        }
        return new GeoModel(geometryId, byName, ordered);
    }

    private static Vector3f readVec(JsonArray array, Vector3f fallback) {
        if (array == null) {
            return fallback;
        }
        return new Vector3f(
            array.size() > 0 ? array.get(0).getAsFloat() : 0,
            array.size() > 1 ? array.get(1).getAsFloat() : 0,
            array.size() > 2 ? array.get(2).getAsFloat() : 0
        );
    }
}
