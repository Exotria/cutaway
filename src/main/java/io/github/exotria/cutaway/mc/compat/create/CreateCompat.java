package io.github.exotria.cutaway.mc.compat.create;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueItem;
import com.simibubi.create.content.equipment.clipboard.ClipboardBlockItem;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockItem;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Soft-loaded Create 6.0.10 compatibility bridge:
 * <ul>
 *   <li>{@link IWrenchable} rotation / sneak-wrench delegation</li>
 *   <li>Create Clipboard &amp; Two-Click Pairing remapping (Super Glue, Belts, Display Links)</li>
 *   <li>{@link IHaveGoggleInformation} tooltip delegation for Engineer's Goggles</li>
 *   <li>{@link SuperGlueEntity} spawning for Recursive Auto-Glue &amp; reading for Glue/Orphan overlays</li>
 *   <li>{@link BeltBlockEntity} endpoint discovery for exploded connector beams</li>
 * </ul>
 */
public final class CreateCompat {

    public record ConnectorPair(BlockPos start, BlockPos end) {}

    private static final boolean LOADED = ModList.get().isLoaded("create");

    private CreateCompat() {}

    public static boolean isLoaded() {
        return LOADED;
    }

    public static InteractionResult tryHandleProxyToolUse(
        ServerLevel level,
        ServerPlayer player,
        InteractionHand hand,
        ItemStack stack,
        BlockPos realPos,
        BlockHitResult remappedHit
    ) {
        if (!LOADED || stack.isEmpty()) {
            return InteractionResult.PASS;
        }
        return Impl.handleToolUse(level, player, hand, stack, realPos, remappedHit);
    }

    public static boolean delegateGoggleTooltip(
        Level level,
        BlockPos realPos,
        List<Component> tooltip,
        boolean isPlayerSneaking
    ) {
        if (!LOADED || level == null || realPos == null) {
            return false;
        }
        return Impl.delegateGoggleTooltip(level, realPos, tooltip, isPlayerSneaking);
    }

    /**
     * Spawns authentic Create {@link SuperGlueEntity} volumes for every decomposed box produced by
     * {@code AutoGluePlanner}. Returns the number of spawned entities.
     */
    public static int spawnAutoGlueBoxes(ServerLevel level, List<IntBounds> boxes) {
        if (!LOADED || boxes == null || boxes.isEmpty()) {
            return 0;
        }
        return Impl.spawnAutoGlueBoxes(level, boxes);
    }

    /**
     * Collects existing Create {@link SuperGlueEntity} bounding boxes intersecting {@code region}.
     */
    public static List<IntBounds> collectSuperGlueBoxes(ServerLevel level, IntBounds region) {
        if (!LOADED || region == null) {
            return List.of();
        }
        return Impl.collectSuperGlueBoxes(level, region);
    }

    /**
     * Collects Create Belt endpoint pairs inside {@code region} so the client can draw crisp
     * connector beams across exploded air gaps.
     */
    public static List<ConnectorPair> collectBeltConnectors(ServerLevel level, IntBounds region) {
        if (!LOADED || region == null) {
            return List.of();
        }
        return Impl.collectBeltConnectors(level, region);
    }

    public static boolean isSuperGlueItem(ItemStack stack) {
        return LOADED && !stack.isEmpty() && Impl.isSuperGlueItem(stack);
    }

    private static final class Impl {

        static boolean isSuperGlueItem(ItemStack stack) {
            return stack.getItem() instanceof SuperGlueItem;
        }

        static InteractionResult handleToolUse(
            ServerLevel level,
            ServerPlayer player,
            InteractionHand hand,
            ItemStack stack,
            BlockPos realPos,
            BlockHitResult remappedHit
        ) {
            Item item = stack.getItem();
            BlockState realState = level.getBlockState(realPos);
            UseOnContext remappedCtx = new UseOnContext(level, player, hand, stack, remappedHit);

            if (item instanceof WrenchItem && realState.getBlock() instanceof IWrenchable wrenchable) {
                InteractionResult res = player.isShiftKeyDown()
                    ? wrenchable.onSneakWrenched(realState, remappedCtx)
                    : wrenchable.onWrenched(realState, remappedCtx);
                if (res.consumesAction()) {
                    return res;
                }
            }

            if (item instanceof ClipboardBlockItem
                || item instanceof SuperGlueItem
                || item instanceof BeltConnectorItem
                || item instanceof DisplayLinkBlockItem) {
                InteractionResult res = stack.useOn(remappedCtx);
                if (res.consumesAction()) {
                    return res;
                }
            }

            return InteractionResult.PASS;
        }

        static boolean delegateGoggleTooltip(
            Level level,
            BlockPos realPos,
            List<Component> tooltip,
            boolean isPlayerSneaking
        ) {
            if (!level.isLoaded(realPos)) {
                return false;
            }
            BlockEntity realBe = level.getBlockEntity(realPos);
            if (realBe instanceof IHaveGoggleInformation goggleInfo) {
                try {
                    return goggleInfo.addToGoggleTooltip(tooltip, isPlayerSneaking);
                } catch (Throwable ignored) {
                    return false;
                }
            }
            return false;
        }

        static int spawnAutoGlueBoxes(ServerLevel level, List<IntBounds> boxes) {
            int spawned = 0;
            for (IntBounds b : boxes) {
                BlockPos min = new BlockPos(b.min().x(), b.min().y(), b.min().z());
                BlockPos max = new BlockPos(b.max().x(), b.max().y(), b.max().z());
                AABB bb = SuperGlueEntity.span(min, max);
                SuperGlueEntity entity = new SuperGlueEntity(level, bb);
                if (level.addFreshEntity(entity)) {
                    if (spawned == 0) {
                        entity.playPlaceSound();
                    }
                    spawned++;
                }
            }
            return spawned;
        }

        static List<IntBounds> collectSuperGlueBoxes(ServerLevel level, IntBounds region) {
            AABB search = new AABB(
                region.min().x() - 1, region.min().y() - 1, region.min().z() - 1,
                region.max().x() + 2, region.max().y() + 2, region.max().z() + 2
            );
            List<SuperGlueEntity> entities = SuperGlueEntity.collectCropped(level, search);
            List<IntBounds> out = new ArrayList<>(entities.size());
            for (SuperGlueEntity e : entities) {
                AABB bb = e.getBoundingBox();
                int minX = (int) Math.floor(bb.minX);
                int minY = (int) Math.floor(bb.minY);
                int minZ = (int) Math.floor(bb.minZ);
                int maxX = Math.max(minX, (int) Math.ceil(bb.maxX) - 1);
                int maxY = Math.max(minY, (int) Math.ceil(bb.maxY) - 1);
                int maxZ = Math.max(minZ, (int) Math.ceil(bb.maxZ) - 1);
                out.add(new IntBounds(new IntVec3(minX, minY, minZ), new IntVec3(maxX, maxY, maxZ)));
            }
            return out;
        }

        static List<ConnectorPair> collectBeltConnectors(ServerLevel level, IntBounds region) {
            List<ConnectorPair> pairs = new ArrayList<>();
            Set<BlockPos> seenControllers = new HashSet<>();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int x = region.min().x(); x <= region.max().x(); x++) {
                for (int y = region.min().y(); y <= region.max().y(); y++) {
                    for (int z = region.min().z(); z <= region.max().z(); z++) {
                        cursor.set(x, y, z);
                        if (!level.isLoaded(cursor)) continue;
                        BlockEntity be = level.getBlockEntity(cursor);
                        if (be instanceof BeltBlockEntity belt) {
                            BlockPos controller = belt.getController();
                            if (controller != null && !controller.equals(cursor) && seenControllers.add(controller)) {
                                pairs.add(new ConnectorPair(controller.immutable(), cursor.immutable()));
                            }
                        }
                    }
                }
            }
            return pairs;
        }
    }
}
