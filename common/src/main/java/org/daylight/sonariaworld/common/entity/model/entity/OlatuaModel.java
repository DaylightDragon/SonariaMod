package org.daylight.sonariaworld.common.entity.model.entity;

import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.common.SonariaWorld;
import org.daylight.sonariaworld.common.entity.species.OlatuaEntity;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class OlatuaModel extends DefaultedEntityGeoModel<OlatuaEntity> {
    public OlatuaModel() {
        super(Identifier.fromNamespaceAndPath(SonariaWorld.MOD_ID, "olatua"), "head");
    }
}
