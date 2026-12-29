package org.daylight.sonariaworld.client.mixin;

import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.daylight.sonariaworld.client.worldselection.AnchorPresetEditor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** Enables the Create World "Customize" button for the Anchor World preset. */
@Mixin(WorldCreationUiState.class)
public abstract class WorldCreationUiStateMixin {
    @Inject(method = "getPresetEditor", at = @At("HEAD"), cancellable = true)
    private void sonaria$anchorPresetEditor(CallbackInfoReturnable<PresetEditor> cir) {
        WorldCreationUiState self = (WorldCreationUiState) (Object) this;
        WorldCreationUiState.WorldTypeEntry entry = self.getWorldType();
        if (entry == null) {
            return;
        }
        Holder<WorldPreset> preset = entry.preset();
        if (preset == null) {
            return;
        }
        Optional<ResourceKey<WorldPreset>> key = preset.unwrapKey();
        if (key.isPresent() && key.get().equals(AnchorPresetEditor.PRESET_KEY)) {
            cir.setReturnValue(AnchorPresetEditor.INSTANCE);
        }
    }
}
