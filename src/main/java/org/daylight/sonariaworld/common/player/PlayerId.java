package org.daylight.sonariaworld.common.player;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Stable player identity key shared by server-side player services and future persistence.
 *
 * <p>Resolution is automatic from the server's online-mode setting:
 * <ul>
 *   <li>{@code online-mode=true}: canonical account UUID string ({@code player.getUUID()});</li>
 *   <li>{@code online-mode=false}: lowercased player name ({@code GameProfile.getName()}), because
 *       offline identities are name-based and Minecraft names are case-insensitive.</li>
 * </ul>
 * Server-side data must be keyed by this ID rather than by raw UUID or raw name. Calls without an
 * active server (client-only code) fall back to the account UUID; server-scoped data should receive
 * the canonical ID from the server.</p>
 */
public final class PlayerId {
    private final String value;

    private PlayerId(String value) {
        this.value = Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("PlayerId must not be blank");
        }
    }

    /** Resolves the stable ID for a player using the server's online-mode setting. */
    public static PlayerId of(Player player) {
        Objects.requireNonNull(player, "player");
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            if (server.usesAuthentication()) {
                return online(player.getUUID());
            }
            return offline(player.getGameProfile().name());
        }
        return online(player.getUUID());
    }

    /** Online-mode identity: canonical account UUID string. */
    public static PlayerId online(UUID uuid) {
        return new PlayerId(Objects.requireNonNull(uuid, "uuid").toString());
    }

    /** Offline-mode identity: lowercased player name (Minecraft names are case-insensitive). */
    public static PlayerId offline(String name) {
        Objects.requireNonNull(name, "name");
        String normalized = name.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Offline player name must not be blank");
        }
        return new PlayerId(normalized);
    }

    /** Restores an ID previously written to storage/network. */
    public static PlayerId fromValue(String value) {
        return new PlayerId(value);
    }

    public String value() {
        return value;
    }

    @Override
    public String toString() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof PlayerId id && value.equals(id.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }
}
