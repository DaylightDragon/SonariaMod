package org.daylight.sonariaworld.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.daylight.sonariaworld.client.ClientMovementState;

/**
 * Bottom-right creature orientation widget: a minimal top-down body silhouette whose front
 * points toward the camera forward direction when aligned, and rotates by the creature's actual
 * body yaw relative to the camera. Useful in first person where the body is not visible.
 */
public final class BodyOrientationHudComponent implements HudComponent {
    private static final int WIDTH = 80;
    private static final int HEIGHT = 88;
    private static final int CORNER_LENGTH = 8;
    private static final int CORNER_THICKNESS = 2;

    // Neutral translucent backing; the icon itself uses only these two blue colors.
    private static final int PANEL_BG = 0x80000000;
    private static final int ICON_FILL = 0xFF6FB6D6;
    private static final int ICON_OUTLINE = 0xFF12202B;

    @Override
    public HudAnchor anchor() {
        return HudAnchor.BOTTOM_RIGHT;
    }

    @Override
    public int width() {
        return WIDTH;
    }

    @Override
    public int height() {
        return HEIGHT;
    }

    @Override
    public boolean visible() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        return player != null && ClientMorphService.get(player).morphed();
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, int x, int y) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }

        drawPanel(graphics, x, y);

        // Fixed marker at the top = current camera forward direction.
        drawCameraMarker(graphics, x + WIDTH / 2, y + 5);

        float partialTick = graphics.deltaTracker().getGameTimeDeltaPartialTick(false);
        float cameraYaw = player.getViewYRot(partialTick);
        float bodyYaw = ClientMovementState.interpolatedBodyYaw(partialTick);
        float relativeDegrees = Mth.wrapDegrees(bodyYaw - cameraYaw);

        graphics.pose().pushMatrix();
        graphics.pose().translate(x + WIDTH / 2.0f, y + 53.0f);
        // Screen coordinates: +relative yaw means turning right/clockwise, which rotates up -> right.
        graphics.pose().rotate((float) Math.toRadians(relativeDegrees));
        drawCreature(graphics);
        graphics.pose().popMatrix();
    }

    private static void drawPanel(GuiGraphicsExtractor graphics, int x, int y) {
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PANEL_BG);

        int x1 = x + WIDTH;
        int y1 = y + HEIGHT;
        int l = CORNER_LENGTH;
        int t = CORNER_THICKNESS;
        // Top-left corner.
        graphics.fill(x, y, x + l, y + t, ICON_OUTLINE);
        graphics.fill(x, y, x + t, y + l, ICON_OUTLINE);
        // Top-right corner.
        graphics.fill(x1 - l, y, x1, y + t, ICON_OUTLINE);
        graphics.fill(x1 - t, y, x1, y + l, ICON_OUTLINE);
        // Bottom-left corner.
        graphics.fill(x, y1 - t, x + l, y1, ICON_OUTLINE);
        graphics.fill(x, y1 - l, x + t, y1, ICON_OUTLINE);
        // Bottom-right corner.
        graphics.fill(x1 - l, y1 - t, x1, y1, ICON_OUTLINE);
        graphics.fill(x1 - t, y1 - l, x1, y1, ICON_OUTLINE);
    }

    private static void drawCameraMarker(GuiGraphicsExtractor graphics, int centerX, int top) {
        graphics.fill(centerX - 1, top, centerX + 1, top + 1, ICON_FILL);
        graphics.fill(centerX - 2, top + 1, centerX + 2, top + 2, ICON_FILL);
        graphics.fill(centerX - 3, top + 2, centerX + 3, top + 3, ICON_FILL);
        graphics.fill(centerX - 4, top + 3, centerX + 4, top + 4, ICON_FILL);
        graphics.fill(centerX - 1, top + 4, centerX + 1, top + 8, ICON_FILL);
    }

    private static void drawCreature(GuiGraphicsExtractor graphics) {
        // Forward = -Y (up), back = +Y (down). Clean rectangular parts, two colors only.

        // Four limbs, all at the same 45 degree angle relative to the body axis.
        rotatedPart(graphics, -9, -9, 45.0f, -3, 0, 3, 16);
        rotatedPart(graphics, 9, -9, -45.0f, -3, 0, 3, 16);
        rotatedPart(graphics, -9, 3, 45.0f, -3, 0, 3, 16);
        rotatedPart(graphics, 9, 3, -45.0f, -3, 0, 3, 16);

        // Body and narrower neck/head; front is the head end, back is the flat body end.
        part(graphics, -10, -16, 10, 12);
        part(graphics, -5, -31, 5, -16);
    }

    private static void part(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1) {
        graphics.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, ICON_OUTLINE);
        graphics.fill(x0, y0, x1, y1, ICON_FILL);
    }

    private static void rotatedPart(GuiGraphicsExtractor graphics,
                                    float pivotX, float pivotY, float angleDegrees,
                                    int x0, int y0, int x1, int y1) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(pivotX, pivotY);
        graphics.pose().rotate((float) Math.toRadians(angleDegrees));
        part(graphics, x0, y0, x1, y1);
        graphics.pose().popMatrix();
    }
}
