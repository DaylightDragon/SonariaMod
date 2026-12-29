package org.daylight.sonariaworld.client.worldselection;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.daylight.sonariaworld.neoforge.worldgen.AnchorSonariaChunkGenerator;

/** "Customize" screen for the anchored circular world: lets the player choose the circle radius (default 1000). */
public final class AnchorCustomizeScreen extends Screen {
    private static final int CONTENT_WIDTH = 320;

    private final CreateWorldScreen parent;
    private final HeaderAndFooterLayout layout;
    private final int initialRadius;
    private RadiusSlider radiusSlider;

    public AnchorCustomizeScreen(CreateWorldScreen parent, WorldCreationContext context) {
        super(Component.translatable("sonariaworld.anchor_customize.title"));
        this.parent = parent;
        this.layout = new HeaderAndFooterLayout(this, 33, 44);
        ChunkGenerator overworld = context.selectedDimensions().overworld();
        this.initialRadius = overworld instanceof AnchorSonariaChunkGenerator anchor
            ? anchor.radius() : AnchorSonariaChunkGenerator.DEFAULT_RADIUS;
    }

    @Override
    protected void init() {
        this.layout.addTitleHeader(this.title, this.font);
        LinearLayout contents = LinearLayout.vertical().spacing(10);
        contents.defaultCellSetting().alignHorizontallyCenter();
        this.radiusSlider = new RadiusSlider(CONTENT_WIDTH, 20, this.initialRadius);
        contents.addChild(this.radiusSlider);
        contents.addChild(new StringWidget(
            Component.translatable("sonariaworld.anchor_customize.hint"), this.font));
        this.layout.addToContents(contents);

        LinearLayout footer = LinearLayout.horizontal().spacing(8);
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.applyAndClose())
            .width(150).build());
        footer.addChild(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose())
            .width(150).build());
        this.layout.addToFooter(footer);

        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
    }

    private void applyAndClose() {
        int newRadius = this.radiusSlider != null ? this.radiusSlider.radius() : this.initialRadius;
        this.parent.getUiState().updateDimensions((registryAccess, dimensions) -> {
            if (dimensions.overworld() instanceof AnchorSonariaChunkGenerator anchor) {
                return dimensions.replaceOverworldGenerator(registryAccess, anchor.withRadius(newRadius));
            }
            return dimensions;
        });
        this.onClose();
    }

    private static final class RadiusSlider extends AbstractSliderButton {
        private static final int STEP = 100;

        RadiusSlider(int width, int height, int initialRadius) {
            super(0, 0, width, height, Component.empty(), fractionFor(initialRadius));
            this.updateMessage();
        }

        int radius() {
            int raw = AnchorSonariaChunkGenerator.MIN_RADIUS
                + (int) Math.round(this.value * (AnchorSonariaChunkGenerator.MAX_RADIUS
                - AnchorSonariaChunkGenerator.MIN_RADIUS));
            int offset = raw - AnchorSonariaChunkGenerator.MIN_RADIUS;
            int snapped = AnchorSonariaChunkGenerator.MIN_RADIUS + Math.round(offset / (float) STEP) * STEP;
            return Math.max(AnchorSonariaChunkGenerator.MIN_RADIUS,
                Math.min(AnchorSonariaChunkGenerator.MAX_RADIUS, snapped));
        }

        private static double fractionFor(int radius) {
            int clamped = Math.max(AnchorSonariaChunkGenerator.MIN_RADIUS,
                Math.min(AnchorSonariaChunkGenerator.MAX_RADIUS, radius));
            return (clamped - AnchorSonariaChunkGenerator.MIN_RADIUS)
                / (double) (AnchorSonariaChunkGenerator.MAX_RADIUS - AnchorSonariaChunkGenerator.MIN_RADIUS);
        }

        @Override
        protected void updateMessage() {
            int radius = this.radius();
            this.setMessage(Component.translatable("sonariaworld.anchor_customize.value", radius, radius * 2));
        }

        @Override
        protected void applyValue() {
        }
    }
}
