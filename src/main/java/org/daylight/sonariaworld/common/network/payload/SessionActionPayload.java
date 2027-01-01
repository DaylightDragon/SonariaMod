package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

/** Client-to-server front-end actions; the server validates every transition. */
public record SessionActionPayload(Action action) implements CustomPacketPayload {
    public enum Action {
        COMPLETE_SETUP,
        CREATE_CREATURE,
        DELETE_CREATURE,
        START
    }

    public static final Type<SessionActionPayload> TYPE = new Type<>(NetworkIds.id("session_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SessionActionPayload> STREAM_CODEC = StreamCodec.of(
        (buf, payload) -> buf.writeEnum(payload.action()),
        buf -> new SessionActionPayload(buf.readEnum(Action.class))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
