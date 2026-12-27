package org.daylight.sonariaworld.common.core.animation;

import org.joml.Vector3f;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One animation clip parsed from a Bedrock animation JSON file.
 */
public final class AnimationClip {
    private final String name;
    private final boolean loop;
    private final double lengthSeconds;
    private final Map<String, BoneChannels> bones;

    public AnimationClip(String name, boolean loop, double lengthSeconds, Map<String, BoneChannels> bones) {
        this.name = name;
        this.loop = loop;
        this.lengthSeconds = lengthSeconds;
        this.bones = Collections.unmodifiableMap(new LinkedHashMap<>(bones));
    }

    public String name() {
        return name;
    }

    public boolean loop() {
        return loop;
    }

    public double lengthSeconds() {
        return lengthSeconds;
    }

    public Map<String, BoneChannels> bones() {
        return bones;
    }

    public BoneChannels channelsFor(String boneName) {
        return bones.get(boneName);
    }

    public double sampleTime(double animationTime) {
        if (lengthSeconds <= 0) {
            return 0;
        }
        if (loop) {
            double t = animationTime % lengthSeconds;
            return t < 0 ? t + lengthSeconds : t;
        }
        return Math.max(0, Math.min(animationTime, lengthSeconds));
    }

    public static final class BoneChannels {
        private final AnimationChannel position;
        private final AnimationChannel rotation;
        private final AnimationChannel scale;

        public BoneChannels(AnimationChannel position, AnimationChannel rotation, AnimationChannel scale) {
            this.position = position;
            this.rotation = rotation;
            this.scale = scale;
        }

        public Vector3f position(double time) {
            return position == null ? new Vector3f() : position.sample(time);
        }

        public Vector3f rotation(double time) {
            return rotation == null ? new Vector3f() : rotation.sample(time);
        }

        public Vector3f scale(double time) {
            return scale == null ? new Vector3f(1, 1, 1) : scale.sample(time);
        }

        public double length() {
            double result = 0;
            if (position != null) {
                result = Math.max(result, position.length());
            }
            if (rotation != null) {
                result = Math.max(result, rotation.length());
            }
            if (scale != null) {
                result = Math.max(result, scale.length());
            }
            return result;
        }
    }
}
