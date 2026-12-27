package org.daylight.sonariaworld.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.daylight.sonariaworld.client.ClientMorphService;
import org.daylight.sonariaworld.client.ClientMovementState;

/**
 * Bottom-right creature orientation widget: a generic top-down creature body whose front points
 * toward the camera forward direction when aligned, and visibly rotates toward the creature's
 * actual body yaw relative to the camera. Useful in first person where the body is not visible.
 */
public final class BodyOrientationHudComponent implements HudComponent {
    private static final int WIDTH = 80;
    private static final int HEIGHT = 88;

    private static final int PANEL_BG = 0x8C0B141C;
    private static final int PANEL_BORDER = 0xC03A6A82;
    private static final int CAMERA_MARK = 0xB8D8E4EA;

    private static final int BODY_BORDER = 0xFF12202B;
    private static final int BODY_FILL = 0xFF6FB6D6;
    private static final int BODY_LIGHT = 0xFFB8E4F5;
    private static final int BODY_DARK = 0xFF4A89A8;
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
        graphics.pose().translate(x + WIDTH / 2.0f, y + 51.0f);
        // Screen coordinates: +relative yaw means turning right/clockwise, which rotates up -> right.
        graphics.pose().rotate((float) Math.toRadians(relativeDegrees));
        drawCreature(graphics);
        graphics.pose().popMatrix();
    }

    private static void drawCameraMarker(GuiGraphicsExtractor graphics, int centerX, int top) {
        // Small fixed arrow pointing up (camera/view direction).
        graphics.fill(centerX - 1, top, centerX + 1, top + 1, CAMERA_MARK);
        graphics.fill(centerX - 2, top + 1, centerX + 2, top + 2, CAMERA_MARK);
        graphics.fill(centerX - 3, top + 2, centerX + 3, top + 3, CAMERA_MARK);
        graphics.fill(centerX - 4, top + 3, centerX + 4, top + 4, CAMERA_MARK);
        graphics.fill(centerX - 1, top + 4, centerX + 1, top + 8, CAMERA_MARK);
    }

    private static void drawCreature(GuiGraphicsExtractor graphics) {
        // Shape is authored with forward = -Y (up) and back/tail = +Y (down).
        // Tail (rear), tapering toward the back.
        part(graphics, -2, 23, 2, 31, BODY_DARK);
        part(graphics, -4, 16, 4, 25, BODY_DARK);
        part(graphics, -6, 10, 6, 18, BODY_FILL);

        // Side fins / legs.
        part(graphics, -17, -7, -8, -1, BODY_DARK);
        part(graphics, 8, -7, 17, -1, BODY_DARK);
        part(graphics, -15, 4, -8, 10, BODY_DARK);
        part(graphics, 8, 4, 15, 10, BODY_DARK);

        // Torso + lighter spine.
        part(graphics, -9, -10, 9, 12, BODY_FILL);
        graphics.fill(-3, -8, 3, 10, BODY_LIGHT);

        // Neck and head.
        part(graphics, -5, -18, 5, -9, BODY_FILL);
        part(graphics, -7, -25, 7, -17, HEAD_FILL);
        graphics.fill(-4, -23, -2, -21, EYE);
        graphics.fill(2, -23, 4, -21, EYE);

        // Pointed snout/head front (-Y) with a bright tip so "front" is unambiguous.
        int tipY = -35;
        int baseY = -25;
        int rows = baseY - tipY;
        for (int i = 0; i < rows; i++) {
            int half = (i * 7) / (rows - 1);
            int rowY = tipY + i;
            graphics.fill(-half - 1, rowY, half + 2, rowY + 1, BODY_BORDER);
        }
        for (int i = 0; i < rows; i++) {
            int half = (i * 7) / (rows - 1);
            int rowY = tipY + i;
            int color = i < 4 ? FRONT_TIP : HEAD_FILL;
            graphics.fill(-half, rowY, half + 1, rowY + 1, color);
        }
    }

    private static void part(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, BODY_BORDER);
        graphics.fill(x0, y0, x1, y1, color);
    }
}
