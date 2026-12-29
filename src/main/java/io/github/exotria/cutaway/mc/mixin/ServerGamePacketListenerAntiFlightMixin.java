package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Resets {@code aboveGroundTickCount} while a Survival player stands on their personal virtual
 * {@code Drafting Floor} so multiplayer servers never rubber-band or kick them for flying
 * (Design Doc Section 7B).
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerAntiFlightMixin {

    @Shadow
    public ServerPlayer player;

    @Shadow
    private int aboveGroundTickCount;

    @Inject(method = "tick", at = @At("HEAD"))
    private void cutaway$resetFlightKickCounterOnVirtualFloor(CallbackInfo ci) {
        if (this.player != null && CutawayRoomManager.isPlayerOnVirtualFloor(this.player)) {
            this.aboveGroundTickCount = 0;
        }
    }
}
