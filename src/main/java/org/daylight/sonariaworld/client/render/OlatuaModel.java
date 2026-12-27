package org.daylight.sonariaworld.client.render;

import com.geckolib.model.DefaultedEntityGeoModel;
import net.minecraft.resources.Identifier;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.entity.OlatuaEntity;

public class OlatuaModel extends DefaultedEntityGeoModel<OlatuaEntity> {
    public OlatuaModel() {
        super(Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, "olatua"));
    }
}
