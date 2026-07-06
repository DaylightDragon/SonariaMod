package org.daylight.sonariaworld.common.entity.model.entity;

import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.common.SonariaWorld;
import org.daylight.sonariaworld.common.entity.species.LissiceousEntity;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class LissiceousModel extends DefaultedEntityGeoModel<LissiceousEntity> {
    public LissiceousModel() {
        super(Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "lissiceous"), "head");
    }
}
