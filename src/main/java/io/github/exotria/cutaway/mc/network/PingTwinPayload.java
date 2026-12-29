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
 * Server-to-client tracer pulse connecting a real block to its exploded proxy twin
 * (Design Doc Section 5B — Ping Twin).
 */
public record PingTwinPayload(
    BlockPos realPos,
    BlockPos proxyPos,
    int color
) implements CustomPacketPayload {

    public static final Type<PingTwinPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(CutawayMod.MOD_ID, "ping_twin"));

    public static final StreamCodec<ByteBuf, PingTwinPayload> STREAM_CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC, PingTwinPayload::realPos,
        BlockPos.STREAM_CODEC, PingTwinPayload::proxyPos,
        ByteBufCodecs.INT, PingTwinPayload::color,
        PingTwinPayload::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
