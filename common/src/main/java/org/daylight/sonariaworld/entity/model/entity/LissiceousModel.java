package org.daylight.sonariaworld.entity.model.entity;

import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.SonariaWorld;
import org.daylight.sonariaworld.entity.species.LissiceousEntity;
import org.daylight.sonariaworld.entity.species.OlatuaEntity;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class LissiceousModel extends DefaultedEntityGeoModel<LissiceousEntity> {
    public LissiceousModel() {
        super(Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "lissiceous"), "head");
    }
}
