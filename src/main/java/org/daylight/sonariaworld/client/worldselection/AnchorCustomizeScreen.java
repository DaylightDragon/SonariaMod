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

/** "Customize" screen for the anchored circular world: choose circle diameter (default 800, minimum 400). */
public final class AnchorCustomizeScreen extends Screen {
    private static final int CONTENT_WIDTH = 320;
    private static final int MIN_DIAMETER = AnchorSonariaChunkGenerator.MIN_RADIUS * 2;
    private static final int MAX_DIAMETER = AnchorSonariaChunkGenerator.MAX_RADIUS * 2;
    private static final int DEFAULT_DIAMETER = AnchorSonariaChunkGenerator.DEFAULT_RADIUS * 2;
    private static final int STEP = 50;

    private final CreateWorldScreen parent;
    private final HeaderAndFooterLayout layout;
    private final int initialDiameter;
    private DiameterSlider diameterSlider;

    public AnchorCustomizeScreen(CreateWorldScreen parent, WorldCreationContext context) {
        super(Component.translatable("sonariaworld.anchor_customize.title"));
        this.parent = parent;
        this.layout = new HeaderAndFooterLayout(this, 33, 44);
        ChunkGenerator overworld = context.selectedDimensions().overworld();
        this.initialDiameter = overworld instanceof AnchorSonariaChunkGenerator anchor
            ? anchor.radius() * 2 : DEFAULT_DIAMETER;
    }

    @Override
    protected void init() {
        this.layout.addTitleHeader(this.title, this.font);
        LinearLayout contents = LinearLayout.vertical().spacing(10);
        contents.defaultCellSetting().alignHorizontallyCenter();
        this.diameterSlider = new DiameterSlider(CONTENT_WIDTH, 20, this.initialDiameter);
        contents.addChild(this.diameterSlider);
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
        int diameter = this.diameterSlider != null ? this.diameterSlider.diameter() : this.initialDiameter;
        int newRadius = Math.max(AnchorSonariaChunkGenerator.MIN_RADIUS,
            Math.min(AnchorSonariaChunkGenerator.MAX_RADIUS, diameter / 2));
        this.parent.getUiState().updateDimensions((registryAccess, dimensions) -> {
            if (dimensions.overworld() instanceof AnchorSonariaChunkGenerator anchor) {
                return dimensions.replaceOverworldGenerator(registryAccess, anchor.withRadius(newRadius));
            }
            return dimensions;
        });
        this.onClose();
    }

    private static final class DiameterSlider extends AbstractSliderButton {
        DiameterSlider(int width, int height, int initialDiameter) {
            super(0, 0, width, height, Component.empty(), fractionFor(initialDiameter));
            this.updateMessage();
        }

        int diameter() {
            double t = this.value * this.value;
            int raw = MIN_DIAMETER + (int) Math.round((MAX_DIAMETER - MIN_DIAMETER) * t);
            int snapped = MIN_DIAMETER + Math.round((raw - MIN_DIAMETER) / (float) STEP) * STEP;
            return Math.max(MIN_DIAMETER, Math.min(MAX_DIAMETER, snapped));
        }

        private static double fractionFor(int diameter) {
            int clamped = Math.max(MIN_DIAMETER, Math.min(MAX_DIAMETER, diameter));
            double t = (clamped - MIN_DIAMETER) / (double) (MAX_DIAMETER - MIN_DIAMETER);
            return Math.sqrt(t);
        }

        @Override
        protected void updateMessage() {
            int diameter = this.diameter();
            this.setMessage(Component.translatable("sonariaworld.anchor_customize.value", diameter, diameter / 2));
        }

        @Override
        protected void applyValue() {
        }
    }
}
