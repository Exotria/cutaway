package io.github.exotria.cutaway.mc.room;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.diagnostics.DryRunSimulator;
import io.github.exotria.cutaway.core.diagnostics.OrphanAndGlueAnalyzer;
import io.github.exotria.cutaway.core.diagnostics.TelemetryCalculator;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.CoordinateMapper;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.DraftingFloorMath;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.ViewMode;
import io.github.exotria.cutaway.core.room.CutawayRoom;
import io.github.exotria.cutaway.core.room.OverlayFlag;
import io.github.exotria.cutaway.core.room.PlayerRoomState;
import io.github.exotria.cutaway.core.room.ProxyCluster;
import io.github.exotria.cutaway.core.room.RoomState;
import io.github.exotria.cutaway.core.room.TickMode;
import io.github.exotria.cutaway.core.room.ViewPreset;
import io.github.exotria.cutaway.core.timeline.SublevelCoord;
import io.github.exotria.cutaway.core.timeline.TimelineActionResult;
import io.github.exotria.cutaway.core.timeline.TimelineEntry;
import io.github.exotria.cutaway.core.transform.SelectionTools;
import io.github.exotria.cutaway.core.transform.TransformOp;
import io.github.exotria.cutaway.core.transform.TransformResult;
import io.github.exotria.cutaway.mc.CutawayConfig;
import io.github.exotria.cutaway.mc.CutawayRegistries;
import io.github.exotria.cutaway.mc.CutawayTags;
import io.github.exotria.cutaway.mc.SilentRemovalGuard;
import io.github.exotria.cutaway.mc.block.ProxyBlockEntity;
import io.github.exotria.cutaway.mc.compat.create.CreateCompat;
import io.github.exotria.cutaway.mc.network.CutawayNetworking;
import io.github.exotria.cutaway.mc.network.DiagnosticFlashPayload;
import io.github.exotria.cutaway.mc.network.PingTwinPayload;
import io.github.exotria.cutaway.mc.network.RoomActionPayload;
import io.github.exotria.cutaway.mc.network.RoomSnapshotPayload;
import io.github.exotria.cutaway.mc.network.SeamPulsePayload;
import io.github.exotria.cutaway.mc.sable.SableSublevelAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-{@link ServerLevel} manager coordinating active {@link CutawayRoom}s, Mixin fast-path guards,
 * locked-physics tick gating, virtual Drafting Floor, Blueprint export, Allowlisted Dry-Run 1t,
 * Auto-Glue, and Aeronautics telemetry.
 */
public final class CutawayRoomManager {

    private static final Map<ServerLevel, CutawayRoomManager> MANAGERS = new ConcurrentHashMap<>();

    public record ForwardedTarget(BlockPos proxyPos, BlockPos proxyWorldPos, BlockPos realPos, long tick) {}
    public record VirtualFloorSpec(Integer floorY, IntBounds proxyWorldBounds) {}

    private final ServerLevel level;
    private final SableSublevelAdapter adapter;
    private final Map<UUID, CutawayRoom> roomsById = new ConcurrentHashMap<>();
    private final Map<UUID, CutawayRoom> roomsByTargetSublevel = new ConcurrentHashMap<>();
    private final Map<UUID, CutawayRoom> roomsByProxyHost = new ConcurrentHashMap<>();
    private final Map<UUID, ForwardedTarget> activeForwardedTargets = new ConcurrentHashMap<>();

    private boolean dirtyRecoveryRun = false;

    private CutawayRoomManager(ServerLevel level) {
        this.level = level;
        this.adapter = new SableSublevelAdapter(level);
    }

    public static CutawayRoomManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, CutawayRoomManager::new);
    }

    public static boolean hasAnyActiveRoom(Level level) {
        if (!(level instanceof ServerLevel sl)) {
            return false;
        }
        CutawayRoomManager mgr = MANAGERS.get(sl);
        return mgr != null && !mgr.roomsById.isEmpty();
    }

    public static void onLevelUnload(ServerLevel level) {
        CutawayRoomManager mgr = MANAGERS.remove(level);
        if (mgr != null) {
            mgr.activeForwardedTargets.clear();
        }
    }

    /**
     * Routes a Survival drop directly into the player's inventory (or neatly at the player's feet on overflow).
     */
    public static void routeSurvivalDrop(ServerLevel level, Player player, BlockPos searchOrigin, ItemStack drop) {
        if (drop.isEmpty()) return;
        ItemStack remaining = drop.copy();
        if (!player.getInventory().add(remaining)) {
            player.drop(remaining, false);
        }
    }

    @Nullable
    public static VirtualFloorSpec getVirtualFloorForPlayer(ServerPlayer player) {
        ServerLevel sl = player.serverLevel();
        CutawayRoomManager mgr = MANAGERS.get(sl);
        if (mgr == null || mgr.roomsById.isEmpty()) {
            return null;
        }
        for (CutawayRoom room : mgr.roomsById.values()) {
            for (PlayerRoomState pState : room.players()) {
                if (pState.playerUuid().equals(player.getUUID()) && pState.draftingFloorY() != null) {
                    IntBounds worldBounds = mgr.adapter.toWorldBounds(
                        room.proxyHostSublevelId(), room.rootCluster().expandedProxyBounds()
                    );
                    return new VirtualFloorSpec(pState.draftingFloorY(), worldBounds);
                }
            }
        }
        return null;
    }

    public static boolean isPlayerOnVirtualFloor(ServerPlayer player) {
        VirtualFloorSpec spec = getVirtualFloorForPlayer(player);
        if (spec == null) return false;
        return DraftingFloorMath.isStandingOnVirtualFloor(
            spec.proxyWorldBounds(), spec.floorY(),
            player.getX(), player.getY(), player.getZ()
        );
    }

    public Collection<CutawayRoom> activeRooms() {
        return roomsById.values();
    }

    public void recordForwardedTarget(UUID playerUuid, BlockPos proxyPos, BlockPos realPos) {
        ServerSubLevel proxySub = adapter.findSubLevelContaining(proxyPos);
        BlockPos proxyWorld = proxySub != null
            ? adapter.plotPosToWorldBlockPos(proxySub.getUniqueId(), proxyPos)
            : proxyPos.immutable();
        activeForwardedTargets.put(
            playerUuid,
            new ForwardedTarget(proxyPos.immutable(), proxyWorld.immutable(), realPos.immutable(), level.getGameTime())
        );
    }

    public void clearForwardedTarget(UUID playerUuid) {
        activeForwardedTargets.remove(playerUuid);
    }

    @Nullable
    public ForwardedTarget getForwardedTarget(UUID playerUuid) {
        return activeForwardedTargets.get(playerUuid);
    }

    public boolean isPosInFrozenTarget(BlockPos pos) {
        if (roomsByTargetSublevel.isEmpty()) {
            return false;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(pos);
        return sub != null && roomsByTargetSublevel.containsKey(sub.getUniqueId());
    }

    /**
     * Used by {@code BlockEntityTickGateMixin}: pauses BlockEntity ticking inside a frozen real
     * target when {@code TickMode == PAUSED}, and allows ticking during {@code STEPPING} or
     * {@code LIVE_LOCKED_PHYSICS}.
     */
    public boolean shouldPauseBlockEntityTick(BlockPos pos) {
        if (roomsByTargetSublevel.isEmpty()) {
            return false;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(pos);
        if (sub == null) return false;
        CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
        return room != null && room.tickMode() == TickMode.PAUSED;
    }

    public void tick() {
        if (!dirtyRecoveryRun) {
            dirtyRecoveryRun = true;
            recoverDirtySessions();
        }
        if (roomsById.isEmpty()) {
            return;
        }

        long now = level.getGameTime();
        long idleTimeout = CutawayConfig.SERVER.idleAutoCollapseTicks.get();
        List<CutawayRoom> snapshot = new ArrayList<>(roomsById.values());

        for (CutawayRoom room : snapshot) {
            if (!adapter.exists(room.proxyHostSublevelId()) || !adapter.exists(room.rootTargetId())) {
                ViewPreset collapsed = room.collapse(adapter, false);
                unregisterRoom(room, collapsed);
                for (PlayerRoomState member : room.players()) {
                    ServerPlayer sp = level.getServer().getPlayerList().getPlayer(member.playerUuid());
                    if (sp != null) {
                        CutawayNetworking.sendToPlayer(sp, RoomSnapshotPayload.empty(false));
                    }
                }
                continue;
            }

            RoomState prevState = room.state();
            List<CutawayRoom.ProxyWrite> batch = room.tick(now, adapter);
            if (!batch.isEmpty()) {
                applyProxyWritesToMinecraft(room, batch);
            }
            if (prevState != room.state()) {
                broadcastSnapshot(room);
            }

            Optional<ViewPreset> collapsed = room.tryIdleAutoCollapse(now, idleTimeout, adapter);
            if (collapsed.isPresent()) {
                unregisterRoom(room, collapsed.get());
            }
        }
        if (now % 20L == 0L) {
            broadcastRoomBeacons();
        }
    }

    /**
     * Joins a player who is not yet a member of the active Cutaway room for {@code targetSublevelId},
     * syncing their snapshot and updating external room beacons. Returns {@code true} if newly joined.
     */
    public boolean ensurePlayerJoined(ServerPlayer player, @Nullable UUID targetSublevelId) {
        if (targetSublevelId == null) return false;
        CutawayRoom room = roomsByTargetSublevel.get(targetSublevelId);
        if (room == null) return false;
        if (room.hasPlayer(player.getUUID())) {
            return false;
        }
        room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        sendSnapshotToPlayer(player, false);
        broadcastRoomBeacons();
        player.displayClientMessage(Component.literal("Joined active Cutaway room."), true);
        return true;
    }

    private void recoverDirtySessions() {
        CutawaySavedData saved = CutawaySavedData.get(level);
        for (UUID proxyHostId : saved.drainDirtyProxyHosts()) {
            adapter.removeProxyHostSublevel(proxyHostId);
        }
        for (UUID frozenTargetId : saved.drainDirtyFrozenTargets()) {
            adapter.setSplittingSuppressed(frozenTargetId, false);
            adapter.setPhysicsFrozen(frozenTargetId, false);
        }
    }

    public InteractionResult openOrResumeAtPos(ServerPlayer player, BlockPos clickedPos) {
        ServerSubLevel targetSub = adapter.findSubLevelContaining(clickedPos);
        if (targetSub == null) {
            player.displayClientMessage(
                Component.literal("Click a Sable contraption sub-level to open a Cutaway room."),
                true
            );
            return InteractionResult.FAIL;
        }

        UUID targetId = targetSub.getUniqueId();
        CutawayRoom existing = roomsByTargetSublevel.get(targetId);
        if (existing == null) {
            existing = roomsByProxyHost.get(targetId);
        }
        if (existing != null) {
            existing.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
            sendSnapshotToPlayer(player, false);
            broadcastRoomBeacons();
            player.displayClientMessage(Component.literal("Joined active Cutaway room."), true);
            return InteractionResult.SUCCESS;
        }

        try {
            CutawayRoom room = CutawayRoom.open(
                targetId,
                ViewMode.COMPACT_SEAMS,
                CutawayConfig.SERVER.maxVolumeBlocks.get(),
                CutawayConfig.SERVER.maxTimelineEntries.get(),
                CutawayConfig.SERVER.blocksPerTickBudget.get(),
                CutawayConfig.SERVER.maxAutoNudgeDistance.get(),
                level.getGameTime(),
                adapter
            );
            room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
            registerRoom(room);
            sendSnapshotToPlayer(player, false);
            player.displayClientMessage(Component.literal("Opening Cutaway room (Compact Mode)..."), true);
            return InteractionResult.SUCCESS;
        } catch (RuntimeException ex) {
            player.displayClientMessage(Component.literal("Cannot open Cutaway room: " + ex.getMessage()), true);
            return InteractionResult.FAIL;
        }
    }

    public InteractionResult handleSeamClick(ServerPlayer player, ProxyBlockEntity proxyBe, Direction clickedFace, boolean reduce) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        Direction3D dir = toDirection3D(clickedFace);
        IntVec3 localReal = adapter.toLocalPos(targetSubId, proxyBe.getTargetLocalPos());
        int cutIndex = CoordinateMapper.seamCutIndexForFace(localReal, dir);

        boolean negativeSide = dir.sign() > 0;
        CutawayRoom.SeamChangeResult res = reduce
            ? room.reduceSeam(dir.axis(), cutIndex, 1, negativeSide, level.getGameTime(), adapter)
            : room.widenSeam(dir.axis(), cutIndex, 1, negativeSide, level.getGameTime(), adapter);

        if (!res.success()) {
            player.displayClientMessage(Component.literal(res.message()), true);
            return InteractionResult.FAIL;
        }

        applyProxyWritesToMinecraft(room, res.writtenProxyPositions());
        applyProxyWritesToMinecraft(room, res.clearedProxyPositions());
        BlockPos worldPulseOrigin = adapter.plotPosToWorldBlockPos(room.proxyHostSublevelId(), proxyBe.getBlockPos());
        CutawayNetworking.sendToTracking(level, worldPulseOrigin, new SeamPulsePayload(
            worldPulseOrigin, dir.axis().ordinal(), cutIndex, !reduce
        ));
        broadcastSnapshot(room);
        player.displayClientMessage(Component.literal(res.message()), true);
        return InteractionResult.SUCCESS;
    }

    public InteractionResult handleSelectClick(ServerPlayer player, ProxyBlockEntity proxyBe, boolean boxCornerMode) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        IntVec3 realCoord = adapter.toLocalPos(targetSubId, proxyBe.getTargetLocalPos());
        String msg;

        if (boxCornerMode) {
            IntVec3 cornerA = pState.boxCornerA();
            if (cornerA == null) {
                pState.setBoxCornerA(realCoord);
                pState.activeSelection().add(realCoord);
                msg = "Box Corner 1 set (" + realCoord.x() + "," + realCoord.y() + "," + realCoord.z()
                    + ") \u2014 Shift+Right-Click Corner 2.";
            } else {
                Set<IntVec3> box = SelectionTools.selectBox(targetSubId, cornerA, realCoord, adapter);
                pState.activeSelection().addAll(box);
                pState.setBoxCornerA(null);
                msg = "Box selected " + box.size() + " block(s) (total: " + pState.activeSelection().size() + ").";
            }
        } else {
            // Normal click toggles individual blocks additively so players can build custom selections block-by-block
            if (pState.activeSelection().contains(realCoord)) {
                pState.activeSelection().remove(realCoord);
                msg = "Removed block (" + pState.activeSelection().size() + " selected).";
            } else {
                pState.activeSelection().add(realCoord);
                msg = "Added block (" + pState.activeSelection().size() + " selected).";
            }
        }

        CutawayNetworking.sendToPlayer(player, new PingTwinPayload(
            proxyBe.getTargetLocalPos(),
            proxyBe.getBlockPos(),
            pState.selectionColor()
        ));
        sendSnapshotToPlayer(player, false);
        player.displayClientMessage(Component.literal(msg), true);
        return InteractionResult.SUCCESS;
    }

    public InteractionResult handleTransformClick(ServerPlayer player, ProxyBlockEntity proxyBe, Direction clickedFace, boolean pull) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        IntVec3 clickedReal = adapter.toLocalPos(targetSubId, proxyBe.getTargetLocalPos());
        Set<IntVec3> scope = pState.activeSelection().contains(clickedReal)
            ? pState.activeSelection().positions()
            : Set.of(clickedReal);

        Direction3D dir = toDirection3D(clickedFace);
        TransformOp op = pull ? TransformOp.Translate.pull(dir, 1) : TransformOp.Translate.push(dir, 1);

        TransformResult res = room.executeTransform(
            targetSubId,
            scope,
            op,
            player.getUUID(),
            player.getGameProfile().getName(),
            pState.selectionColor(),
            level.getGameTime(),
            System.currentTimeMillis(),
            adapter
        );
        player.displayClientMessage(Component.literal(res.message()), true);
        if (res.success()) {
            if (pState.activeSelection().contains(clickedReal)) {
                pState.activeSelection().replaceWith(res.newSelectionCoords());
            }
            if (res.timelineEntry() != null) {
                syncRealCoordsToProxy(room, res.timelineEntry().footprint().keySet());
            }
            broadcastSnapshot(room);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.FAIL;
    }

    /**
     * Rotates the player's active selection (or the single clicked block if unselected) by 90 degrees
     * around the clicked face's normal axis. Normal right-click spins clockwise when looking at the
     * clicked face; Shift+Right-Click reverses direction. Uses the clicked block as axle when Hinge
     * Pivot is enabled (or rotating a single block), otherwise rotates around the selection center.
     */
    public InteractionResult handleRotateClick(ServerPlayer player, ProxyBlockEntity proxyBe, Direction clickedFace, boolean reverse) {
        UUID targetSubId = proxyBe.getTargetSublevelId();
        if (targetSubId == null) return InteractionResult.PASS;
        CutawayRoom room = roomsByTargetSublevel.get(targetSubId);
        if (room == null) return InteractionResult.PASS;

        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        IntVec3 clickedReal = adapter.toLocalPos(targetSubId, proxyBe.getTargetLocalPos());
        boolean usingSelection = pState.activeSelection().contains(clickedReal);
        Set<IntVec3> scope = usingSelection ? pState.activeSelection().positions() : Set.of(clickedReal);

        IntVec3 pivot;
        if (scope.size() == 1 || pState.useHingePivot()) {
            pivot = clickedReal;
        } else {
            pivot = pState.activeSelection().bounds()
                .map(IntBounds::snappedCenterPivot)
                .orElse(clickedReal);
        }

        Axis3D axis = toDirection3D(clickedFace).axis();
        int baseSign = clickedFace.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
        int quarterTurns = reverse ? -baseSign : baseSign;

        TransformResult res = room.executeTransform(
            targetSubId,
            scope,
            new TransformOp.Rotate(axis, pivot, quarterTurns),
            player.getUUID(),
            player.getGameProfile().getName(),
            pState.selectionColor(),
            level.getGameTime(),
            System.currentTimeMillis(),
            adapter
        );
        String msg = res.nonTiltableWarnings().isEmpty()
            ? res.message()
            : res.message() + " (" + res.nonTiltableWarnings().size() + " upright warning(s))";
        player.displayClientMessage(Component.literal(msg), true);
        if (res.success()) {
            if (usingSelection) {
                pState.activeSelection().replaceWith(res.newSelectionCoords());
            }
            if (res.timelineEntry() != null) {
                syncRealCoordsToProxy(room, res.timelineEntry().footprint().keySet());
            }
            broadcastSnapshot(room);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.FAIL;
    }

    public void handleControlPanelAction(ServerPlayer player, RoomActionPayload payload) {
        CutawayRoom room = primaryRoom();
        if (payload.action() == RoomActionPayload.Action.REQUEST_SYNC) {
            sendSnapshotToPlayer(player, false);
            return;
        }
        if (room == null) {
            player.displayClientMessage(Component.translatable("cutaway.message.no_active_room"), true);
            CutawayNetworking.sendToPlayer(player, RoomSnapshotPayload.empty(false));
            return;
        }

        long now = level.getGameTime();
        long ts = System.currentTimeMillis();
        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), now);
        boolean allowTeammateRevert = CutawayConfig.SERVER.allowTeammateRevert.get();
        int defaultFloorY = adapter.toWorldBounds(
            room.proxyHostSublevelId(), room.rootCluster().expandedProxyBounds()
        ).min().y();

        switch (payload.action()) {
            case SET_VIEW_MODE_COMPACT -> applySeamResult(room, player, room.switchViewMode(ViewMode.COMPACT_SEAMS, now, adapter));
            case SET_VIEW_MODE_STRIDE2 -> applySeamResult(room, player, room.switchViewMode(ViewMode.GLOBAL_STRIDE_2, now, adapter));
            case SET_VIEW_MODE_DECK -> applySeamResult(room, player, room.switchViewMode(ViewMode.DECK_SLICE, now, adapter));
            case RESET_SEAMS -> applySeamResult(room, player, room.resetAllSeams(now, adapter));
            case CLEAR_SELECTION -> {
                pState.activeSelection().clear();
                pState.setBoxCornerA(null);
                sendSnapshotToPlayer(player, false);
                player.displayClientMessage(Component.literal("Cleared selection."), true);
                return;
            }
            case SHIFT_PROXY_POS_X -> { shiftProxyRoom(player, 4, 0, 0); return; }
            case SHIFT_PROXY_NEG_X -> { shiftProxyRoom(player, -4, 0, 0); return; }
            case SHIFT_PROXY_POS_Y -> { shiftProxyRoom(player, 0, 4, 0); return; }
            case SHIFT_PROXY_NEG_Y -> { shiftProxyRoom(player, 0, -4, 0); return; }
            case SHIFT_PROXY_POS_Z -> { shiftProxyRoom(player, 0, 0, 4); return; }
            case SHIFT_PROXY_NEG_Z -> { shiftProxyRoom(player, 0, 0, -4); return; }
            case RELOCATE_PROXY_AUTO -> { autoRelocateProxyRoom(player); return; }
            case TOGGLE_DRAFTING_FLOOR -> pState.setDraftingFloorY(pState.draftingFloorY() == null ? defaultFloorY : null);
            case FLOOR_UP -> pState.stepDraftingFloor(1, defaultFloorY);
            case FLOOR_DOWN -> pState.stepDraftingFloor(-1, defaultFloorY);
            case TOGGLE_CEILING_CLIP -> pState.setCeilingClipOffset(pState.ceilingClipOffset() == null ? 4 : null);
            case CEILING_UP -> pState.stepCeilingClip(1, 4);
            case CEILING_DOWN -> pState.stepCeilingClip(-1, 4);
            case CYCLE_VIEW_FILTER -> player.displayClientMessage(
                Component.literal("View Filter: " + pState.cycleViewFilter().name()), true
            );
            case TOGGLE_DIM_UNSELECTED -> pState.setDimUnselected(!pState.dimUnselected());
            case TOGGLE_HINGE_PIVOT -> pState.setUseHingePivot(!pState.useHingePivot());
            case TOGGLE_SYMMETRY_PLANE -> {
                if (pState.symmetryPlane() != null) {
                    pState.setSymmetryPlane(null);
                    player.displayClientMessage(Component.literal("Live Symmetry Plane: OFF"), true);
                } else {
                    IntVec3 center = room.rootCluster().realBounds().snappedCenterPivot();
                    pState.setSymmetryPlane(new PlayerRoomState.SymmetryPlane(Axis3D.X, center.x()));
                    player.displayClientMessage(Component.literal("Live Symmetry Plane: X=" + center.x()), true);
                }
            }
            case SELECT_Y_SLICE -> {
                int y = pState.activeSelection().bounds()
                    .map(b -> b.min().y())
                    .orElse(room.rootCluster().realBounds().min().y());
                Set<IntVec3> plane = SelectionTools.selectPlane(room.rootTargetId(), Axis3D.Y, y, adapter);
                pState.activeSelection().replaceWith(plane);
                player.displayClientMessage(Component.literal("Selected Y-Slice (" + plane.size() + " blocks)."), true);
            }
            case SELECT_CONNECTED -> {
                if (pState.activeSelection().isEmpty()) {
                    player.displayClientMessage(Component.literal("Select a seed block first for Connected Select."), true);
                } else {
                    IntVec3 seed = pState.activeSelection().positions().iterator().next();
                    Set<IntVec3> connected = SelectionTools.selectConnectedSameBlock(room.rootTargetId(), seed, 512, adapter);
                    pState.activeSelection().replaceWith(connected);
                    player.displayClientMessage(Component.literal("Selected " + connected.size() + " connected block(s)."), true);
                }
            }
            case EXPORT_BLUEPRINT -> {
                ServerSubLevel sub = adapter.getSubLevel(room.rootTargetId());
                String name = (sub != null && sub.getName() != null) ? sub.getName() : "contraption";
                BlueprintExporter.ExportResult res = BlueprintExporter.exportRealContraption(
                    level, adapter.toPlotBounds(room.rootTargetId(), room.rootCluster().realBounds()), name, room.clusters().size() > 1
                );
                player.displayClientMessage(Component.literal(res.message()), false);
            }
            case PING_TWIN -> {
                if (!pState.activeSelection().isEmpty()) {
                    IntVec3 first = pState.activeSelection().positions().iterator().next();
                    BlockPos realPos = adapter.toPlotPos(room.rootTargetId(), first);
                    BlockPos proxyPos = adapter.toPlotPos(room.proxyHostSublevelId(), room.rootCluster().mapper().toProxy(first));
                    CutawayNetworking.sendToPlayer(player, new PingTwinPayload(realPos, proxyPos, pState.selectionColor()));
                }
            }
            case RUN_DRY_RUN_1T -> runAllowlistedDryRun(room, player);
            case RUN_AUTO_GLUE -> {
                Map<IntVec3, BlockData> blocks = adapter.snapshotNonAirBlocks(room.rootTargetId());
                if (!blocks.isEmpty()) {
                    IntVec3 seed = blocks.keySet().iterator().next();
                    AutoGlueService.tryAutoGlue(level, player, adapter.toPlotPos(room.rootTargetId(), seed));
                }
            }
            case LOAD_LATEST_OVERLAY -> loadSchematicOverlay(player, null);
            case CLEAR_OVERLAY -> {
                CutawayNetworking.sendToPlayer(player, io.github.exotria.cutaway.mc.network.SchematicOverlayPayload.cleared());
                player.displayClientMessage(Component.literal("Cleared Schematic Ghost Overlay."), true);
            }
            case PERSONAL_UNDO -> {
                TimelineActionResult res = room.timeline().undoPersonal(player.getUUID(), player.getGameProfile().getName(), adapter);
                handleTimelineResult(room, player, res);
            }
            case PERSONAL_REDO -> {
                TimelineActionResult res = room.timeline().redoPersonal(player.getUUID(), adapter);
                handleTimelineResult(room, player, res);
            }
            case REVERT_ENTRY -> {
                TimelineActionResult res = room.timeline().revertEntry(
                    payload.param(), player.getUUID(), player.getGameProfile().getName(), allowTeammateRevert, adapter
                );
                handleTimelineResult(room, player, res);
            }
            case REDO_ENTRY -> {
                TimelineActionResult res = room.timeline().redoEntry(
                    payload.param(), player.getUUID(), allowTeammateRevert, adapter
                );
                handleTimelineResult(room, player, res);
            }
            case COLLAPSE_ROOM -> {
                ViewPreset preset = room.collapse(adapter, false);
                unregisterRoom(room, preset);
                player.displayClientMessage(Component.translatable("cutaway.message.room_collapsed"), true);
                CutawayNetworking.sendToPlayer(player, RoomSnapshotPayload.empty(false));
                return;
            }
            case TOGGLE_OVERLAY_SUPPORT -> room.toggleOverlay(OverlayFlag.SUPPORT_CHECK);
            case TOGGLE_OVERLAY_GLUE -> room.toggleOverlay(OverlayFlag.GLUE_ORPHANS);
            case TOGGLE_OVERLAY_CONNECTORS -> room.toggleOverlay(OverlayFlag.CONNECTORS);
            case TOGGLE_OVERLAY_COM -> room.toggleOverlay(OverlayFlag.COM_MARKER);
            case STEP_TICK_1 -> room.stepTicks(1, player.getUUID(), player.getGameProfile().getName(), pState.selectionColor(), now, ts);
            case STEP_TICK_10 -> room.stepTicks(10, player.getUUID(), player.getGameProfile().getName(), pState.selectionColor(), now, ts);
            case TOGGLE_LIVE_TICK -> room.setLiveLockedTick(
                room.tickMode() != TickMode.LIVE_LOCKED_PHYSICS,
                player.getUUID(), player.getGameProfile().getName(), pState.selectionColor(), now, ts
            );
            case ROTATE_SELECTION_Y_CW -> applySelectionRotate(room, player, pState, Axis3D.Y, 1, now, ts);
            case ROTATE_SELECTION_Y_CCW -> applySelectionRotate(room, player, pState, Axis3D.Y, -1, now, ts);
            case ROTATE_SELECTION_X_CW -> applySelectionRotate(room, player, pState, Axis3D.X, 1, now, ts);
            case ROTATE_SELECTION_Z_CW -> applySelectionRotate(room, player, pState, Axis3D.Z, 1, now, ts);
            case MIRROR_SELECTION_X -> applySelectionMirror(room, player, pState, Axis3D.X, now, ts);
            case MIRROR_SELECTION_Z -> applySelectionMirror(room, player, pState, Axis3D.Z, now, ts);
            default -> {}
        }

        broadcastSnapshot(room);
    }

    private void runAllowlistedDryRun(CutawayRoom room, ServerPlayer player) {
        Map<IntVec3, BlockData> snap = adapter.snapshotNonAirBlocks(room.rootTargetId());
        int cap = CutawayConfig.SERVER.dryRunVolumeCap.get();
        DryRunSimulator.DryRunResult res = DryRunSimulator.simulateOneTick(
            snap,
            cap,
            data -> {
                BlockState bs = adapter.fromBlockData(data);
                return bs.is(CutawayTags.DRY_RUN_ALLOWLIST) || data.blockId().startsWith("create:");
            },
            data -> data.container() || !data.nbtPayload().isEmpty()
        );
        player.displayClientMessage(Component.literal(res.message()), true);
        if (res.status() != DryRunSimulator.Status.OK) return;

        CoordinateMapper mapper = room.rootCluster().mapper();
        // Flash amber predicted state changes
        sendCoordsFlash(room, player, mapper, res.predictedStateChanges(), 0xFFB83B, 3000);
        // Flash neutral grey "Skipped in Dry-Run" outlines for unknown modded BEs
        sendCoordsFlash(room, player, mapper, res.skippedUnknownBes(), 0x9AA4B0, 3000);
    }

    public boolean loadSchematicOverlay(ServerPlayer player, @Nullable String fileName) {
        CutawayRoom room = primaryRoom();
        if (room == null) {
            player.displayClientMessage(Component.translatable("cutaway.message.no_active_room"), true);
            return false;
        }
        ProxyCluster root = room.rootCluster();
        Map<IntVec3, BlockData> liveBlocks = adapter.snapshotNonAirBlocks(room.rootTargetId());
        SchematicOverlayLoader.LoadOutcome outcome = SchematicOverlayLoader.loadAndDiff(
            level, fileName, root.realBounds().min(), root.mapper(), liveBlocks,
            proxyLocal -> adapter.toWorldBlockPos(room.proxyHostSublevelId(), proxyLocal)
        );
        player.displayClientMessage(Component.literal(outcome.message()), true);
        if (outcome.success()) {
            CutawayNetworking.sendToPlayer(player, outcome.payload());
        }
        return outcome.success();
    }

    private void sendCoordsFlash(CutawayRoom room, ServerPlayer player, CoordinateMapper mapper, Set<IntVec3> realCoords, int rgb, int durationMs) {
        if (realCoords.isEmpty()) return;
        List<BlockPos> mins = new ArrayList<>(realCoords.size() * 2);
        List<BlockPos> maxs = new ArrayList<>(realCoords.size() * 2);
        for (IntVec3 r : realCoords) {
            BlockPos rp = adapter.toWorldBlockPos(room.rootTargetId(), r);
            BlockPos pp = adapter.toWorldBlockPos(room.proxyHostSublevelId(), mapper.toProxy(r));
            mins.add(rp); maxs.add(rp);
            mins.add(pp); maxs.add(pp);
        }
        CutawayNetworking.sendToPlayer(player, new DiagnosticFlashPayload(rgb, durationMs, mins, maxs));
    }

    private void applySeamResult(CutawayRoom room, ServerPlayer player, CutawayRoom.SeamChangeResult res) {
        if (res.success()) {
            applyProxyWritesToMinecraft(room, res.writtenProxyPositions());
            applyProxyWritesToMinecraft(room, res.clearedProxyPositions());
        }
        player.displayClientMessage(Component.literal(res.message()), true);
    }

    private void applySelectionRotate(
        CutawayRoom room,
        ServerPlayer player,
        PlayerRoomState pState,
        Axis3D axis,
        int quarterTurns,
        long now,
        long ts
    ) {
        Optional<IntBounds> boundsOpt = pState.activeSelection().bounds();
        if (boundsOpt.isEmpty()) {
            player.displayClientMessage(Component.literal("Select blocks first to rotate."), true);
            return;
        }
        IntBounds bounds = boundsOpt.get();
        IntVec3 pivot = pState.useHingePivot()
            ? DraftingFloorMath.hingePivot(bounds, toDirection3D(player.getDirection()))
            : bounds.snappedCenterPivot();
        TransformResult res = room.executeTransform(
            pState.activeSelection().sublevelId(),
            pState.activeSelection().positions(),
            new TransformOp.Rotate(axis, pivot, quarterTurns),
            player.getUUID(),
            player.getGameProfile().getName(),
            pState.selectionColor(),
            now,
            ts,
            adapter
        );
        String msg = res.nonTiltableWarnings().isEmpty()
            ? res.message()
            : res.message() + " (" + res.nonTiltableWarnings().size() + " upright warning(s))";
        player.displayClientMessage(Component.literal(msg), true);
        if (res.success()) {
            pState.activeSelection().replaceWith(res.newSelectionCoords());
            if (res.timelineEntry() != null) {
                syncRealCoordsToProxy(room, res.timelineEntry().footprint().keySet());
            }
        }
    }

    private void applySelectionMirror(
        CutawayRoom room,
        ServerPlayer player,
        PlayerRoomState pState,
        Axis3D axis,
        long now,
        long ts
    ) {
        Optional<IntBounds> boundsOpt = pState.activeSelection().bounds();
        if (boundsOpt.isEmpty()) {
            player.displayClientMessage(Component.literal("Select blocks first to mirror."), true);
            return;
        }
        IntVec3 pivot = boundsOpt.get().snappedCenterPivot();
        TransformResult res = room.executeTransform(
            pState.activeSelection().sublevelId(),
            pState.activeSelection().positions(),
            new TransformOp.Mirror(axis, pivot.get(axis)),
            player.getUUID(),
            player.getGameProfile().getName(),
            pState.selectionColor(),
            now,
            ts,
            adapter
        );
        player.displayClientMessage(Component.literal(res.message()), true);
        if (res.success()) {
            pState.activeSelection().replaceWith(res.newSelectionCoords());
            if (res.timelineEntry() != null) {
                syncRealCoordsToProxy(room, res.timelineEntry().footprint().keySet());
            }
        }
    }

    private void handleTimelineResult(CutawayRoom room, ServerPlayer player, TimelineActionResult res) {
        player.displayClientMessage(Component.literal(res.message()), true);
        if (res.success() && res.entry() != null) {
            syncRealCoordsToProxy(room, res.entry().footprint().keySet());
            if (res.teammateAction()) {
                Component notice = Component.literal(player.getGameProfile().getName() + " updated teammate edit: " + res.entry().summary());
                for (PlayerRoomState member : room.players()) {
                    ServerPlayer sp = level.getServer().getPlayerList().getPlayer(member.playerUuid());
                    if (sp != null && !sp.getUUID().equals(player.getUUID())) {
                        sp.displayClientMessage(notice, true);
                    }
                }
            }
        }
    }

    public void sendSnapshotToPlayer(ServerPlayer player, boolean openScreen) {
        CutawayRoom room = primaryRoom();
        if (room == null) {
            CutawayNetworking.sendToPlayer(player, RoomSnapshotPayload.empty(openScreen));
            return;
        }
        CutawayNetworking.sendToPlayer(player, buildSnapshot(room, player, openScreen));
    }

    public void broadcastSnapshot(CutawayRoom room) {
        for (PlayerRoomState member : room.players()) {
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(member.playerUuid());
            if (sp != null) {
                CutawayNetworking.sendToPlayer(sp, buildSnapshot(room, sp, false));
            }
        }
        broadcastRoomBeacons();
    }

    /**
     * Broadcasts lightweight active room bounds & membership flags to every player in this dimension
     * so outsiders who have not yet entered a room see a clear external indicator & join prompt.
     */
    public void broadcastRoomBeacons() {
        List<ServerPlayer> levelPlayers = level.players();
        if (levelPlayers.isEmpty()) {
            return;
        }
        if (roomsById.isEmpty()) {
            io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload empty =
                io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload.empty();
            for (ServerPlayer sp : levelPlayers) {
                CutawayNetworking.sendToPlayer(sp, empty);
            }
            return;
        }

        // Precompute static geometry for each active room once
        record PrecomputedRoom(
            CutawayRoom room,
            BlockPos realCenter,
            BlockPos proxyMin,
            BlockPos proxyMax,
            String membersLabel,
            int memberCount
        ) {}

        List<PrecomputedRoom> precomputed = new ArrayList<>(roomsById.size());
        for (CutawayRoom room : roomsById.values()) {
            ProxyCluster root = room.rootCluster();
            IntBounds proxyWorldBounds = adapter.toWorldBounds(room.proxyHostSublevelId(), root.expandedProxyBounds());
            IntBounds realWorldBounds = adapter.toWorldBounds(room.rootTargetId(), root.realBounds());
            BlockPos realCenter = new BlockPos(
                (realWorldBounds.min().x() + realWorldBounds.max().x()) / 2,
                (realWorldBounds.min().y() + realWorldBounds.max().y()) / 2,
                (realWorldBounds.min().z() + realWorldBounds.max().z()) / 2
            );
            Collection<PlayerRoomState> members = room.players();
            String label;
            if (members.isEmpty()) {
                label = "Open Room";
            } else if (members.size() == 1) {
                label = members.iterator().next().playerName();
            } else {
                label = members.iterator().next().playerName() + " +" + (members.size() - 1);
            }
            precomputed.add(new PrecomputedRoom(
                room,
                realCenter,
                SableSublevelAdapter.toBlockPos(proxyWorldBounds.min()),
                SableSublevelAdapter.toBlockPos(proxyWorldBounds.max()),
                label,
                members.size()
            ));
        }

        for (ServerPlayer sp : levelPlayers) {
            List<io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload.RoomBeacon> playerBeacons =
                new ArrayList<>(precomputed.size());
            for (PrecomputedRoom pr : precomputed) {
                double cx = (pr.proxyMin.getX() + pr.proxyMax.getX()) * 0.5;
                double cy = (pr.proxyMin.getY() + pr.proxyMax.getY()) * 0.5;
                double cz = (pr.proxyMin.getZ() + pr.proxyMax.getZ()) * 0.5;
                if (sp.distanceToSqr(cx, cy, cz) <= 128.0 * 128.0
                    || sp.distanceToSqr(pr.realCenter.getX(), pr.realCenter.getY(), pr.realCenter.getZ()) <= 128.0 * 128.0) {
                    playerBeacons.add(new io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload.RoomBeacon(
                        pr.room.roomId(),
                        pr.realCenter,
                        pr.proxyMin,
                        pr.proxyMax,
                        pr.membersLabel,
                        pr.memberCount,
                        pr.room.hasPlayer(sp.getUUID())
                    ));
                }
            }
            CutawayNetworking.sendToPlayer(
                sp,
                new io.github.exotria.cutaway.mc.network.ActiveRoomsBeaconPayload(playerBeacons)
            );
        }
    }

    private RoomSnapshotPayload buildSnapshot(CutawayRoom room, ServerPlayer player, boolean openScreen) {
        ProxyCluster root = room.rootCluster();
        CoordinateMapper mapper = root.mapper();
        IntVec3 stride = mapper.baseStride();
        String viewLabel = (stride.x() == 2 && stride.y() == 2 && stride.z() == 2)
            ? "STRIDE 2"
            : (stride.x() == 1 && stride.y() == 2 && stride.z() == 1) ? "DECK SLICE" : "COMPACT";
        int seamCount = mapper.seams(Axis3D.X).size() + mapper.seams(Axis3D.Y).size() + mapper.seams(Axis3D.Z).size();

        int overlayMask = 0;
        for (OverlayFlag flag : room.overlays()) {
            overlayMask |= (1 << flag.ordinal());
        }

        PlayerRoomState pState = room.joinOrGetPlayer(player.getUUID(), player.getGameProfile().getName(), level.getGameTime());
        UUID proxyHostId = room.proxyHostSublevelId();
        List<BlockPos> selReal = new ArrayList<>();
        List<BlockPos> selProxy = new ArrayList<>();
        for (IntVec3 coord : pState.activeSelection().positions()) {
            selReal.add(adapter.toPlotPos(pState.activeSelection().sublevelId(), coord));
            ProxyCluster c = room.clusters().get(pState.activeSelection().sublevelId());
            if (c != null) {
                selProxy.add(adapter.toPlotPos(proxyHostId, c.mapper().toProxy(coord)));
            }
        }

        List<BlockPos> invReal = new ArrayList<>();
        List<BlockPos> invProxy = new ArrayList<>();
        if (room.overlays().contains(OverlayFlag.SUPPORT_CHECK)) {
            for (SublevelCoord sc : room.findInvalidSupportBlocks(adapter)) {
                invReal.add(adapter.toPlotPos(sc.sublevelId(), sc.pos()));
                ProxyCluster c = room.clusters().get(sc.sublevelId());
                if (c != null) {
                    invProxy.add(adapter.toPlotPos(proxyHostId, c.mapper().toProxy(sc.pos())));
                }
            }
        }

        // Milestone 4: Super Glue + Orphan overlay, Belt/Chain connectors, CoM & BOM telemetry
        Map<IntVec3, BlockData> rootBlocks = adapter.snapshotNonAirBlocks(room.rootTargetId());
        IntBounds realPlotBounds = adapter.toPlotBounds(room.rootTargetId(), root.realBounds());
        List<BlockPos> orphanReal = new ArrayList<>();
        List<BlockPos> orphanProxy = new ArrayList<>();
        List<BlockPos> glueProxyMins = new ArrayList<>();
        List<BlockPos> glueProxyMaxs = new ArrayList<>();
        if (room.overlays().contains(OverlayFlag.GLUE_ORPHANS)) {
            List<IntBounds> plotGlueBoxes = new ArrayList<>();
            plotGlueBoxes.addAll(io.github.exotria.cutaway.mc.compat.simulated.SimulatedCompat.collectHoneyGlueBoxes(level, realPlotBounds));
            plotGlueBoxes.addAll(CreateCompat.collectSuperGlueBoxes(level, realPlotBounds));
            List<IntBounds> localGlueBoxes = new ArrayList<>(plotGlueBoxes.size());
            for (IntBounds gb : plotGlueBoxes) {
                IntBounds localGb = new IntBounds(
                    adapter.toLocalPos(room.rootTargetId(), SableSublevelAdapter.toBlockPos(gb.min())),
                    adapter.toLocalPos(room.rootTargetId(), SableSublevelAdapter.toBlockPos(gb.max()))
                );
                localGlueBoxes.add(localGb);
                IntBounds scaledWorld = adapter.toWorldBounds(proxyHostId, mapper.computeExpandedBounds(localGb));
                glueProxyMins.add(SableSublevelAdapter.toBlockPos(scaledWorld.min()));
                glueProxyMaxs.add(SableSublevelAdapter.toBlockPos(scaledWorld.max()));
            }
            OrphanAndGlueAnalyzer.AnalysisResult oa = OrphanAndGlueAnalyzer.analyze(rootBlocks.keySet(), localGlueBoxes);
            for (IntVec3 o : oa.orphanBlocks()) {
                orphanReal.add(adapter.toPlotPos(room.rootTargetId(), o));
                orphanProxy.add(adapter.toPlotPos(proxyHostId, mapper.toProxy(o)));
            }
        }

        List<BlockPos> connStarts = new ArrayList<>();
        List<BlockPos> connEnds = new ArrayList<>();
        if (room.overlays().contains(OverlayFlag.CONNECTORS)) {
            for (CreateCompat.ConnectorPair pair : CreateCompat.collectBeltConnectors(level, realPlotBounds)) {
                IntVec3 localStart = adapter.toLocalPos(room.rootTargetId(), pair.start());
                IntVec3 localEnd = adapter.toLocalPos(room.rootTargetId(), pair.end());
                connStarts.add(adapter.toWorldBlockPos(proxyHostId, mapper.toProxy(localStart)));
                connEnds.add(adapter.toWorldBlockPos(proxyHostId, mapper.toProxy(localEnd)));
            }
        }

        TelemetryCalculator.TelemetryReport telemetry = TelemetryCalculator.compute(
            rootBlocks, pState.activeSelection().positions()
        );
        IntVec3 comFloorReal = new IntVec3(
            (int) Math.floor(telemetry.centerOfMass().x()),
            (int) Math.floor(telemetry.centerOfMass().y()),
            (int) Math.floor(telemetry.centerOfMass().z())
        );
        IntVec3 comFloorProxy = mapper.toProxy(comFloorReal);
        net.minecraft.world.phys.Vec3 comRealWorld = adapter.toWorldPos(
            room.rootTargetId(),
            telemetry.centerOfMass().x(),
            telemetry.centerOfMass().y(),
            telemetry.centerOfMass().z()
        );
        net.minecraft.world.phys.Vec3 comProxyWorld = adapter.toWorldPos(
            proxyHostId,
            comFloorProxy.x() + 0.5,
            comFloorProxy.y() + 0.5,
            comFloorProxy.z() + 0.5
        );
        List<String> bomLines = new ArrayList<>();
        int bomLimit = Math.min(4, telemetry.selectionBom().size());
        for (int i = 0; i < bomLimit; i++) {
            TelemetryCalculator.BomEntry be = telemetry.selectionBom().get(i);
            String shortId = be.blockId().contains(":") ? be.blockId().substring(be.blockId().indexOf(':') + 1) : be.blockId();
            bomLines.add(be.count() + "x " + shortId);
        }

        List<RoomSnapshotPayload.TimelineRow> rows = new ArrayList<>();
        for (TimelineEntry e : room.timeline().entriesNewestFirst()) {
            TimelineEntry.VisualHint vh = e.visualHint();
            BlockPos deltaOrPivot = "TRANSLATE".equals(vh.opType())
                ? SableSublevelAdapter.toBlockPos(vh.translationDelta())
                : (vh.pivot() != null ? adapter.toWorldBlockPos(proxyHostId, mapper.toProxy(vh.pivot())) : BlockPos.ZERO);
            int axisOrd = vh.rotationAxis() != null ? vh.rotationAxis().ordinal() : 1;

            List<BlockPos> footprintProxy = new ArrayList<>();
            int cap = 0;
            for (SublevelCoord sc : e.footprint().keySet()) {
                if (++cap > 256) break;
                ProxyCluster c = room.clusters().get(sc.sublevelId());
                if (c != null) {
                    footprintProxy.add(adapter.toWorldBlockPos(proxyHostId, c.mapper().toProxy(sc.pos())));
                }
            }

            rows.add(new RoomSnapshotPayload.TimelineRow(
                e.entryId(),
                e.kind().name(),
                e.state().name(),
                e.actorName(),
                e.actorColor(),
                e.summary(),
                e.lastRevertedByName() == null ? "" : e.lastRevertedByName(),
                room.timeline().canRevert(e, adapter),
                room.timeline().canRedo(e, adapter),
                vh.opType(),
                deltaOrPivot,
                axisOrd,
                vh.quarterTurns(),
                footprintProxy
            ));
        }

        List<BlockPos> seamPlaneMins = new ArrayList<>();
        List<BlockPos> seamPlaneMaxs = new ArrayList<>();
        IntBounds expBounds = root.expandedProxyBounds();
        for (Axis3D axis : Axis3D.values()) {
            for (io.github.exotria.cutaway.core.math.Seam seam : mapper.seams(axis)) {
                int cut = seam.cutIndex();
                int gap = seam.gapSize();
                if (gap <= 0) continue;
                int beforeProxy = mapper.toProxy(new IntVec3(
                    axis == Axis3D.X ? cut - 1 : 0,
                    axis == Axis3D.Y ? cut - 1 : 0,
                    axis == Axis3D.Z ? cut - 1 : 0
                )).get(axis);
                int atCutProxy = mapper.toProxy(new IntVec3(
                    axis == Axis3D.X ? cut : 0,
                    axis == Axis3D.Y ? cut : 0,
                    axis == Axis3D.Z ? cut : 0
                )).get(axis);
                int gapStart = beforeProxy + 1;
                int gapEnd = atCutProxy - 1;
                if (gapStart > gapEnd) {
                    gapStart = beforeProxy;
                    gapEnd = atCutProxy;
                }
                IntVec3 slabMin = new IntVec3(
                    axis == Axis3D.X ? gapStart : expBounds.min().x(),
                    axis == Axis3D.Y ? gapStart : expBounds.min().y(),
                    axis == Axis3D.Z ? gapStart : expBounds.min().z()
                );
                IntVec3 slabMax = new IntVec3(
                    axis == Axis3D.X ? gapEnd : expBounds.max().x(),
                    axis == Axis3D.Y ? gapEnd : expBounds.max().y(),
                    axis == Axis3D.Z ? gapEnd : expBounds.max().z()
                );
                IntBounds worldSlab = adapter.toWorldBounds(proxyHostId, new IntBounds(slabMin, slabMax));
                seamPlaneMins.add(SableSublevelAdapter.toBlockPos(worldSlab.min()));
                seamPlaneMaxs.add(SableSublevelAdapter.toBlockPos(worldSlab.max()));
            }
        }

        IntBounds proxyWorldBounds = adapter.toWorldBounds(proxyHostId, expBounds);
        return new RoomSnapshotPayload(
            openScreen,
            true,
            room.state().name(),
            viewLabel,
            room.tickMode().name(),
            stride.x(), stride.y(), stride.z(),
            seamCount,
            overlayMask,
            pState.selectionColor(),
            pState.draftingFloorY() != null,
            pState.draftingFloorY() != null ? pState.draftingFloorY() : proxyWorldBounds.min().y(),
            pState.ceilingClipOffset() != null,
            pState.ceilingClipOffset() != null ? pState.ceilingClipOffset() : 4,
            pState.viewFilter().name(),
            pState.dimUnselected(),
            pState.useHingePivot(),
            pState.symmetryPlane() != null,
            SableSublevelAdapter.toBlockPos(proxyWorldBounds.min()),
            SableSublevelAdapter.toBlockPos(proxyWorldBounds.max()),
            selReal, selProxy,
            invReal, invProxy,
            orphanReal, orphanProxy,
            glueProxyMins, glueProxyMaxs,
            connStarts, connEnds,
            seamPlaneMins, seamPlaneMaxs,
            comRealWorld.x, comRealWorld.y, comRealWorld.z,
            comProxyWorld.x, comProxyWorld.y, comProxyWorld.z,
            telemetry.totalMass(), telemetry.estimatedLift(),
            bomLines,
            rows
        );
    }

    @Nullable
    private CutawayRoom primaryRoom() {
        return roomsById.isEmpty() ? null : roomsById.values().iterator().next();
    }

    public boolean shiftProxyRoom(ServerPlayer player, int dx, int dy, int dz) {
        CutawayRoom room = primaryRoom();
        if (room == null) {
            player.displayClientMessage(Component.translatable("cutaway.message.no_active_room"), true);
            return false;
        }
        room.touchActivity(level.getGameTime());
        io.github.exotria.cutaway.core.adapter.SublevelPose current = adapter.getPose(room.proxyHostSublevelId());
        io.github.exotria.cutaway.core.adapter.SublevelPose next = current.translate(dx, dy, dz);
        IntBounds candidateBounds = room.rootCluster().expandedProxyBounds().translate(new IntVec3(
            (int) Math.floor(next.x()),
            (int) Math.floor(next.y()),
            (int) Math.floor(next.z())
        ));
        boolean obstructed = adapter.isWorldBoundsObstructed(candidateBounds, room.proxyHostSublevelId());
        adapter.setPose(room.proxyHostSublevelId(), next);
        broadcastSnapshot(room);
        String msg = "Moved proxy (" + (dx >= 0 ? "+" : "") + dx + ", " + (dy >= 0 ? "+" : "") + dy + ", "
            + (dz >= 0 ? "+" : "") + dz + ")" + (obstructed ? " [Warning: overlaps terrain/sublevel]" : "");
        player.displayClientMessage(Component.literal(msg), true);
        return true;
    }

    public boolean autoRelocateProxyRoom(ServerPlayer player) {
        CutawayRoom room = primaryRoom();
        if (room == null) {
            player.displayClientMessage(Component.translatable("cutaway.message.no_active_room"), true);
            return false;
        }
        room.touchActivity(level.getGameTime());
        io.github.exotria.cutaway.core.adapter.SublevelPose realPose = adapter.getPose(room.rootTargetId());
        IntVec3 realOrigin = new IntVec3(
            (int) Math.floor(realPose.x()),
            (int) Math.floor(realPose.y()),
            (int) Math.floor(realPose.z())
        );
        io.github.exotria.cutaway.core.math.TerrainClearanceSolver.ClearanceResult res =
            io.github.exotria.cutaway.core.math.TerrainClearanceSolver.findOpenSpace(
                realOrigin,
                room.rootCluster().expandedProxyBounds(),
                room.rootCluster().realBounds(),
                bounds -> adapter.isWorldBoundsObstructed(bounds, room.proxyHostSublevelId()),
                32
            );
        io.github.exotria.cutaway.core.adapter.SublevelPose next = realPose.leveledCardinal(
            realOrigin.x() + res.nudgeOffset().x(),
            realOrigin.y() + res.nudgeOffset().y(),
            realOrigin.z() + res.nudgeOffset().z()
        );
        adapter.setPose(room.proxyHostSublevelId(), next);
        broadcastSnapshot(room);
        String msg = res.isAllowed()
            ? "Relocated proxy to clear open space (" + res.nudgeOffset().x() + ", " + res.nudgeOffset().y() + ", " + res.nudgeOffset().z() + ")."
            : "No fully clear space nearby; moved to best available spot.";
        player.displayClientMessage(Component.literal(msg), true);
        return true;
    }

    public int switchViewMode(ServerPlayer player, ViewMode mode) {
        int updated = 0;
        for (CutawayRoom room : roomsById.values()) {
            CutawayRoom.SeamChangeResult res = room.switchViewMode(mode, level.getGameTime(), adapter);
            if (res.success()) {
                applyProxyWritesToMinecraft(room, res.writtenProxyPositions());
                applyProxyWritesToMinecraft(room, res.clearedProxyPositions());
                broadcastSnapshot(room);
                updated++;
            } else {
                player.displayClientMessage(Component.literal(res.message()), true);
            }
        }
        return updated;
    }

    public int collapseAtPos(ServerPlayer player, BlockPos pos) {
        ServerSubLevel sub = adapter.findSubLevelContaining(pos);
        if (sub != null) {
            CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
            if (room == null) {
                room = roomsByProxyHost.get(sub.getUniqueId());
            }
            if (room != null) {
                ViewPreset preset = room.collapse(adapter, false);
                unregisterRoom(room, preset);
                CutawayNetworking.sendToPlayer(player, RoomSnapshotPayload.empty(false));
                return 1;
            }
        }
        return collapseNearestOrAll(player, false);
    }

    public int collapseNearestOrAll(ServerPlayer player, boolean all) {
        List<CutawayRoom> targets = new ArrayList<>(roomsById.values());
        int count = 0;
        for (CutawayRoom room : targets) {
            ViewPreset preset = room.collapse(adapter, false);
            unregisterRoom(room, preset);
            count++;
            if (!all) break;
        }
        if (count > 0) {
            CutawayNetworking.sendToPlayer(player, RoomSnapshotPayload.empty(false));
        }
        return count;
    }

    public void sendStatusSummary(ServerPlayer player) {
        CutawayRoom first = primaryRoom();
        if (first == null) {
            player.displayClientMessage(Component.translatable("cutaway.message.no_active_room"), true);
            return;
        }
        ProxyCluster root = first.rootCluster();
        player.displayClientMessage(
            Component.literal("Cutaway Room [" + first.state() + "] Stride=" + root.mapper().baseStride()
                + " | Timeline=" + first.timeline().entriesNewestFirst().size()),
            true
        );
    }

    public void onRealBlockChanged(BlockPos realPos, BlockState newState) {
        if (roomsByTargetSublevel.isEmpty() || SilentRemovalGuard.isInternalProxySyncActive()) {
            return;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(realPos);
        if (sub == null) return;
        CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
        if (room == null) return;

        IntVec3 coord = adapter.toLocalPos(sub.getUniqueId(), realPos);
        if (!SilentRemovalGuard.isSilentTransformActive()) {
            room.timeline().recordManualEdit(
                new UUID(0L, 0L),
                "Direct Edit",
                0xCCCCCC,
                System.currentTimeMillis(),
                "Direct block change at " + realPos.toShortString(),
                List.of(new SublevelCoord(sub.getUniqueId(), coord))
            );
        }
        syncRealCoordsToProxy(room, List.of(new SublevelCoord(sub.getUniqueId(), coord)));
        broadcastSnapshot(room);
    }

    public void onRealBlockVisualUpdated(BlockPos realPos) {
        if (roomsByTargetSublevel.isEmpty() || SilentRemovalGuard.isInternalProxySyncActive()) {
            return;
        }
        ServerSubLevel sub = adapter.findSubLevelContaining(realPos);
        if (sub == null) return;
        CutawayRoom room = roomsByTargetSublevel.get(sub.getUniqueId());
        if (room == null) return;

        ProxyCluster cluster = room.clusters().get(sub.getUniqueId());
        if (cluster == null) return;
        IntVec3 localReal = adapter.toLocalPos(sub.getUniqueId(), realPos);
        IntVec3 proxyVec = cluster.mapper().toProxy(localReal);
        BlockPos proxyPos = adapter.toPlotPos(room.proxyHostSublevelId(), proxyVec);
        if (level.getBlockEntity(proxyPos) instanceof ProxyBlockEntity proxyBe) {
            proxyBe.setTarget(sub.getUniqueId(), realPos, level.getBlockState(realPos));
        }
    }

    private void syncRealCoordsToProxy(CutawayRoom room, Collection<SublevelCoord> realCoords) {
        List<CutawayRoom.ProxyWrite> writes = new ArrayList<>(realCoords.size());
        for (SublevelCoord sc : realCoords) {
            ProxyCluster cluster = room.clusters().get(sc.sublevelId());
            if (cluster == null) continue;
            IntVec3 proxyPos = cluster.mapper().toProxy(sc.pos());
            BlockPos realBlockPos = adapter.toPlotPos(sc.sublevelId(), sc.pos());
            BlockState live = level.getBlockState(realBlockPos);
            writes.add(new CutawayRoom.ProxyWrite(
                proxyPos,
                sc.sublevelId(),
                sc.pos(),
                adapter.toBlockData(realBlockPos, live)
            ));
        }
        applyProxyWritesToMinecraft(room, writes);
    }

    private void applyProxyWritesToMinecraft(CutawayRoom room, List<CutawayRoom.ProxyWrite> writes) {
        if (writes.isEmpty()) return;
        UUID proxyHostId = room.proxyHostSublevelId();
        ServerSubLevel proxySub = adapter.getSubLevel(proxyHostId);
        if (proxySub == null || proxySub.isRemoved()) return;

        SilentRemovalGuard.runInternalProxySync(() -> {
            BlockState proxyBlockState = CutawayRegistries.PROXY_BLOCK.get().defaultBlockState();
            for (CutawayRoom.ProxyWrite write : writes) {
                BlockPos proxyPos = adapter.toPlotPos(proxyHostId, write.proxyPos());
                adapter.ensurePlotChunkLoaded(proxySub, proxyPos);
                if (write.state().air()) {
                    if (adapter.isProxyAnchorPos(proxyHostId, proxyPos)) {
                        continue;
                    }
                    level.removeBlockEntity(proxyPos);
                    level.setBlock(proxyPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
                } else {
                    adapter.relocateProxyAnchorIfNeeded(proxyHostId, proxyPos);
                    level.setBlock(proxyPos, proxyBlockState, Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_CLIENTS);
                    if (level.getBlockEntity(proxyPos) instanceof ProxyBlockEntity proxyBe) {
                        BlockPos realPos = adapter.toPlotPos(write.targetSublevelId(), write.targetLocalPos());
                        BlockState realState = level.getBlockState(realPos);
                        proxyBe.setTarget(write.targetSublevelId(), realPos, realState.isAir() ? adapter.fromBlockData(write.state()) : realState);
                    }
                }
            }
        });
        proxySub.getPlot().updateBoundingBox();
        proxySub.updateBoundingBox();
    }

    private void registerRoom(CutawayRoom room) {
        roomsById.put(room.roomId(), room);
        roomsByProxyHost.put(room.proxyHostSublevelId(), room);
        for (UUID subId : room.frozenSublevels()) {
            roomsByTargetSublevel.put(subId, room);
        }
        CutawaySavedData.get(level).markRoomOpened(room.proxyHostSublevelId(), room.frozenSublevels());
        broadcastRoomBeacons();
    }

    private void unregisterRoom(CutawayRoom room, ViewPreset preset) {
        roomsById.remove(room.roomId());
        roomsByProxyHost.remove(room.proxyHostSublevelId());
        for (UUID subId : room.frozenSublevels()) {
            roomsByTargetSublevel.remove(subId);
        }
        CutawaySavedData.get(level).markRoomClosed(room.proxyHostSublevelId(), room.frozenSublevels(), preset);
        broadcastRoomBeacons();
    }

    private static Direction3D toDirection3D(Direction dir) {
        return switch (dir) {
            case NORTH -> Direction3D.NORTH;
            case SOUTH -> Direction3D.SOUTH;
            case WEST -> Direction3D.WEST;
            case EAST -> Direction3D.EAST;
            case UP -> Direction3D.UP;
            case DOWN -> Direction3D.DOWN;
        };
    }
}
