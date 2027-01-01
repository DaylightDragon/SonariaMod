package org.daylight.sonariaworld.common.creature.instance;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.daylight.sonariaworld.SonariaWorldCommon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Tiny world-level flag: has the first-launch setup placeholder been completed for this world? */
public final class WorldSetupState {
    public static final int CURRENT_SETUP_VERSION = 1;
    private static final String FILE_NAME = "setup.json";

    private WorldSetupState() {
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT)
            .resolve(SonariaWorldCommon.MOD_ID)
            .resolve(FILE_NAME);
    }

    public static boolean isComplete(MinecraftServer server) {
        Path path = file(server);
        if (!Files.exists(path)) {
            return false;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has("setupVersion") && root.get("setupVersion").getAsInt() >= CURRENT_SETUP_VERSION;
        } catch (RuntimeException | IOException e) {
            SonariaWorldCommon.LOGGER.warn("Invalid world setup state at {}; treating as not configured", path, e);
            return false;
        }
    }

    public static void markComplete(MinecraftServer server) throws IOException {
        Path path = file(server);
        Files.createDirectories(path.getParent());
        JsonObject root = new JsonObject();
        root.addProperty("setupVersion", CURRENT_SETUP_VERSION);
        String json = root.toString();
        Path temp = Files.createTempFile(path.getParent(), FILE_NAME, ".tmp");
        try {
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
