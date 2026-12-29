package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Decoupled locked-physics tick gate: pauses BlockEntity ticks inside a frozen Cutaway target
 * when {@code TickMode == PAUSED}, and lets them execute normally during {@code +1t}, {@code +10t},
 * and {@code Live Tick} while Sable physics remain locked (Design Doc Section 7B).
 */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class BlockEntityTickGateMixin<T extends BlockEntity> {

    @Shadow
    @Final
    private T blockEntity;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void cutaway$gateFrozenBlockEntityTick(CallbackInfo ci) {
        if (this.blockEntity != null
            && this.blockEntity.getLevel() instanceof ServerLevel serverLevel
            && CutawayRoomManager.hasAnyActiveRoom(serverLevel)
            && CutawayRoomManager.get(serverLevel).shouldPauseBlockEntityTick(this.blockEntity.getBlockPos())) {
            ci.cancel();
        }
    }
}
