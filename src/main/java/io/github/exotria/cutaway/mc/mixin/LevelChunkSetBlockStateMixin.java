package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Strictly gated Real -> Proxy sync hook. Untracked levels incur a single empty-map check.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkSetBlockStateMixin {

    @Shadow
    @Final
    Level level;

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void cutaway$onSetBlockState(
        BlockPos pos,
        BlockState state,
        boolean isMoving,
        CallbackInfoReturnable<BlockState> cir
    ) {
        if (cir.getReturnValue() != null && CutawayRoomManager.hasAnyActiveRoom(this.level)) {
            if (this.level instanceof ServerLevel serverLevel) {
                CutawayRoomManager.get(serverLevel).onRealBlockChanged(pos, state);
            }
        }
    }
}
