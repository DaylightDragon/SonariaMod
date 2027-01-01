package org.daylight.sonariaworld.common.network.payload;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.daylight.sonariaworld.common.network.NetworkIds;

/** Requests a transition from active gameplay back into the client-owned main menu. */
public record OpenMenuRequestPayload() implements CustomPacketPayload {
    public static final OpenMenuRequestPayload INSTANCE = new OpenMenuRequestPayload();
    public static final Type<OpenMenuRequestPayload> TYPE = new Type<>(NetworkIds.id("open_menu_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenMenuRequestPayload> STREAM_CODEC =
        StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
