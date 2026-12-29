package org.daylight.sonariaworld.client.worldselection;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.daylight.sonariaworld.SonariaWorldCommon;

/** Registers the Create World "Customize" screen for the anchored circular world preset. */
public final class AnchorPresetEditor implements PresetEditor {
    public static final ResourceKey<WorldPreset> PRESET_KEY = ResourceKey.create(
        Registries.WORLD_PRESET,
        Identifier.fromNamespaceAndPath(SonariaWorldCommon.MOD_ID, "anchors")
    );
    public static final AnchorPresetEditor INSTANCE = new AnchorPresetEditor();

    private AnchorPresetEditor() {
    }

    @Override
    public Screen createEditScreen(CreateWorldScreen parent, WorldCreationContext context) {
        return new AnchorCustomizeScreen(parent, context);
    }
}
