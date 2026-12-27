package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

public record BodyYawSyncPayload(int entityId, float bodyYaw) implements CustomPacketPayload {
    public static final Type<BodyYawSyncPayload> TYPE = new Type<>(NetworkIds.id("body_yaw_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BodyYawSyncPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeVarInt(payload.entityId());
            buf.writeFloat(payload.bodyYaw());
        },
        buf -> new BodyYawSyncPayload(buf.readVarInt(), buf.readFloat())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
