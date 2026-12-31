package org.daylight.sonariaworld.common.creature.pose;

import org.joml.Vector3f;

import java.util.Collections;
import java.util.Map;

/**
 * Additive Bedrock/GeckoLib channel deltas produced by {@link ProceduralRig}.
 *
 * <p>{@code rotations}: raw rotation-channel degrees (X/Y negated relative to JOML, Z positive).
 * {@code translations}: raw position-channel pixels (same convention as Bedrock animation position
 * keys and GeckoLib {@code BoneSnapshot} translate values). Most bones only need rotations; limb roots
 * also use a translation delta so their pivots stay attached to the bending body segment they follow.</p>
 */
public record PoseDeltas(Map<String, Vector3f> rotations, Map<String, Vector3f> translations) {
    public static final PoseDeltas EMPTY = new PoseDeltas(Collections.emptyMap(), Collections.emptyMap());

    public boolean isEmpty() {
        return rotations.isEmpty() && translations.isEmpty();
    }
}
