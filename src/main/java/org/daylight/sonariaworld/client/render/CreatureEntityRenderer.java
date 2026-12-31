package org.daylight.sonariaworld.client.render;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.RenderPassInfo;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.daylight.sonariaworld.client.ClientSecondaryPoseService;
import org.daylight.sonariaworld.common.creature.CreatureDefinition;
import org.daylight.sonariaworld.common.creature.CreatureDefinitions;
import org.daylight.sonariaworld.common.creature.pose.PoseDeltas;
import org.daylight.sonariaworld.common.creature.pose.ProceduralPoseState;
import org.daylight.sonariaworld.common.creature.pose.ProceduralRig;
import org.joml.Vector3f;

import java.util.Map;

/**
 * Shared GeckoLib renderer base that applies the server-authoritative procedural pose layer after the
 * normal Bedrock animation has been evaluated. The exact same bone deltas are applied to the server
 * {@code SkeletonPose} so bone-attached hitboxes stay aligned with the visible model.
 */
public abstract class CreatureEntityRenderer<T extends LivingEntity & GeoAnimatable>
    extends GeoEntityRenderer<T, LivingEntityRenderState> {
    private final String speciesId;
    private ProceduralRig rig;

    protected CreatureEntityRenderer(EntityRendererProvider.Context context, GeoModel<T> model, String speciesId) {
        super(context, model);
        this.speciesId = speciesId;
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<LivingEntityRenderState> info, BoneSnapshots snapshots) {
        ProceduralPoseState state = info.getOrDefaultGeckolibData(
            ClientSecondaryPoseService.RENDER_POSE_TICKET, ProceduralPoseState.ZERO);
        if (state == null || state.isZero()) {
            return;
        }
        ProceduralRig rig = resolveRig();
        if (rig == null) {
            return;
        }
        PoseDeltas deltas = rig.computeDeltas(state);
        for (Map.Entry<String, Vector3f> entry : deltas.rotations().entrySet()) {
            Vector3f delta = entry.getValue();
            // GeckoLib bone snapshots store rotations in radians (Bedrock X/Y are negated, Z is positive),
            // exactly like GeoModel.localMatrix / SkeletonPose on the server. Convert the raw channel degrees
            // before adding them so client visuals and server hitboxes match.
            float rx = (float) Math.toRadians(-delta.x);
            float ry = (float) Math.toRadians(-delta.y);
            float rz = (float) Math.toRadians(delta.z);
            snapshots.ifPresent(entry.getKey(), snapshot -> {
                snapshot.setRotX(snapshot.getRotX() + rx);
                snapshot.setRotY(snapshot.getRotY() + ry);
                snapshot.setRotZ(snapshot.getRotZ() + rz);
            });
        }
        for (Map.Entry<String, Vector3f> entry : deltas.translations().entrySet()) {
            Vector3f delta = entry.getValue();
            // Snapshot translations are raw Bedrock position pixels (X negated / 16 inside GeckoLib).
            snapshots.ifPresent(entry.getKey(), snapshot -> {
                snapshot.setTranslateX(snapshot.getTranslateX() + delta.x);
                snapshot.setTranslateY(snapshot.getTranslateY() + delta.y);
                snapshot.setTranslateZ(snapshot.getTranslateZ() + delta.z);
            });
        }
    }

    private ProceduralRig resolveRig() {
        if (rig == null) {
            rig = CreatureDefinitions.get(speciesId)
                .map(CreatureDefinition::proceduralRig)
                .orElse(null);
        }
        return rig;
    }
}
