package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Evaluates container menu reach against the player's forwarded proxy block position when a GUI
 * was opened through {@code cutaway:proxy_block} (Design Doc Section 5A / M2).
 */
@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuStillValidMixin {

    @Inject(method = "stillValid(Lnet/minecraft/world/inventory/ContainerLevelAccess;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/Block;)Z", at = @At("HEAD"), cancellable = true)
    private static void cutaway$stillValidThroughProxy(
        ContainerLevelAccess access,
        Player player,
        Block targetBlock,
        CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!CutawayRoomManager.hasAnyActiveRoom(serverLevel)) {
            return;
        }
        CutawayRoomManager.ForwardedTarget target =
            CutawayRoomManager.get(serverLevel).getForwardedTarget(player.getUUID());
        if (target == null) {
            return;
        }
        Boolean valid = access.evaluate((lvl, realPos) -> {
            if (!realPos.equals(target.realPos())) {
                return null;
            }
            if (!lvl.getBlockState(realPos).is(targetBlock)) {
                return false;
            }
            BlockPos proxyPos = target.proxyWorldPos();
            return player.distanceToSqr(proxyPos.getX() + 0.5, proxyPos.getY() + 0.5, proxyPos.getZ() + 0.5) <= 64.0;
        }, null);
        if (valid != null) {
            cir.setReturnValue(valid);
        }
    }
}
