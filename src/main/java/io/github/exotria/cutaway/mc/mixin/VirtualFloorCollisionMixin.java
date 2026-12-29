package io.github.exotria.cutaway.mc.mixin;

import io.github.exotria.cutaway.core.math.DraftingFloorMath;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.mc.client.ClientOverlayState;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Injects each player's personal virtual {@code Drafting Floor} VoxelShape into
 * {@link CollisionGetter#getBlockCollisions} identically on client and server so Survival players
 * can walk across exploded air gaps at their chosen Y-level without dropping teammates
 * (Design Doc Section 7B).
 */
@Mixin(CollisionGetter.class)
public interface VirtualFloorCollisionMixin {

    @Inject(method = "getBlockCollisions", at = @At("RETURN"), cancellable = true)
    private void cutaway$injectPersonalDraftingFloor(
        @Nullable Entity entity,
        AABB collisionBox,
        CallbackInfoReturnable<Iterable<VoxelShape>> cir
    ) {
        if (!(entity instanceof Player player)) {
            return;
        }
        CutawayRoomManager.VirtualFloorSpec spec = (player instanceof ServerPlayer sp)
            ? CutawayRoomManager.getVirtualFloorForPlayer(sp)
            : ClientOverlayState.virtualFloorSpec();
        if (spec == null || spec.floorY() == null || spec.proxyWorldBounds() == null) {
            return;
        }

        // Only act as a one-way floor from above so players can still jump up through it cleanly
        double floorTop = spec.floorY() + 0.0625;
        if (player.isShiftKeyDown() && player.getY() <= floorTop + 0.1) {
            return;
        }
        if (player.getY() < spec.floorY() - 0.05) {
            return;
        }

        IntBounds fp = DraftingFloorMath.floorFootprint(spec.proxyWorldBounds(), spec.floorY());
        AABB floorBox = new AABB(
            fp.min().x(), spec.floorY(), fp.min().z(),
            fp.max().x() + 1.0, floorTop, fp.max().z() + 1.0
        );
        if (!collisionBox.intersects(floorBox)) {
            return;
        }

        Iterable<VoxelShape> original = cir.getReturnValue();
        List<VoxelShape> combined = new ArrayList<>();
        original.forEach(combined::add);
        combined.add(Shapes.create(floorBox));
        cir.setReturnValue(combined);
    }
}
