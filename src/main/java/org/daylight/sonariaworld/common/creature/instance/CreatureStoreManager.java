package org.daylight.sonariaworld.common.creature.instance;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.daylight.sonariaworld.SonariaWorldCommon;
import org.daylight.sonariaworld.common.sync.FileSyncStorage;
import org.daylight.sonariaworld.common.sync.SyncEngine;

import java.io.IOException;
import java.nio.file.Path;

/** Owns the server/world-scoped creature store and closes it with the server lifecycle. */
public final class CreatureStoreManager {
    private static CreatureInstanceStore store;
    private static MinecraftServer boundServer;

    private CreatureStoreManager() {
    }

    public static synchronized CreatureInstanceStore get(MinecraftServer server) throws IOException {
        if (store != null && boundServer == server) {
            return store;
        }
        close();
        Path root = server.getWorldPath(LevelResource.ROOT)
            .resolve(SonariaWorldCommon.MOD_ID)
            .resolve("sync");
        FileSyncStorage storage = new FileSyncStorage(root);
        SyncEngine engine;
        try {
            engine = SyncEngine.builder(storage)
                .validator(new CreatureRecordValidator())
                .build();
        } catch (IOException | RuntimeException e) {
            try {
                storage.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
        store = new CreatureInstanceStore(engine);
        boundServer = server;
        SonariaWorldCommon.LOGGER.info("Opened creature store at {} (replica {})", root, engine.replicaId());
        return store;
    }

    public static synchronized void close() {
        if (store != null) {
            try {
                store.close();
            } catch (IOException e) {
                SonariaWorldCommon.LOGGER.warn("Failed to close creature store cleanly", e);
            }
            store = null;
        }
        boundServer = null;
    }
}
