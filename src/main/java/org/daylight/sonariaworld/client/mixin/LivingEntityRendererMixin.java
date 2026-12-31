package org.daylight.sonariaworld.client.mixin;

import com.geckolib.renderer.base.GeoRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.daylight.sonariaworld.client.access.MorphRenderState;
import org.daylight.sonariaworld.client.ClientMorphManager;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.daylight.sonariaworld.client.ClientSecondaryPoseService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the vanilla player model submission with the morphed creature renderer.
 */
@Mixin(value = net.minecraft.client.renderer.entity.LivingEntityRenderer.class, priority = 1100)
public class LivingEntityRendererMixin {
    @Inject(
        method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void sonaria$renderMorph(
        net.minecraft.client.renderer.entity.state.LivingEntityRenderState state,
        PoseStack poseStack,
        SubmitNodeCollector collector,
        CameraRenderState cameraRenderState,
        CallbackInfo ci
    ) {
        if (!(state instanceof AvatarRenderState avatarState) || !(state instanceof MorphRenderState morphRenderState)) {
            return;
        }
        LivingEntity playerEntity = morphRenderState.sonaria$getRealPlayerEntity();
        if (!(playerEntity instanceof Player player)) {
            return;
        }
        if (!ClientMorphService.get(player).morphed()) {
            return;
        }
        LivingEntity morph = ClientMorphManager.getRenderEntity(player);
        if (morph == null) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        EntityRenderer<LivingEntity, EntityRenderState> renderer =
            (EntityRenderer<LivingEntity, EntityRenderState>) minecraft.getEntityRenderDispatcher().getRenderer(morph);
        if (renderer == null) {
            return;
        }
        float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        EntityRenderState morphState = renderer.createRenderState(morph, partialTick);
        morphState.lightCoords = avatarState.lightCoords;
        if (morphState instanceof GeoRenderState geoState) {
            geoState.addGeckolibData(
                ClientSecondaryPoseService.RENDER_POSE_TICKET,
                ClientSecondaryPoseService.get(player.getId())
            );
        }

        renderer.submit(morphState, poseStack, collector, cameraRenderState);
        ci.cancel();
    }
}
