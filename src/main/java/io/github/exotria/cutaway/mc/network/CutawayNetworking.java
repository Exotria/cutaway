package io.github.exotria.cutaway.mc.network;

import io.github.exotria.cutaway.mc.CutawayMod;
import io.github.exotria.cutaway.mc.client.ClientOverlayState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers Cutaway's compact custom network payloads for NeoForge 1.21.1.
 */
public final class CutawayNetworking {

    private CutawayNetworking() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(CutawayMod.MOD_ID).versioned("1");
        registrar.playToClient(
            SeamPulsePayload.TYPE,
            SeamPulsePayload.STREAM_CODEC,
            (payload, context) -> context.enqueueWork(() -> ClientOverlayState.triggerSeamPulse(payload))
        );
    }

    public static void sendToTracking(ServerLevel level, BlockPos pos, SeamPulsePayload payload) {
        PacketDistributor.sendToPlayersTrackingChunk(level, new ChunkPos(pos), payload);
    }
}
