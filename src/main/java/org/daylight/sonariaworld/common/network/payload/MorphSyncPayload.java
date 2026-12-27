package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

public record MorphSyncPayload(int entityId, String species, int variant, boolean morphed) implements CustomPacketPayload {
    public static final Type<MorphSyncPayload> TYPE = new Type<>(NetworkIds.id("morph_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MorphSyncPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> {
            buf.writeVarInt(payload.entityId());
            buf.writeUtf(payload.species() == null ? "" : payload.species());
            buf.writeVarInt(payload.variant());
            buf.writeBoolean(payload.morphed());
        },
        buf -> new MorphSyncPayload(buf.readVarInt(), buf.readUtf(), buf.readVarInt(), buf.readBoolean())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
