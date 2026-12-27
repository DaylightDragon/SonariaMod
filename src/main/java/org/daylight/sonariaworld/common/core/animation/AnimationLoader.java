package org.daylight.sonariaworld.common.core.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AnimationLoader {
    private AnimationLoader() {
    }

    public static Map<String, AnimationClip> parse(JsonObject root) {
        Map<String, AnimationClip> result = new LinkedHashMap<>();
        JsonObject animations = root.getAsJsonObject("animations");
        if (animations == null) {
            return result;
        }
        for (Map.Entry<String, JsonElement> entry : animations.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            result.put(entry.getKey(), parseClip(entry.getKey(), entry.getValue().getAsJsonObject()));
        }
        return result;
    }

    private static AnimationClip parseClip(String name, JsonObject clipObject) {
        boolean loop = clipObject.has("loop") && clipObject.get("loop").getAsBoolean();
        double length = clipObject.has("animation_length") ? clipObject.get("animation_length").getAsDouble() : 0;
        Map<String, AnimationClip.BoneChannels> bones = new LinkedHashMap<>();
        double maxChannelLength = 0;

        JsonObject bonesObject = clipObject.getAsJsonObject("bones");
        if (bonesObject != null) {
            for (Map.Entry<String, JsonElement> boneEntry : bonesObject.entrySet()) {
                if (!boneEntry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject boneObject = boneEntry.getValue().getAsJsonObject();
                AnimationChannel position = parseChannel(boneObject.get("position"), new JsonVector(0, 0, 0).toVec(), false);
                AnimationChannel rotation = parseChannel(boneObject.get("rotation"), new JsonVector(0, 0, 0).toVec(), true);
                AnimationChannel scale = parseChannel(boneObject.get("scale"), new JsonVector(1, 1, 1).toVec(), false);
                if (position != null || rotation != null || scale != null) {
                    AnimationClip.BoneChannels channels = new AnimationClip.BoneChannels(position, rotation, scale);
                    bones.put(boneEntry.getKey(), channels);
                    maxChannelLength = Math.max(maxChannelLength, channels.length());
                }
            }
        }
        if (length <= 0) {
            length = maxChannelLength;
        }
        return new AnimationClip(name, loop, length, bones);
    }

    private static AnimationChannel parseChannel(JsonElement element, org.joml.Vector3f defaultValue, boolean rotation) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject channelObject = element.getAsJsonObject();
        List<AnimationChannel.Key> keys = new ArrayList<>();
        for (Map.Entry<String, JsonElement> keyEntry : channelObject.entrySet()) {
            double time;
            try {
                time = Double.parseDouble(keyEntry.getKey());
            } catch (NumberFormatException ignored) {
                continue;
            }
            keys.add(parseKey(time, keyEntry.getValue()));
        }
        if (keys.isEmpty()) {
            return null;
        }
        return new AnimationChannel(keys, defaultValue, rotation);
    }

    private static AnimationChannel.Key parseKey(double time, JsonElement element) {
        if (element.isJsonArray()) {
            return new AnimationChannel.Key(time, JsonVector.fromArray(element.getAsJsonArray()));
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            AnimationChannel.Interpolation mode = AnimationChannel.Interpolation.LINEAR;
            JsonElement lerp = object.get("lerp_mode");
            if (lerp != null && lerp.isJsonPrimitive() && "catmullrom".equalsIgnoreCase(lerp.getAsString())) {
                mode = AnimationChannel.Interpolation.CATMULLROM;
            }
            org.joml.Vector3f vector = object.has("vector") ? JsonVector.fromElement(object.get("vector")) : null;
            org.joml.Vector3f pre = object.has("pre") ? JsonVector.fromElement(object.get("pre")) : null;
            org.joml.Vector3f post = object.has("post") ? JsonVector.fromElement(object.get("post")) : null;
            if (vector != null) {
                if (pre == null) {
                    pre = vector;
                }
                if (post == null) {
                    post = vector;
                }
            }
            if (pre == null && post == null) {
                pre = post = new org.joml.Vector3f();
            } else if (pre == null) {
                pre = post;
            } else if (post == null) {
                post = pre;
            }
            return new AnimationChannel.Key(time, pre, post, mode);
        }
        return new AnimationChannel.Key(time, new org.joml.Vector3f());
    }

    private record JsonVector(float x, float y, float z) {
        static org.joml.Vector3f fromElement(JsonElement element) {
            if (element == null) {
                return new org.joml.Vector3f();
            }
            if (element.isJsonArray()) {
                return fromArray(element.getAsJsonArray());
            }
            if (element.isJsonObject()) {
                JsonObject object = element.getAsJsonObject();
                if (object.has("vector")) {
                    return fromElement(object.get("vector"));
                }
                if (object.has("post")) {
                    return fromElement(object.get("post"));
                }
                if (object.has("pre")) {
                    return fromElement(object.get("pre"));
                }
            }
            return new org.joml.Vector3f();
        }

        static org.joml.Vector3f fromArray(JsonArray array) {
            float x = array.size() > 0 ? array.get(0).getAsFloat() : 0;
            float y = array.size() > 1 ? array.get(1).getAsFloat() : 0;
            float z = array.size() > 2 ? array.get(2).getAsFloat() : 0;
            return new org.joml.Vector3f(x, y, z);
        }

        org.joml.Vector3f toVec() {
            return new org.joml.Vector3f(x, y, z);
        }
    }
}
