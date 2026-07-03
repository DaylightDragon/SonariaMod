package org.daylight.sonariaworld.entity.renderer.entity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.daylight.sonariaworld.entity.model.entity.LissiceousModel;
import org.daylight.sonariaworld.entity.model.entity.OlatuaModel;
import org.daylight.sonariaworld.entity.species.LissiceousEntity;
import org.daylight.sonariaworld.entity.species.OlatuaEntity;
import org.jspecify.annotations.NonNull;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.base.GeoRenderState;

public class LissiceousEntityRenderer<R extends LivingEntityRenderState & GeoRenderState> extends GeoEntityRenderer<LissiceousEntity, @NonNull R> {
    public LissiceousEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new LissiceousModel());

        // Add the glow layer
//        withRenderLayer(AutoGlowingGeoLayer::new);
    }

//    @Override
//    public void preRenderPass(RenderPassInfo<@NonNull R> renderPassInfo, SubmitNodeCollector renderTasks) {
//        super.preRenderPass(renderPassInfo, renderTasks);
//    }
}
