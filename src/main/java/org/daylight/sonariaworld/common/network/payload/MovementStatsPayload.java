package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

/**
 * Server-authoritative creature movement stats sent to the owning client for movement controllers.
 * When active is false the entity uses its unchanged vanilla movement speed.
 */
public record MovementStatsPayload(
    int entityId,
    boolean active,
    float walkSpeed,
    float runSpeed,
    float turnSpeedDegreesPerTick
) implements CustomPacketPayload {
    public static final Type<MovementStatsPayload> TYPE = new Type<>(NetworkIds.id("movement_stats"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MovementStatsPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeVarInt(payload.entityId());
            buf.writeBoolean(payload.active());
            buf.writeFloat(payload.walkSpeed());
            buf.writeFloat(payload.runSpeed());
            buf.writeFloat(payload.turnSpeedDegreesPerTick());
        },
        buf -> new MovementStatsPayload(
            buf.readVarInt(),
            buf.readBoolean(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat()
        )
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
