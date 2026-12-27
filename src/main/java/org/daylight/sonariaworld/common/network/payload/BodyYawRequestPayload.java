package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

public record BodyYawRequestPayload(float bodyYaw) implements CustomPacketPayload {
    public static final Type<BodyYawRequestPayload> TYPE = new Type<>(NetworkIds.id("body_yaw_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BodyYawRequestPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> buf.writeFloat(payload.bodyYaw()),
        buf -> new BodyYawRequestPayload(buf.readFloat())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
