package org.daylight.sonariaworld.common.core.math;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Oriented bounding box. Supports arbitrary dimensions and rotation around all axes.
 */
public final class Obb {
    private static final float EPSILON = 1.0e-6f;

    public final Vector3f center;
    public final Vector3f halfExtents;
    public final Quaternionf rotation;

    public Obb(Vector3f center, Vector3f halfExtents, Quaternionf rotation) {
        this.center = new Vector3f(center);
        this.halfExtents = new Vector3f(halfExtents);
        this.rotation = new Quaternionf(rotation);
        if (this.rotation.lengthSquared() > 1.0e-12f) {
            this.rotation.normalize();
        } else {
            this.rotation.identity();
        }
    }

    public Obb copy() {
        return new Obb(center, halfExtents, rotation);
    }

    public Obb transformedBy(Transform transform) {
        return transformedBy(transform.toMatrix());
    }

    public Obb transformedBy(Matrix4f matrix) {
        Vector3f newCenter = matrix.transformPosition(new Vector3f(center));
        Quaternionf newRotation = matrix.getUnnormalizedRotation(new Quaternionf()).mul(rotation);
        if (newRotation.lengthSquared() > 1.0e-12f) {
            newRotation.normalize();
        } else {
            newRotation.identity();
        }

        Vector3f sx = new Vector3f(matrix.m00(), matrix.m01(), matrix.m02());
        Vector3f sy = new Vector3f(matrix.m10(), matrix.m11(), matrix.m12());
        Vector3f sz = new Vector3f(matrix.m20(), matrix.m21(), matrix.m22());
        Vector3f newHalf = new Vector3f(
            halfExtents.x * sx.length(),
            halfExtents.y * sy.length(),
            halfExtents.z * sz.length()
        );
        return new Obb(newCenter, newHalf, newRotation);
    }

    public Vector3f[] axes() {
        return new Vector3f[]{
            rotation.transform(new Vector3f(1, 0, 0)),
            rotation.transform(new Vector3f(0, 1, 0)),
            rotation.transform(new Vector3f(0, 0, 1))
        };
    }

    public Vector3f[] corners() {
        Vector3f[] axes = axes();
        Vector3f[] result = new Vector3f[8];
        int index = 0;
        for (int ix = -1; ix <= 1; ix += 2) {
            for (int iy = -1; iy <= 1; iy += 2) {
                for (int iz = -1; iz <= 1; iz += 2) {
                    Vector3f point = new Vector3f(center);
                    point.fma(ix * halfExtents.x, axes[0]);
                    point.fma(iy * halfExtents.y, axes[1]);
                    point.fma(iz * halfExtents.z, axes[2]);
                    result[index++] = point;
                }
            }
        }
        return result;
    }

    /**
     * Separating axis test for two OBBs.
     */
    public boolean intersects(Obb other) {
        Vector3f[] a = axes();
        Vector3f[] b = other.axes();
        Vector3f t = new Vector3f(other.center).sub(center);

        // 3 axes of A
        for (int i = 0; i < 3; i++) {
            float ra = halfExtents.get(i);
            float rb = other.halfExtents.x * Math.abs(a[i].dot(b[0]))
                + other.halfExtents.y * Math.abs(a[i].dot(b[1]))
                + other.halfExtents.z * Math.abs(a[i].dot(b[2]));
            if (Math.abs(t.dot(a[i])) > ra + rb + EPSILON) {
                return false;
            }
        }
        // 3 axes of B
        for (int i = 0; i < 3; i++) {
            float ra = halfExtents.x * Math.abs(a[0].dot(b[i]))
                + halfExtents.y * Math.abs(a[1].dot(b[i]))
                + halfExtents.z * Math.abs(a[2].dot(b[i]));
            float rb = other.halfExtents.get(i);
            if (Math.abs(t.dot(b[i])) > ra + rb + EPSILON) {
                return false;
            }
        }
        // 9 cross axes
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                Vector3f axis = new Vector3f(a[i]).cross(b[j]);
                if (axis.lengthSquared() < 1.0e-8f) {
                    continue;
                }
                axis.normalize();
                float ra = halfExtents.dot(new Vector3f(
                    Math.abs(axis.dot(a[0])),
                    Math.abs(axis.dot(a[1])),
                    Math.abs(axis.dot(a[2]))
                ));
                float rb = other.halfExtents.dot(new Vector3f(
                    Math.abs(axis.dot(b[0])),
                    Math.abs(axis.dot(b[1])),
                    Math.abs(axis.dot(b[2]))
                ));
                if (Math.abs(t.dot(axis)) > ra + rb + EPSILON) {
                    return false;
                }
            }
        }
        return true;
    }

    public Vector3f getMin() {
        float ex = Math.abs(rotation.x) * halfExtents.x + Math.abs(rotation.y) * halfExtents.y + Math.abs(rotation.z) * halfExtents.z;
        Vector3f[] axes = axes();
        float x = Math.abs(axes[0].x) * halfExtents.x + Math.abs(axes[1].x) * halfExtents.y + Math.abs(axes[2].x) * halfExtents.z;
        float y = Math.abs(axes[0].y) * halfExtents.x + Math.abs(axes[1].y) * halfExtents.y + Math.abs(axes[2].y) * halfExtents.z;
        float z = Math.abs(axes[0].z) * halfExtents.x + Math.abs(axes[1].z) * halfExtents.y + Math.abs(axes[2].z) * halfExtents.z;
        return new Vector3f(center.x - x, center.y - y, center.z - z);
    }

    public Vector3f getMax() {
        Vector3f[] axes = axes();
        float x = Math.abs(axes[0].x) * halfExtents.x + Math.abs(axes[1].x) * halfExtents.y + Math.abs(axes[2].x) * halfExtents.z;
        float y = Math.abs(axes[0].y) * halfExtents.x + Math.abs(axes[1].y) * halfExtents.y + Math.abs(axes[2].y) * halfExtents.z;
        float z = Math.abs(axes[0].z) * halfExtents.x + Math.abs(axes[1].z) * halfExtents.y + Math.abs(axes[2].z) * halfExtents.z;
        return new Vector3f(center.x + x, center.y + y, center.z + z);
    }
}
