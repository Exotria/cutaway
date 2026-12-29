package io.github.exotria.cutaway.mc.mixin;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Grants a configurable scoped survival reach multiplier when interacting with
 * {@code cutaway:proxy_block}, and validates forwarded container GUIs (Shulker Boxes, Chests,
 * Furnaces, etc.) against the player's world-space proxy position instead of the distant real plot.
 */
@Mixin(Player.class)
public abstract class PlayerProxyReachMixin {

    @Shadow
    public abstract double blockInteractionRange();

    @Inject(method = "canInteractWithBlock", at = @At("HEAD"), cancellable = true)
    private void cutaway$scopedProxyReach(BlockPos pos, double distance, CallbackInfoReturnable<Boolean> cir) {
        Player self = (Player) (Object) this;

        // 1. Keep Container.stillValidBlockEntity (Shulker Boxes, Chests, Barrels, Furnaces, etc.) valid via proxy world position
        if (self.level() instanceof ServerLevel serverLevel && CutawayRoomManager.hasAnyActiveRoom(serverLevel)) {
            CutawayRoomManager.ForwardedTarget target =
                CutawayRoomManager.get(serverLevel).getForwardedTarget(self.getUUID());
            if (target != null && target.realPos().equals(pos)) {
                BlockPos proxyWorld = target.proxyWorldPos();
                double range = this.blockInteractionRange() * 1.85 + distance + 4.0;
                boolean valid = self.getEyePosition().distanceToSqr(
                    proxyWorld.getX() + 0.5, proxyWorld.getY() + 0.5, proxyWorld.getZ() + 0.5
                ) <= range * range;
                cir.setReturnValue(valid);
                return;
            }
        }

        // 2. Scoped survival reach multiplier for cutaway:proxy_block (converting Sable plot pos -> world pos)
        if (self.level().isLoaded(pos) && self.level().getBlockState(pos).is(CutawayRegistries.PROXY_BLOCK.get())) {
            double multiplier = CutawayConfig.SERVER_SPEC.isLoaded()
                ? CutawayConfig.SERVER.proxyReachMultiplier.get()
                : 1.85;
            double boostedRange = this.blockInteractionRange() * multiplier + distance;
            Vec3 eye = self.getEyePosition();
            SubLevelAccess sub = Sable.HELPER.getContaining(self.level(), pos);
            if (sub != null) {
                Vector3d worldCenter = sub.logicalPose().transformPosition(
                    new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
                    new Vector3d()
                );
                boolean inRange = eye.distanceToSqr(worldCenter.x, worldCenter.y, worldCenter.z) < (boostedRange + 0.87) * (boostedRange + 0.87);
                cir.setReturnValue(inRange);
            } else {
                boolean inRange = new AABB(pos).distanceToSqr(eye) < boostedRange * boostedRange;
                cir.setReturnValue(inRange);
            }
        }
    }
}
