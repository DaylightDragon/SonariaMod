package org.daylight.sonariaworld.common.core.animation;

import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A single keyframed vector channel (Bedrock animation JSON).
 * Supports plain arrays, objects with `vector`, and pre/post/catmullrom handles.
 */
public final class AnimationChannel {
    public enum Interpolation {
        LINEAR,
        CATMULLROM
    }

    public record Key(double time, Vector3f pre, Vector3f post, Interpolation mode) {
        public Key(double time, Vector3f value) {
            this(time, value, value, Interpolation.LINEAR);
        }
    }

    private final List<Key> keys;
    private final Vector3f defaultValue;
    private final boolean isRotation;

    public AnimationChannel(List<Key> keys, Vector3f defaultValue, boolean isRotation) {
        this.keys = new ArrayList<>(keys);
        this.keys.sort(Comparator.comparingDouble(Key::time));
        this.defaultValue = new Vector3f(defaultValue);
        this.isRotation = isRotation;
    }

    public boolean isEmpty() {
        return keys.isEmpty();
    }

    public double length() {
        return keys.isEmpty() ? 0 : keys.get(keys.size() - 1).time();
    }

    public Vector3f sample(double time) {
        if (keys.isEmpty()) {
            return new Vector3f(defaultValue);
        }
        if (time <= keys.get(0).time()) {
            return new Vector3f(keys.get(0).pre());
        }
        Key last = keys.get(keys.size() - 1);
        if (time >= last.time()) {
            return new Vector3f(last.post());
        }

        int right = 0;
        while (right < keys.size() && keys.get(right).time() < time) {
            right++;
        }
        if (right <= 0) {
            return new Vector3f(keys.get(0).pre());
        }
        if (right >= keys.size()) {
            return new Vector3f(last.post());
        }

        Key from = keys.get(right - 1);
        Key to = keys.get(right);
        double span = to.time() - from.time();
        float t = span <= 1.0e-9 ? 0.0f : (float) ((time - from.time()) / span);

        Vector3f p1 = from.post();
        Vector3f p2 = to.pre();

        boolean catmull = from.mode() == Interpolation.CATMULLROM || to.mode() == Interpolation.CATMULLROM;
        if (!catmull) {
            return lerp(p1, p2, t);
        }

        Vector3f p0 = right >= 2 ? keys.get(right - 2).post() : p1;
        Vector3f p3 = right + 1 < keys.size() ? keys.get(right + 1).pre() : p2;
        return catmullRom(p0, p1, p2, p3, t);
    }

    public boolean isRotation() {
        return isRotation;
    }

    private static Vector3f lerp(Vector3f a, Vector3f b, float t) {
        return new Vector3f(a).lerp(b, t);
    }

    private static Vector3f catmullRom(Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return new Vector3f(
            catmullRom(p0.x, p1.x, p2.x, p3.x, t, t2, t3),
            catmullRom(p0.y, p1.y, p2.y, p3.y, t, t2, t3),
            catmullRom(p0.z, p1.z, p2.z, p3.z, t, t2, t3)
        );
    }

    private static float catmullRom(float p0, float p1, float p2, float p3, float t, float t2, float t3) {
        return 0.5f * ((2.0f * p1)
            + (-p0 + p2) * t
            + (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t2
            + (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t3);
    }
}
