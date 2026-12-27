package org.daylight.sonariaworld.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.daylight.sonariaworld.client.ClientMovementState;

/**
 * Bottom-right creature orientation widget: a simple top-down body silhouette whose front
 * points toward the camera forward direction when aligned, and rotates by the creature's actual
 * body yaw relative to the camera. Useful in first person where the body is not visible.
 */
public final class BodyOrientationHudComponent implements HudComponent {
    private static final int WIDTH = 80;
    private static final int HEIGHT = 88;

    private static final int PANEL_BG = 0x8C0B141C;
    private static final int PANEL_BORDER = 0xC03A6A82;
    private static final int CAMERA_MARK = 0xB8D8E4EA;

    private static final int BODY_BORDER = 0xFF12202B;
    private static final int BODY_FILL = 0xFF6FB6D6;
    private static final int LIMB_FILL = 0xFF5E9DBB;
    private static final int TAIL_FILL = 0xFF4A89A8;
    private static final int HEAD_FILL = 0xFFE8FAFF;
    private static final int FRONT_TIP = 0xFFFFE07A;
    private static final int EYE = 0xFF162A36;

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

        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PANEL_BG);
        graphics.outline(x, y, WIDTH, HEIGHT, PANEL_BORDER);

        // Fixed marker at the top = current camera forward direction.
        drawCameraMarker(graphics, x + WIDTH / 2, y + 5);

        float partialTick = graphics.deltaTracker().getGameTimeDeltaPartialTick(false);
        float cameraYaw = player.getViewYRot(partialTick);
        float bodyYaw = ClientMovementState.interpolatedBodyYaw(partialTick);
        float relativeDegrees = Mth.wrapDegrees(bodyYaw - cameraYaw);

        graphics.pose().pushMatrix();
        graphics.pose().translate(x + WIDTH / 2.0f, y + 48.0f);
        // Screen coordinates: +relative yaw means turning right/clockwise, which rotates up -> right.
        graphics.pose().rotate((float) Math.toRadians(relativeDegrees));
        drawCreature(graphics);
        graphics.pose().popMatrix();
    }

    private static void drawCameraMarker(GuiGraphicsExtractor graphics, int centerX, int top) {
        graphics.fill(centerX - 1, top, centerX + 1, top + 1, CAMERA_MARK);
        graphics.fill(centerX - 2, top + 1, centerX + 2, top + 2, CAMERA_MARK);
        graphics.fill(centerX - 3, top + 2, centerX + 3, top + 3, CAMERA_MARK);
        graphics.fill(centerX - 4, top + 3, centerX + 4, top + 4, CAMERA_MARK);
        graphics.fill(centerX - 1, top + 4, centerX + 1, top + 8, CAMERA_MARK);
    }

    private static void drawCreature(GuiGraphicsExtractor graphics) {
        // Forward = -Y (up), back = +Y (down). Simple rectangular parts, no stepped/pyramid shapes.

        // Tail: straight thin rectangle behind the body.
        part(graphics, -2, 16, 2, 38, TAIL_FILL);

        // Limbs: clean rotated rectangles rooted at the body sides.
        rotatedPart(graphics, -9, -7, 42.0f, -3, 0, 3, 17, LIMB_FILL);
        rotatedPart(graphics, 9, -7, -42.0f, -3, 0, 3, 17, LIMB_FILL);
        rotatedPart(graphics, -9, 8, 55.0f, -3, 0, 3, 18, LIMB_FILL);
        rotatedPart(graphics, 9, 8, -55.0f, -3, 0, 3, 18, LIMB_FILL);

        // Body and neck/head.
        part(graphics, -10, -14, 10, 16, BODY_FILL);
        part(graphics, -5, -31, 5, -14, HEAD_FILL);

        // Bright front cap + eyes make the forward direction unambiguous.
        graphics.fill(-5, -31, 5, -29, FRONT_TIP);
        graphics.fill(-3, -25, -1, -23, EYE);
        graphics.fill(1, -25, 3, -23, EYE);
    }

    private static void part(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, BODY_BORDER);
        graphics.fill(x0, y0, x1, y1, color);
    }

    private static void rotatedPart(GuiGraphicsExtractor graphics,
                                    float pivotX, float pivotY, float angleDegrees,
                                    int x0, int y0, int x1, int y1, int color) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(pivotX, pivotY);
        graphics.pose().rotate((float) Math.toRadians(angleDegrees));
        part(graphics, x0, y0, x1, y1, color);
        graphics.pose().popMatrix();
    }
}
