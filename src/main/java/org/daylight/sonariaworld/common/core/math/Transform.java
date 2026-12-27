package org.daylight.sonariaworld.common.core.math;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A full local transform (translation + rotation + scale).
 * Pure math type: must never depend on client-only Minecraft classes.
 */
public final class Transform {
    public final Vector3f position;
    public final Quaternionf rotation;
    public final Vector3f scale;

    public Transform() {
        this(new Vector3f(), new Quaternionf(), new Vector3f(1, 1, 1));
    }

    public Transform(Vector3f position, Quaternionf rotation, Vector3f scale) {
        this.position = new Vector3f(position);
        this.rotation = new Quaternionf(rotation);
        this.scale = new Vector3f(scale);
    }

    public static Transform identity() {
        return new Transform();
    }

    public Transform copy() {
        return new Transform(position, rotation, scale);
    }

    public Transform set(Transform other) {
        position.set(other.position);
        rotation.set(other.rotation);
        scale.set(other.scale);
        return this;
    }

    /**
     * Returns parent * child.
     */
    public static Transform compose(Transform parent, Transform child) {
        Vector3f scaled = new Vector3f(child.position).mul(parent.scale);
        parent.rotation.transform(scaled);
        scaled.add(parent.position);
        Quaternionf rot = new Quaternionf(parent.rotation).mul(child.rotation);
        Vector3f scl = new Vector3f(parent.scale).mul(child.scale);
        return new Transform(scaled, rot, scl);
    }

    public Transform mul(Transform child) {
        Transform result = compose(this, child);
        return set(result);
    }

    public Vector3f applyToPoint(Vector3f point) {
        Vector3f result = new Vector3f(point).mul(scale);
        rotation.transform(result);
        result.add(position);
        return result;
    }

    public Vector3f applyToDirection(Vector3f direction) {
        Vector3f result = new Vector3f(direction).mul(scale);
        rotation.transform(result);
        return result;
    }

    public Matrix4f toMatrix() {
        return toMatrix(new Matrix4f());
    }

    public Matrix4f toMatrix(Matrix4f dest) {
        dest.identity()
            .translate(position)
            .rotate(rotation)
            .scale(scale);
        return dest;
    }

    public static Transform fromMatrix(Matrix4f matrix) {
        Vector3f pos = matrix.getTranslation(new Vector3f());
        Quaternionf rot = matrix.getUnnormalizedRotation(new Quaternionf());
        if (rot.lengthSquared() > 1.0e-12f) {
            rot.normalize();
        } else {
            rot.identity();
        }
        Vector3f sx = new Vector3f(matrix.m00(), matrix.m01(), matrix.m02());
        Vector3f sy = new Vector3f(matrix.m10(), matrix.m11(), matrix.m12());
        Vector3f sz = new Vector3f(matrix.m20(), matrix.m21(), matrix.m22());
        float sxScale = sx.length();
        float syScale = sy.length();
        float szScale = sz.length();
        // Handle negative determinant (mirrored transforms).
        if (new Matrix3fDet(matrix).isNegative()) {
            sxScale = -sxScale;
        }
        return new Transform(pos, rot, new Vector3f(sxScale, syScale, szScale));
    }

    public static Quaternionf quaternionFromBedrockEuler(float xDeg, float yDeg, float zDeg) {
        // Blockbench cube rotation in GeckoLib pose space (ZYX order, values as authored in Blockbench).
        return new Quaternionf().rotationZYX(
            (float) Math.toRadians(zDeg),
            (float) Math.toRadians(yDeg),
            (float) Math.toRadians(xDeg)
        );
    }

    public static Vector3f bedrockToModelSpace(Vector3f bedrockPixels) {
        // Blockbench/GeckoLib pose-space coordinates match Blockbench pixels, converted to blocks.
        return new Vector3f(bedrockPixels.x / 16.0f, bedrockPixels.y / 16.0f, bedrockPixels.z / 16.0f);
    }

    /** Tiny helper to avoid pulling another class into imports. */
    private static final class Matrix3fDet {
        private final Matrix4f m;

        private Matrix3fDet(Matrix4f m) {
            this.m = m;
        }

        float det() {
            return m.m00() * (m.m11() * m.m22() - m.m12() * m.m21())
                - m.m01() * (m.m10() * m.m22() - m.m12() * m.m20())
                + m.m02() * (m.m10() * m.m21() - m.m11() * m.m20());
        }

        boolean isNegative() {
            return det() < 0;
        }
    }
}
