package org.daylight.sonariaworld.common.core.hitbox;

import org.daylight.sonariaworld.common.core.math.Obb;
import org.daylight.sonariaworld.common.core.math.Transform;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Static hitbox definition. Positions/sizes are in Blockbench model space (pixels, y up),
 * bound to a skeleton bone. The runtime converts it to a world-space OBB every tick.
 *
 * rotationDegrees are applied around pivotPixels when set (matching Blockbench cube pivot),
 * otherwise around the cube center.
 */
public record HitboxDefinition(
    String id,
    String bone,
    Vector3f originPixels,
    Vector3f sizePixels,
    Vector3f rotationDegrees,
    Vector3f pivotPixels,
    HitboxKind kind,
    float damage,
    String attackAnimation,
    float activeFromSeconds,
    float activeToSeconds
) {
    /**
     * Full transform of this cube in unrested model space (Blockbench raw coordinates converted to blocks).
     * Bone transforms (including the root Model bone rotation and animation) are applied on top of it.
     */
    public Transform restTransform() {
        Transform t = new Transform();
        Vector3f centerModel = Transform.bedrockToModelSpace(
            new Vector3f(originPixels).add(new Vector3f(sizePixels).mul(0.5f))
        );
        t.rotation.set(Transform.quaternionFromBedrockEuler(rotationDegrees.x, rotationDegrees.y, rotationDegrees.z));

        if (pivotPixels != null) {
            Vector3f pivotModel = Transform.bedrockToModelSpace(pivotPixels);
            Vector3f offset = new Vector3f(centerModel).sub(pivotModel);
            t.rotation.transform(offset);
            centerModel = new Vector3f(pivotModel).add(offset);
        }
        t.position.set(centerModel);
        return t;
    }

    public Vector3f halfExtentsBlocks() {
        return new Vector3f(
            Math.abs(sizePixels.x) / 32.0f,
            Math.abs(sizePixels.y) / 32.0f,
            Math.abs(sizePixels.z) / 32.0f
        );
    }

    /**
     * Converts the blockbench-space OBB to world space.
     * The cube is authored in the same raw model space as exported GeoLib cubes, so it must be
     * transformed by the full current bone matrix (parents + rest rotations + animation), not by a
     * delta from the bone rest pose.
     */
    public Obb toWorldObb(Matrix4f boneCurrentWorld, Matrix4f root) {
        Transform rest = restTransform();
        Matrix4f world = new Matrix4f(root)
            .mul(boneCurrentWorld)
            .mul(rest.toMatrix());
        Vector3f center = world.transformPosition(new Vector3f());
        Quaternionf rotation = world.getUnnormalizedRotation(new Quaternionf());
        if (rotation.lengthSquared() > 1.0e-12f) {
            rotation.normalize();
        } else {
            rotation.identity();
        }
        Vector3f sx = new Vector3f(world.m00(), world.m01(), world.m02());
        Vector3f sy = new Vector3f(world.m10(), world.m11(), world.m12());
        Vector3f sz = new Vector3f(world.m20(), world.m21(), world.m22());
        Vector3f half = halfExtentsBlocks();
        Vector3f scaledHalf = new Vector3f(
            half.x * sx.length(),
            half.y * sy.length(),
            half.z * sz.length()
        );
        return new Obb(center, scaledHalf, rotation);
    }
}
