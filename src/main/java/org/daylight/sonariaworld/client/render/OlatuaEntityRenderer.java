package org.daylight.sonariaworld.client.render;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.daylight.sonariaworld.common.entity.OlatuaEntity;

public class OlatuaEntityRenderer extends CreatureEntityRenderer<OlatuaEntity> {
    public OlatuaEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new OlatuaModel(), "olatua");
    }
}
