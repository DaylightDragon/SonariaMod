package org.daylight.sonariaworld.client.render;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.daylight.sonariaworld.common.entity.LissiceousEntity;

public class LissiceousEntityRenderer extends CreatureEntityRenderer<LissiceousEntity> {
    public LissiceousEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new LissiceousModel(), "lissiceous");
    }
}
