package io.github.exotria.cutaway.mc.network;

import io.github.exotria.cutaway.mc.CutawayMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * Compact server-to-client payload triggering the brief sliding wireframe seam pulse + brass
 * ratchet audio feedback after an instant batched seam shift (Design Doc Section 3C).
 */
public record SeamPulsePayload(
    BlockPos originPos,
    int axisOrdinal,
    int cutIndex,
    boolean widened
) implements CustomPacketPayload {

    public static final Type<SeamPulsePayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "seam_pulse"));

    public static final StreamCodec<ByteBuf, SeamPulsePayload> STREAM_CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC, SeamPulsePayload::originPos,
        ByteBufCodecs.VAR_INT, SeamPulsePayload::axisOrdinal,
        ByteBufCodecs.VAR_INT, SeamPulsePayload::cutIndex,
        ByteBufCodecs.BOOL, SeamPulsePayload::widened,
        SeamPulsePayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
