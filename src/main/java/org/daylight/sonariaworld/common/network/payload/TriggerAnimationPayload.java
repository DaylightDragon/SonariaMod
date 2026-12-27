package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

public record TriggerAnimationPayload(int entityId, String animation) implements CustomPacketPayload {
    public static final Type<TriggerAnimationPayload> TYPE = new Type<>(NetworkIds.id("trigger_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TriggerAnimationPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeVarInt(payload.entityId());
            buf.writeUtf(payload.animation());
        },
        buf -> new TriggerAnimationPayload(buf.readVarInt(), buf.readUtf())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
