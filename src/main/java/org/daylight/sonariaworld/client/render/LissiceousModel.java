package org.daylight.sonariaworld.client.render;

import com.geckolib.model.DefaultedEntityGeoModel;
import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.entity.LissiceousEntity;

public class LissiceousModel extends DefaultedEntityGeoModel<LissiceousEntity> {
    public LissiceousModel() {
        super(Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, "lissiceous"));
    }
}
