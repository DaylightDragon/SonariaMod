package org.daylight.sonariaworld.client;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.daylight.sonariaworld.client.menu.AbstractSonariaMenuScreen;
import org.daylight.sonariaworld.client.menu.MainMenuScreen;
import org.daylight.sonariaworld.client.menu.SetupPlaceholderScreen;
import org.daylight.sonariaworld.common.network.payload.OpenMenuRequestPayload;
import org.daylight.sonariaworld.common.network.payload.SessionActionPayload;
import org.daylight.sonariaworld.common.network.payload.SessionFlowPayload;
import org.daylight.sonariaworld.common.player.SessionPhase;

/**
 * Client-side orchestration for the front-end flow. The screens themselves own layout/style and
 * interactions; the server only supplies the session phase, slot summary and validation results.
 */
public final class ClientSessionFlowManager {
    private static final long MESSAGE_VISIBLE_MS = 5500L;
    private static final long PENDING_TIMEOUT_MS = 6000L;

    private static volatile SessionPhase phase;
    private static volatile boolean setupRequired;
    private static volatile SessionFlowPayload.SlotView slot = SessionFlowPayload.SlotView.empty();
    private static volatile String message = "";
    private static volatile long messageUntilMs;
    private static volatile boolean pending;
    private static volatile SessionActionPayload.Action pendingAction;
    private static volatile long pendingSinceMs;

    private ClientSessionFlowManager() {
    }

    public static void onFlowPayload(SessionFlowPayload payload) {
        SessionPhase previousPhase = phase;
        phase = payload.phase();
        setupRequired = payload.setupRequired();
        slot = payload.slot();
        message = payload.message() == null ? "" : payload.message();
        messageUntilMs = message.isBlank() ? 0L : System.currentTimeMillis() + MESSAGE_VISIBLE_MS;
        pending = false;
        pendingAction = null;
        pendingSinceMs = 0L;

        Minecraft mc = Minecraft.getInstance();
        if (phase == SessionPhase.PLAYING) {
            if (previousPhase == SessionPhase.SETUP || previousPhase == SessionPhase.MAIN_MENU) {
                // Spawning from the lobby should always put the camera into third-person back view.
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            if (mc.gui.screen() instanceof AbstractSonariaMenuScreen) {
                mc.gui.setScreen(null);
            }
        }
    }

    public static void onLoggingOut() {
        phase = null;
        setupRequired = false;
        slot = SessionFlowPayload.SlotView.empty();
        message = "";
        messageUntilMs = 0L;
        pending = false;
        pendingAction = null;
        pendingSinceMs = 0L;
    }

    public static void tick(Minecraft mc) {
        if (pending && System.currentTimeMillis() - pendingSinceMs > PENDING_TIMEOUT_MS) {
            pending = false;
            pendingAction = null;
        }
        if (mc.level == null || mc.player == null) {
            phase = null;
            setupRequired = false;
            slot = SessionFlowPayload.SlotView.empty();
            message = "";
            messageUntilMs = 0L;
            pending = false;
            pendingAction = null;
            return;
        }
        SessionPhase currentPhase = phase;
        if (currentPhase == null || currentPhase == SessionPhase.PLAYING || currentPhase == SessionPhase.MENU) {
            if (mc.gui.screen() instanceof AbstractSonariaMenuScreen) {
                mc.gui.setScreen(null);
            }
            return;
        }

        // Keep world/music audio out of the front-end flow. The server already stages the player
        // far above the world, so this is a second safety layer against leaked ambience/music.
        if (mc.getMusicManager() != null) {
            mc.getMusicManager().stopPlaying();
        }
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().stop();
        }

        if (mc.gui.overlay() != null) {
            return;
        }
        Screen current = mc.gui.screen();
        boolean wantSetup = currentPhase == SessionPhase.SETUP;
        if (current == null) {
            mc.gui.setScreen(wantSetup ? new SetupPlaceholderScreen() : new MainMenuScreen());
        } else if (current instanceof SetupPlaceholderScreen && !wantSetup) {
            mc.gui.setScreen(new MainMenuScreen());
        } else if (current instanceof MainMenuScreen && wantSetup) {
            mc.gui.setScreen(new SetupPlaceholderScreen());
        }
    }

    public static void sendAction(SessionActionPayload.Action action) {
        SessionPhase currentPhase = phase;
        if (pending || currentPhase == null || action == null) {
            return;
        }
        if (action == SessionActionPayload.Action.COMPLETE_SETUP) {
            if (currentPhase != SessionPhase.SETUP) {
                return;
            }
        } else if (currentPhase != SessionPhase.MAIN_MENU) {
            return;
        }
        pending = true;
        pendingAction = action;
        pendingSinceMs = System.currentTimeMillis();
        ClientPacketDistributor.sendToServer(new SessionActionPayload(action));
    }

    public static void requestOpenMenu() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getConnection() == null) {
            return;
        }
        if (isFrontendActive()) {
            return;
        }
        ClientPacketDistributor.sendToServer(OpenMenuRequestPayload.INSTANCE);
    }

    public static void disconnect() {
        Minecraft mc = Minecraft.getInstance();
        mc.disconnectFromWorld(Component.translatable("menu.disconnect"));
    }

    public static boolean isFrontendActive() {
        SessionPhase current = phase;
        return current == SessionPhase.SETUP || current == SessionPhase.MAIN_MENU;
    }

    public static SessionPhase phase() {
        return phase;
    }

    public static boolean setupRequired() {
        return setupRequired;
    }

    public static SessionFlowPayload.SlotView slot() {
        return slot;
    }

    public static boolean isPending() {
        return pending;
    }

    public static SessionActionPayload.Action pendingAction() {
        return pendingAction;
    }

    public static String currentMessage() {
        if (message == null || message.isBlank() || System.currentTimeMillis() > messageUntilMs) {
            return "";
        }
        return message;
    }
}
