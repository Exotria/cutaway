package io.github.exotria.cutaway.mc.block;

import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Non-colliding, non-suffocating proxy block mirrored in the shared ProxyView.
 * Delegates shape, Pick Block, mining progress, and interactions back to the real target block.
 */
public class ProxyBlock extends Block implements EntityBlock {

    public ProxyBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new ProxyBlockEntity(pos, state);
    }

    @Override
    public @NotNull RenderShape getRenderShape(@NotNull BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public @NotNull VoxelShape getCollisionShape(
        @NotNull BlockState state,
        @NotNull BlockGetter level,
        @NotNull BlockPos pos,
        @NotNull CollisionContext context
    ) {
        return Shapes.empty();
    }

    @Override
    public @NotNull VoxelShape getShape(
        @NotNull BlockState state,
        @NotNull BlockGetter level,
        @NotNull BlockPos pos,
        @NotNull CollisionContext context
    ) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ProxyBlockEntity proxyBe) {
            return proxyBe.getCachedShape();
        }
        return ProxyBlockEntity.fallbackShape();
    }

    @Override
    public @NotNull ItemStack getCloneItemStack(
        @NotNull BlockState state,
        @NotNull HitResult target,
        @NotNull LevelReader level,
        @NotNull BlockPos pos,
        @NotNull Player player
    ) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ProxyBlockEntity proxyBe) {
            BlockState cached = proxyBe.getCachedState();
            if (!cached.isAir()) {
                try {
                    return cached.getCloneItemStack(target, level, pos, player);
                } catch (Throwable ignored) {
                    return new ItemStack(cached.getBlock());
                }
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    protected float getDestroyProgress(
        @NotNull BlockState state,
        @NotNull Player player,
        @NotNull BlockGetter level,
        @NotNull BlockPos pos
    ) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ProxyBlockEntity proxyBe && !proxyBe.getCachedState().isAir()) {
            try {
                return proxyBe.getCachedState().getDestroyProgress(player, level, pos);
            } catch (Throwable ignored) {
                return super.getDestroyProgress(state, player, level, pos);
            }
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(
        @NotNull BlockState state,
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull Player player,
        @NotNull BlockHitResult hitResult
    ) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (level instanceof ServerLevel serverLevel && level.getBlockEntity(pos) instanceof ProxyBlockEntity proxyBe) {
            BlockPos realPos = proxyBe.getTargetLocalPos();
            BlockHitResult remappedHit = remapHitResult(hitResult, pos, realPos);
            CutawayRoomManager.get(serverLevel).recordForwardedTarget(player.getUUID(), pos, realPos);
            BlockState realState = serverLevel.getBlockState(realPos);
            if (!realState.isAir()) {
                return realState.useWithoutItem(serverLevel, player, remappedHit);
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    protected @NotNull ItemInteractionResult useItemOn(
        @NotNull ItemStack stack,
        @NotNull BlockState state,
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull Player player,
        @NotNull InteractionHand hand,
        @NotNull BlockHitResult hitResult
    ) {
        if (level.isClientSide) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level instanceof ServerLevel serverLevel && level.getBlockEntity(pos) instanceof ProxyBlockEntity proxyBe) {
            BlockPos realPos = proxyBe.getTargetLocalPos();
            BlockHitResult remappedHit = remapHitResult(hitResult, pos, realPos);
            CutawayRoomManager.get(serverLevel).recordForwardedTarget(player.getUUID(), pos, realPos);
            BlockState realState = serverLevel.getBlockState(realPos);
            if (!realState.isAir()) {
                return realState.useItemOn(stack, serverLevel, player, hand, remappedHit);
            }
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    /**
     * Preserves the fractional sub-block click vector (0.0..1.0) so slabs, stairs, trapdoors,
     * and Create funnels/chutes orient identically when clicked through a proxy block.
     */
    public static BlockHitResult remapHitResult(BlockHitResult proxyHit, BlockPos proxyPos, BlockPos realPos) {
        Vec3 localOffset = proxyHit.getLocation().subtract(Vec3.atLowerCornerOf(proxyPos));
        Vec3 realLocation = Vec3.atLowerCornerOf(realPos).add(localOffset);
        return new BlockHitResult(realLocation, proxyHit.getDirection(), realPos, proxyHit.isInside());
    }
}
