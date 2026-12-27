package org.daylight.sonariaworld.client.render;

import com.geckolib.renderer.GeoEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.daylight.sonariaworld.common.entity.OlatuaEntity;

public class OlatuaEntityRenderer extends GeoEntityRenderer<OlatuaEntity, LivingEntityRenderState> {
    public OlatuaEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new OlatuaModel());
    }
}
