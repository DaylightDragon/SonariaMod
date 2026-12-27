package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Options.class)
public class OptionsMixin {
    @ModifyVariable(method = "setCameraType", at = @At("HEAD"), argsOnly = true)
    private CameraType sonaria$disableFrontCameraForMorph(CameraType cameraType) {
        if (cameraType == CameraType.THIRD_PERSON_FRONT) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null && ClientMorphService.get(mc.player).morphed()) {
                return CameraType.FIRST_PERSON;
            }
        }
        return cameraType;
    }
}
