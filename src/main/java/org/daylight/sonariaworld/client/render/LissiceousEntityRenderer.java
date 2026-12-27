package org.daylight.sonariaworld.client.render;

import com.geckolib.renderer.GeoEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.daylight.sonariaworld.common.entity.LissiceousEntity;

public class LissiceousEntityRenderer extends GeoEntityRenderer<LissiceousEntity, LivingEntityRenderState> {
    public LissiceousEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new LissiceousModel());
    }
}
