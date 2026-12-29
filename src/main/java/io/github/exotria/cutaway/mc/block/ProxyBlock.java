package io.github.exotria.cutaway.mc.block;

import io.github.exotria.cutaway.mc.compat.create.CreateCompat;
import io.github.exotria.cutaway.mc.room.CutawayRoomManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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

import java.util.List;

/**
 * Non-colliding, non-suffocating proxy block mirrored in the shared ProxyView.
 * Delegates shape, Pick Block, Survival mining & direct-to-inventory drops, stride-aligned
 * placement (with occupied-across-seam protection), Create tools, and GUIs to the real target block.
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

    /**
     * Forwards Survival & Creative block breaking from the proxy to the real contraption block,
     * routing Survival drops directly into the player's inventory (falling neatly at player feet on
     * overflow) so items never scatter off a floating sub-level.
     */
    @Override
    public @NotNull BlockState playerWillDestroy(
        @NotNull Level level,
        @NotNull BlockPos pos,
        @NotNull BlockState state,
        @NotNull Player player
    ) {
        if (!level.isClientSide && level instanceof ServerLevel serverLevel
            && level.getBlockEntity(pos) instanceof ProxyBlockEntity proxyBe) {
            BlockPos realPos = proxyBe.getTargetLocalPos();
            BlockState realState = serverLevel.getBlockState(realPos);
            if (!realState.isAir()) {
                if (!player.isCreative()) {
                    ItemStack tool = player.getMainHandItem();
                    BlockEntity realBe = serverLevel.getBlockEntity(realPos);
                    if (!realState.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(realState)) {
                        List<ItemStack> drops = Block.getDrops(realState, serverLevel, realPos, realBe, player, tool);
                        for (ItemStack drop : drops) {
                            CutawayRoomManager.routeSurvivalDrop(serverLevel, player, pos, drop);
                        }
                    }
                    tool.mineBlock(serverLevel, realState, realPos, player);
                }
                serverLevel.setBlock(realPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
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
        if (level instanceof ServerLevel serverLevel
            && player instanceof ServerPlayer serverPlayer
            && level.getBlockEntity(pos) instanceof ProxyBlockEntity proxyBe) {
            boolean newlyJoined = CutawayRoomManager.get(serverLevel)
                .ensurePlayerJoined(serverPlayer, proxyBe.getTargetSublevelId());
            BlockPos realPos = proxyBe.getTargetLocalPos();
            BlockHitResult remappedHit = remapHitResult(hitResult, pos, realPos);
            CutawayRoomManager.get(serverLevel).recordForwardedTarget(player.getUUID(), pos, realPos);
            BlockState realState = serverLevel.getBlockState(realPos);
            if (!realState.isAir()) {
                InteractionResult res = realState.useWithoutItem(serverLevel, player, remappedHit);
                return (res == InteractionResult.PASS && newlyJoined) ? InteractionResult.SUCCESS : res;
            }
            if (newlyJoined) {
                return InteractionResult.SUCCESS;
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
        // Let Cutaway's own tools go straight to Item#useOn without opening underlying containers
        if (stack.is(io.github.exotria.cutaway.mc.CutawayRegistries.DRAFTING_MULTITOOL.get())
            || stack.is(io.github.exotria.cutaway.mc.CutawayRegistries.RECURSIVE_HONEY_GLUE.get())) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) {
            return stack.getItem() instanceof BlockItem
                ? ItemInteractionResult.CONSUME
                : ItemInteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)
            || !(player instanceof ServerPlayer serverPlayer)
            || !(level.getBlockEntity(pos) instanceof ProxyBlockEntity proxyBe)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        CutawayRoomManager.get(serverLevel).ensurePlayerJoined(serverPlayer, proxyBe.getTargetSublevelId());
        BlockPos realPos = proxyBe.getTargetLocalPos();
        BlockHitResult remappedHit = remapHitResult(hitResult, pos, realPos);
        CutawayRoomManager.get(serverLevel).recordForwardedTarget(player.getUUID(), pos, realPos);

        // 1. Create tool parity: Wrench (IWrenchable), Clipboard, and Two-Click Pairing (Glue/Belts/Links)
        InteractionResult createRes = CreateCompat.tryHandleProxyToolUse(
            serverLevel, serverPlayer, hand, stack, realPos, remappedHit
        );
        if (createRes.consumesAction()) {
            return ItemInteractionResult.sidedSuccess(false);
        }

        // 2. Forward non-sneaking right-click to real block interaction first (fuel/dye/GUI like Shulker Boxes & Chests)
        BlockState realState = serverLevel.getBlockState(realPos);
        if (!player.isShiftKeyDown() && !realState.isAir()) {
            ItemInteractionResult forwarded = realState.useItemOn(stack, serverLevel, player, hand, remappedHit);
            if (forwarded.consumesAction()) {
                return forwarded;
            }
            if (forwarded == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
                InteractionResult blockRes = realState.useWithoutItem(serverLevel, player, remappedHit);
                if (blockRes.consumesAction()) {
                    return ItemInteractionResult.sidedSuccess(false);
                }
            }
        }

        // 3. Stride-aligned block placement jumping across air/seam gaps (Design Doc Section 3D & 5A)
        if (stack.getItem() instanceof BlockItem blockItem) {
            BlockPos realTargetPos = realPos.relative(hitResult.getDirection());
            BlockState existing = serverLevel.getBlockState(realTargetPos);
            if (!existing.isAir() && !existing.canBeReplaced()) {
                serverPlayer.displayClientMessage(
                    Component.translatable("cutaway.message.occupied_across_seam"),
                    true
                );
                // CONSUME (consumesAction=true) stops Vanilla from falling through to stack.useOn() and placing in the proxy seam!
                return ItemInteractionResult.CONSUME;
            }
            BlockPlaceContext placeCtx = new BlockPlaceContext(serverLevel, player, hand, stack, remappedHit);
            InteractionResult placed = blockItem.place(placeCtx);
            return placed.consumesAction() ? ItemInteractionResult.sidedSuccess(false) : ItemInteractionResult.CONSUME;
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
