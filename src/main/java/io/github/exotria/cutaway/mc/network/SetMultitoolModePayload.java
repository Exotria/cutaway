package io.github.exotria.cutaway.mc.network;

import io.github.exotria.cutaway.mc.CutawayMod;
import io.github.exotria.cutaway.mc.item.MultitoolMode;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * Client-to-server payload switching the held Drafting Multitool's active mode from the radial wheel
 * or Alt+Scroll.
 */
public record SetMultitoolModePayload(MultitoolMode mode) implements CustomPacketPayload {

    public static final Type<SetMultitoolModePayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "set_multitool_mode"));

    public static final StreamCodec<ByteBuf, SetMultitoolModePayload> STREAM_CODEC = StreamCodec.composite(
        MultitoolMode.STREAM_CODEC, SetMultitoolModePayload::mode,
        SetMultitoolModePayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
