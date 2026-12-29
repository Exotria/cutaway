package io.github.exotria.cutaway.mc.room;

import io.github.exotria.cutaway.core.diagnostics.AutoGluePlanner;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayTags;
import io.github.exotria.cutaway.mc.compat.create.CreateCompat;
import io.github.exotria.cutaway.mc.network.CutawayNetworking;
import io.github.exotria.cutaway.mc.network.DiagnosticFlashPayload;
import io.github.exotria.cutaway.mc.sable.SableSublevelAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime service for Recursive Floating Honey/Super Auto-Glue.
 * Verifies the contraption is truly floating and disconnected from terrain/ground/unmovable blocks
 * and within safety caps, checks/consumes Honey Bottles or Create Super Glue in Survival, spawns
 * minimal decomposed Create {@code SuperGlueEntity} boxes, and flashes either green glue boxes
 * (success) or red ground-contact blockers (aborted).
 */
public final class AutoGlueService {

    private AutoGlueService() {}

    public static boolean tryAutoGlue(ServerLevel level, ServerPlayer player, BlockPos seedPos) {
        int maxBlocks = CutawayConfig.SERVER.autoGlueMaxBlocks.get();
        int maxSpan = CutawayConfig.SERVER.autoGlueMaxSpan.get();

        AutoGluePlanner.BlockProbe probe = new AutoGluePlanner.BlockProbe() {
            @Override
            public boolean isAirOrReplaceable(IntVec3 pos) {
                BlockPos bp = SableSublevelAdapter.toBlockPos(pos);
                if (!level.isLoaded(bp)) return true;
                BlockState state = level.getBlockState(bp);
                return state.isAir() || (state.canBeReplaced() && state.getFluidState().isEmpty());
            }

            @Override
            public boolean isGroundOrBlocker(IntVec3 pos) {
                BlockPos bp = SableSublevelAdapter.toBlockPos(pos);
                if (!level.isLoaded(bp)) return false;
                BlockState state = level.getBlockState(bp);
                if (!state.getFluidState().isEmpty()) return true;
                return state.is(CutawayTags.AUTO_GLUE_GROUND_BLOCKER) || state.is(CutawayTags.UNMOVABLE);
            }
        };

        // Gather existing glue boxes around seed to avoid spawning redundant duplicates
        IntBounds searchRegion = new IntBounds(
            SableSublevelAdapter.toIntVec3(seedPos).add(-maxSpan, -maxSpan, -maxSpan),
            SableSublevelAdapter.toIntVec3(seedPos).add(maxSpan, maxSpan, maxSpan)
        );
        List<IntBounds> existingGlue = CreateCompat.collectSuperGlueBoxes(level, searchRegion);

        AutoGluePlanner.PlanResult plan = AutoGluePlanner.plan(
            SableSublevelAdapter.toIntVec3(seedPos),
            maxBlocks,
            maxSpan,
            probe,
            existingGlue
        );

        if (!plan.success()) {
            player.displayClientMessage(Component.literal(plan.message()), true);
            if (!plan.groundContactCoords().isEmpty()) {
                List<BlockPos> mins = new ArrayList<>();
                List<BlockPos> maxs = new ArrayList<>();
                for (IntVec3 c : plan.groundContactCoords()) {
                    BlockPos bp = SableSublevelAdapter.toBlockPos(c);
                    mins.add(bp);
                    maxs.add(bp);
                }
                CutawayNetworking.sendToPlayer(player, new DiagnosticFlashPayload(0xFF2828, 3500, mins, maxs));
            }
            level.playSound(null, seedPos, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.7f, 0.9f);
            return false;
        }

        if (plan.glueBoxes().isEmpty()) {
            player.displayClientMessage(Component.literal("Floating contraption is already fully glued!"), true);
            return true;
        }

        // Survival material check: Honey Bottles (1 per 64 blocks) or Create Super Glue durability
        if (!player.isCreative() && CutawayConfig.SERVER.autoGlueRequiresMaterials.get()) {
            int cost = plan.survivalHoneyCost();
            if (!consumeHoneyOrGlue(player, cost)) {
                player.displayClientMessage(
                    Component.literal("Auto-Glue requires " + cost + "x Honey Bottle (or Create Super Glue) in Survival."),
                    true
                );
                return false;
            }
        }

        int spawned = CreateCompat.spawnAutoGlueBoxes(level, plan.glueBoxes());
        level.playSound(null, seedPos, SoundEvents.HONEY_BLOCK_PLACE, SoundSource.BLOCKS, 0.9f, 1.1f);

        List<BlockPos> mins = new ArrayList<>(plan.glueBoxes().size());
        List<BlockPos> maxs = new ArrayList<>(plan.glueBoxes().size());
        for (IntBounds b : plan.glueBoxes()) {
            mins.add(SableSublevelAdapter.toBlockPos(b.min()));
            maxs.add(SableSublevelAdapter.toBlockPos(b.max()));
        }
        CutawayNetworking.sendToPlayer(player, new DiagnosticFlashPayload(0x3EE66A, 2500, mins, maxs));

        String suffix = CreateCompat.isLoaded()
            ? " (" + spawned + " Create Super Glue volume(s) created)"
            : " (Create not installed — previewed " + plan.glueBoxes().size() + " volume(s))";
        player.displayClientMessage(Component.literal(plan.message() + suffix), true);
        return true;
    }

    private static boolean consumeHoneyOrGlue(ServerPlayer player, int honeyBottlesNeeded) {
        // 1. Prefer Super Glue durability if player has one in hand/inventory
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (CreateCompat.isSuperGlueItem(stack)) {
                if (stack.isDamageableItem()) {
                    int remaining = stack.getMaxDamage() - stack.getDamageValue();
                    if (remaining >= honeyBottlesNeeded) {
                        stack.setDamageValue(stack.getDamageValue() + honeyBottlesNeeded);
                        return true;
                    }
                } else {
                    return true;
                }
            }
        }

        // 2. Otherwise consume Honey Bottles (and neatly return empty glass bottles!)
        int available = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.HONEY_BOTTLE)) {
                available += stack.getCount();
            }
        }
        if (available < honeyBottlesNeeded) {
            return false;
        }
        int toConsume = honeyBottlesNeeded;
        for (int i = 0; i < player.getInventory().getContainerSize() && toConsume > 0; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.HONEY_BOTTLE)) {
                int take = Math.min(toConsume, stack.getCount());
                stack.shrink(take);
                toConsume -= take;
            }
        }
        ItemStack emptyBottles = new ItemStack(Items.GLASS_BOTTLE, honeyBottlesNeeded);
        if (!player.getInventory().add(emptyBottles)) {
            player.drop(emptyBottles, false);
        }
        return true;
    }
}
