package io.github.exotria.cutaway.core.room;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.ISublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.CoordinateMapper;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.TerrainClearanceSolver;
import io.github.exotria.cutaway.core.math.ViewMode;
import io.github.exotria.cutaway.core.timeline.EditTimeline;
import io.github.exotria.cutaway.core.timeline.SublevelCoord;
import io.github.exotria.cutaway.core.transform.ConflictLockManager;
import io.github.exotria.cutaway.core.transform.TransformEngine;
import io.github.exotria.cutaway.core.transform.TransformOp;
import io.github.exotria.cutaway.core.transform.TransformResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ownerless multiplayer room coordinating a single shared, level (0 pitch/roll) ProxyView,
 * tick-budgeted async opening/closing, seam/stride changes with terrain clearance, unified
 * EditTimeline, conflict locking, chunk-unload guarding, and clean idle auto-collapse.
 */
public final class CutawayRoom {

    private static final int[] PLAYER_PALETTE = new int[] {
        0x3BA7FF, 0xFFB83B, 0x5CE67A, 0xFF5C8A, 0xB37BFF, 0x4CE6E6
    };

    public record ProxyWrite(IntVec3 proxyPos, UUID targetSublevelId, IntVec3 targetLocalPos, BlockData state) {}

    public record SeamChangeResult(
        boolean success,
        String message,
        TerrainClearanceSolver.Status clearanceStatus,
        IntVec3 nudgeOffset,
        List<ProxyWrite> clearedProxyPositions,
        List<ProxyWrite> writtenProxyPositions
    ) {}

    private final UUID roomId;
    private final UUID rootTargetId;
    private final UUID proxyHostSublevelId;
    private final int blocksPerTickBudget;
    private final int maxNudgeDistance;

    private final Map<UUID, ProxyCluster> clusters = new LinkedHashMap<>();
    private final Set<UUID> frozenSublevels = new LinkedHashSet<>();
    private final Map<UUID, PlayerRoomState> players = new LinkedHashMap<>();
    private final EnumSet<OverlayFlag> overlays = EnumSet.of(OverlayFlag.SUPPORT_CHECK);

    private final EditTimeline timeline;
    private final ConflictLockManager lockManager = new ConflictLockManager();

    private final Deque<ProxyWrite> pendingOpenQueue = new ArrayDeque<>();
    private int totalOpenWork = 0;

    private RoomState state = RoomState.OPENING;
    private TickMode tickMode = TickMode.PAUSED;
    private int pendingStepTicks = 0;
    private long lastActivityTick;

    private CutawayRoom(
        UUID roomId,
        UUID rootTargetId,
        UUID proxyHostSublevelId,
        int maxTimelineEntries,
        int blocksPerTickBudget,
        int maxNudgeDistance,
        long currentTick
    ) {
        this.roomId = roomId;
        this.rootTargetId = rootTargetId;
        this.proxyHostSublevelId = proxyHostSublevelId;
        this.timeline = new EditTimeline(maxTimelineEntries);
        this.blocksPerTickBudget = Math.max(1, blocksPerTickBudget);
        this.maxNudgeDistance = Math.max(1, maxNudgeDistance);
        this.lastActivityTick = currentTick;
    }

    /**
     * Opens a new ownerless CutawayRoom on {@code rootTargetId}, recursively freezing attached
     * child sub-levels, suppressing Sable's connectivity splitter, acquiring chunk tickets,
     * spawning a level (0 pitch/roll) ProxyView host sub-level adjacent to the target, and
     * queuing tick-budgeted async projection work.
     */
    public static CutawayRoom open(
        UUID rootTargetId,
        ViewMode initialMode,
        int maxVolumeBlocks,
        int maxTimelineEntries,
        int blocksPerTickBudget,
        int maxNudgeDistance,
        long currentTick,
        ISublevelAdapter adapter
    ) {
        if (!adapter.exists(rootTargetId)) {
            throw new IllegalArgumentException("Target sublevel does not exist: " + rootTargetId);
        }
        IntBounds rootBounds = adapter.getLocalBounds(rootTargetId)
            .orElseThrow(() -> new IllegalStateException("Target sublevel is empty: " + rootTargetId));

        Map<IntVec3, BlockData> rootBlocks = adapter.snapshotNonAirBlocks(rootTargetId);
        if (rootBlocks.size() > maxVolumeBlocks) {
            throw new IllegalStateException(
                "Target sublevel exceeds configurable volume cap (" + rootBlocks.size() + " > " + maxVolumeBlocks + ")."
            );
        }

        // Compute level (0 pitch/roll, snapped cardinal yaw) spawn pose in the nearest wide-open space
        SublevelPose realPose = adapter.getPose(rootTargetId);
        CoordinateMapper initialMapper = CoordinateMapper.of(IntVec3.ZERO, initialMode);
        IntBounds expanded = initialMapper.computeExpandedBounds(rootBounds);
        IntVec3 realOrigin = new IntVec3(
            (int) Math.floor(realPose.x()),
            (int) Math.floor(realPose.y()),
            (int) Math.floor(realPose.z())
        );
        TerrainClearanceSolver.ClearanceResult clearance = TerrainClearanceSolver.findOpenSpace(
            realOrigin,
            expanded,
            rootBounds,
            bounds -> adapter.isWorldBoundsObstructed(bounds, null),
            Math.max(24, maxNudgeDistance * 4)
        );
        SublevelPose finalPose = realPose.leveledCardinal(
            realOrigin.x() + clearance.nudgeOffset().x(),
            realOrigin.y() + clearance.nudgeOffset().y(),
            realOrigin.z() + clearance.nudgeOffset().z()
        );

        UUID proxyHostId = adapter.createProxyHostSublevel(finalPose, "cutaway_proxy_" + rootTargetId.toString().substring(0, 8));
        CutawayRoom room = new CutawayRoom(
            UUID.randomUUID(),
            rootTargetId,
            proxyHostId,
            maxTimelineEntries,
            blocksPerTickBudget,
            maxNudgeDistance,
            currentTick
        );

        // Recursively freeze root + attached child sub-levels and suppress Sable splitting
        List<UUID> hierarchy = new ArrayList<>();
        collectHierarchy(rootTargetId, adapter, hierarchy, new LinkedHashSet<>());

        int clusterCursorX = 0;
        for (UUID subId : hierarchy) {
            adapter.setPhysicsFrozen(subId, true);
            adapter.setSplittingSuppressed(subId, true);
            room.frozenSublevels.add(subId);

            boolean isRoot = subId.equals(rootTargetId);
            IntBounds subBounds;
            Map<IntVec3, BlockData> blocks;
            if (isRoot) {
                subBounds = rootBounds;
                blocks = rootBlocks;
            } else {
                Optional<IntBounds> bOpt = adapter.getLocalBounds(subId);
                if (bOpt.isEmpty()) continue;
                subBounds = bOpt.get();
                blocks = adapter.snapshotNonAirBlocks(subId);
            }
            adapter.acquireLoadingTickets(subId, subBounds);

            CoordinateMapper mapper = CoordinateMapper.of(new IntVec3(clusterCursorX, 0, 0), initialMode);
            ProxyCluster cluster = new ProxyCluster(subId, mapper, subBounds);
            room.clusters.put(subId, cluster);

            for (Map.Entry<IntVec3, BlockData> entry : blocks.entrySet()) {
                IntVec3 proxyPos = mapper.toProxy(entry.getKey());
                room.pendingOpenQueue.addLast(new ProxyWrite(proxyPos, subId, entry.getKey(), entry.getValue()));
            }
            clusterCursorX += cluster.expandedProxyBounds().sizeX() + 4;
        }

        adapter.setSplittingSuppressed(proxyHostId, true);
        adapter.acquireLoadingTickets(proxyHostId, expanded);
        room.totalOpenWork = room.pendingOpenQueue.size();
        if (room.totalOpenWork == 0) {
            room.state = RoomState.ACTIVE;
        }
        return room;
    }

    private static void collectHierarchy(UUID id, ISublevelAdapter adapter, List<UUID> out, Set<UUID> visited) {
        if (!visited.add(id)) return;
        out.add(id);
        for (UUID child : adapter.getAttachedChildSublevels(id)) {
            if (adapter.exists(child)) {
                collectHierarchy(child, adapter, out, visited);
            }
        }
    }

    public UUID roomId() { return roomId; }
    public UUID rootTargetId() { return rootTargetId; }
    public UUID proxyHostSublevelId() { return proxyHostSublevelId; }
    public RoomState state() { return state; }
    public TickMode tickMode() { return tickMode; }
    public EditTimeline timeline() { return timeline; }
    public ConflictLockManager lockManager() { return lockManager; }
    public Map<UUID, ProxyCluster> clusters() { return Collections.unmodifiableMap(clusters); }
    public Set<UUID> frozenSublevels() { return Collections.unmodifiableSet(frozenSublevels); }
    public Set<OverlayFlag> overlays() { return Collections.unmodifiableSet(overlays); }
    public long lastActivityTick() { return lastActivityTick; }

    public ProxyCluster rootCluster() {
        return clusters.get(rootTargetId);
    }

    public float openProgress() {
        if (state != RoomState.OPENING || totalOpenWork == 0) {
            return 1.0f;
        }
        int done = totalOpenWork - pendingOpenQueue.size();
        return Math.min(1.0f, Math.max(0.0f, (float) done / (float) totalOpenWork));
    }

    public boolean isEditable() {
        return state == RoomState.ACTIVE;
    }

    public void touchActivity(long currentTick) {
        this.lastActivityTick = currentTick;
    }

    public PlayerRoomState joinOrGetPlayer(UUID playerUuid, String playerName, long currentTick) {
        touchActivity(currentTick);
        return players.computeIfAbsent(playerUuid, id -> {
            int color = PLAYER_PALETTE[players.size() % PLAYER_PALETTE.length];
            return new PlayerRoomState(id, playerName, color, rootTargetId);
        });
    }

    public void removePlayer(UUID playerUuid) {
        players.remove(playerUuid);
        lockManager.releaseForActor(playerUuid);
    }

    public boolean hasPlayer(UUID playerUuid) {
        return players.containsKey(playerUuid);
    }

    public Collection<PlayerRoomState> players() {
        return Collections.unmodifiableCollection(players.values());
    }

    public void toggleOverlay(OverlayFlag flag) {
        if (!overlays.remove(flag)) {
            overlays.add(flag);
        }
    }

    /**
     * Advances one server tick: processes budgeted async OPENING work, verifies chunk-unload
     * safety, advances stepping ticks, and prunes expired conflict locks.
     *
     * @return batch of proxy writes executed this tick (for compact custom batch networking)
     */
    public List<ProxyWrite> tick(long currentTick, ISublevelAdapter adapter) {
        lockManager.pruneExpired(currentTick);

        if (state == RoomState.CLOSED) {
            return List.of();
        }

        // Chunk-unload split protection (Design Doc Section 2C)
        ProxyCluster root = rootCluster();
        if (root != null) {
            boolean realLoaded = adapter.areChunksLoaded(rootTargetId, root.realBounds());
            boolean proxyLoaded = adapter.areChunksLoaded(proxyHostSublevelId, root.expandedProxyBounds());
            if (!realLoaded || !proxyLoaded) {
                if (state == RoomState.ACTIVE) {
                    state = RoomState.PAUSED_UNLOADED;
                }
                return List.of();
            } else if (state == RoomState.PAUSED_UNLOADED) {
                state = RoomState.ACTIVE;
            }
        }

        if (state == RoomState.OPENING) {
            List<ProxyWrite> batch = new ArrayList<>(Math.min(blocksPerTickBudget, pendingOpenQueue.size()));
            for (int i = 0; i < blocksPerTickBudget && !pendingOpenQueue.isEmpty(); i++) {
                ProxyWrite write = pendingOpenQueue.removeFirst();
                adapter.setBlockSilent(proxyHostSublevelId, write.proxyPos(), write.state());
                batch.add(write);
            }
            if (!batch.isEmpty()) {
                List<IntVec3> positions = batch.stream().map(ProxyWrite::proxyPos).toList();
                adapter.triggerPostTransformSync(proxyHostSublevelId, positions);
            }
            if (pendingOpenQueue.isEmpty()) {
                state = RoomState.ACTIVE;
            }
            return batch;
        }

        if (state == RoomState.ACTIVE && tickMode == TickMode.STEPPING) {
            if (pendingStepTicks > 0) {
                pendingStepTicks--;
                if (pendingStepTicks == 0) {
                    tickMode = TickMode.PAUSED;
                }
            }
        }

        return List.of();
    }

    /**
     * Cancels an in-progress OPENING transition cleanly and collapses the room immediately.
     */
    public ViewPreset cancelOpening(ISublevelAdapter adapter) {
        pendingOpenQueue.clear();
        return collapse(adapter, false);
    }

    /**
     * Executes a step of +1t or +10t (or Live Tick) under locked physics, inserting a Tick Barrier
     * into the room timeline so earlier Survival snapshots cannot dupe items.
     */
    public boolean stepTicks(int ticks, UUID actorUuid, String actorName, int actorColor, long currentTick, long timestampMs) {
        if (!isEditable() || ticks <= 0) {
            return false;
        }
        touchActivity(currentTick);
        this.tickMode = TickMode.STEPPING;
        this.pendingStepTicks += ticks;
        timeline.recordTickBarrier(actorUuid, actorName, actorColor, timestampMs, "Tick Step (+" + ticks + "t)");
        return true;
    }

    public boolean setLiveLockedTick(boolean enabled, UUID actorUuid, String actorName, int actorColor, long currentTick, long timestampMs) {
        if (!isEditable()) {
            return false;
        }
        touchActivity(currentTick);
        this.tickMode = enabled ? TickMode.LIVE_LOCKED_PHYSICS : TickMode.PAUSED;
        this.pendingStepTicks = 0;
        if (enabled) {
            timeline.recordTickBarrier(actorUuid, actorName, actorColor, timestampMs, "Live Tick (Locked Physics)");
        }
        return true;
    }

    /**
     * Widens a seam on the root cluster after checking terrain and real-target clearance
     * (auto-nudging the ProxyView first, or aborting cleanly if boxed in).
     */
    public SeamChangeResult widenSeam(Axis3D axis, int cutIndex, int delta, long currentTick, ISublevelAdapter adapter) {
        return widenSeam(axis, cutIndex, delta, false, currentTick, adapter);
    }

    public SeamChangeResult widenSeam(
        Axis3D axis,
        int cutIndex,
        int delta,
        boolean pushNegativeSide,
        long currentTick,
        ISublevelAdapter adapter
    ) {
        if (!isEditable()) {
            return new SeamChangeResult(false, "Room is not active.", TerrainClearanceSolver.Status.BLOCKED, IntVec3.ZERO, List.of(), List.of());
        }
        touchActivity(currentTick);
        ProxyCluster cluster = rootCluster();
        CoordinateMapper candidate = cluster.mapper().widenSeam(axis, cutIndex, delta);
        if (pushNegativeSide) {
            IntVec3 o = candidate.proxyOrigin();
            candidate = candidate.withProxyOrigin(new IntVec3(
                axis == Axis3D.X ? o.x() - delta : o.x(),
                axis == Axis3D.Y ? o.y() - delta : o.y(),
                axis == Axis3D.Z ? o.z() - delta : o.z()
            ));
        }
        return applyMapperChange(cluster, candidate, adapter, "Widened seam on " + axis + " at " + cutIndex);
    }

    public SeamChangeResult reduceSeam(Axis3D axis, int cutIndex, int delta, long currentTick, ISublevelAdapter adapter) {
        return reduceSeam(axis, cutIndex, delta, false, currentTick, adapter);
    }

    public SeamChangeResult reduceSeam(
        Axis3D axis,
        int cutIndex,
        int delta,
        boolean pullNegativeSide,
        long currentTick,
        ISublevelAdapter adapter
    ) {
        if (!isEditable()) {
            return new SeamChangeResult(false, "Room is not active.", TerrainClearanceSolver.Status.BLOCKED, IntVec3.ZERO, List.of(), List.of());
        }
        touchActivity(currentTick);
        ProxyCluster cluster = rootCluster();
        Optional<CoordinateMapper> candidateOpt = cluster.mapper().reduceSeam(axis, cutIndex, delta);
        if (candidateOpt.isEmpty()) {
            return new SeamChangeResult(false, "No open seam to reduce.", TerrainClearanceSolver.Status.CLEAR, IntVec3.ZERO, List.of(), List.of());
        }
        CoordinateMapper candidate = candidateOpt.get();
        if (pullNegativeSide) {
            IntVec3 o = candidate.proxyOrigin();
            candidate = candidate.withProxyOrigin(new IntVec3(
                axis == Axis3D.X ? o.x() + delta : o.x(),
                axis == Axis3D.Y ? o.y() + delta : o.y(),
                axis == Axis3D.Z ? o.z() + delta : o.z()
            ));
        }
        return applyMapperChange(cluster, candidate, adapter, "Reduced seam on " + axis + " at " + cutIndex);
    }

    public SeamChangeResult switchViewMode(ViewMode mode, long currentTick, ISublevelAdapter adapter) {
        if (!isEditable()) {
            return new SeamChangeResult(false, "Room is not active.", TerrainClearanceSolver.Status.BLOCKED, IntVec3.ZERO, List.of(), List.of());
        }
        touchActivity(currentTick);
        ProxyCluster cluster = rootCluster();
        CoordinateMapper candidate = cluster.mapper().withViewMode(mode);
        return applyMapperChange(cluster, candidate, adapter, "Switched view mode to " + mode);
    }

    public SeamChangeResult resetAllSeams(long currentTick, ISublevelAdapter adapter) {
        if (!isEditable()) {
            return new SeamChangeResult(false, "Room is not active.", TerrainClearanceSolver.Status.BLOCKED, IntVec3.ZERO, List.of(), List.of());
        }
        touchActivity(currentTick);
        ProxyCluster cluster = rootCluster();
        return applyMapperChange(cluster, cluster.mapper().resetAllSeams().withProxyOrigin(IntVec3.ZERO), adapter, "Reset all seams.");
    }

    private SeamChangeResult applyMapperChange(
        ProxyCluster cluster,
        CoordinateMapper newMapper,
        ISublevelAdapter adapter,
        String okMessage
    ) {
        SublevelPose proxyPose = adapter.getPose(proxyHostSublevelId);
        IntBounds expandedLocal = newMapper.computeExpandedBounds(cluster.realBounds());
        IntBounds expandedWorld = expandedLocal.translate(new IntVec3(
            (int) Math.floor(proxyPose.x()),
            (int) Math.floor(proxyPose.y()),
            (int) Math.floor(proxyPose.z())
        ));

        TerrainClearanceSolver.ClearanceResult clearance = TerrainClearanceSolver.solve(
            expandedWorld,
            bounds -> adapter.isWorldBoundsObstructed(bounds, proxyHostSublevelId),
            maxNudgeDistance
        );

        if (!clearance.isAllowed()) {
            return new SeamChangeResult(
                false,
                "Cannot widen seam: blocked by terrain. Use Arrange Mode to reposition.",
                TerrainClearanceSolver.Status.BLOCKED,
                IntVec3.ZERO,
                List.of(),
                List.of()
            );
        }

        if (clearance.status() == TerrainClearanceSolver.Status.AUTO_NUDGED) {
            adapter.setPose(proxyHostSublevelId, proxyPose.translate(
                clearance.nudgeOffset().x(),
                clearance.nudgeOffset().y(),
                clearance.nudgeOffset().z()
            ));
        }

        // Re-project cluster blocks instantaneously using silent batched writes.
        // Write new positions BEFORE clearing displaced old positions so the Sable proxy plot
        // never transiently drops to 0 blocks (which triggers ServerSubLevel.onPlotBoundsChanged removal).
        CoordinateMapper oldMapper = cluster.mapper();
        Map<IntVec3, BlockData> realBlocks = adapter.snapshotNonAirBlocks(cluster.targetSublevelId());
        List<ProxyWrite> cleared = new ArrayList<>(realBlocks.size());
        List<ProxyWrite> written = new ArrayList<>(realBlocks.size());
        List<IntVec3> touched = new ArrayList<>(realBlocks.size() * 2);
        Set<IntVec3> newProxyCoords = new LinkedHashSet<>(realBlocks.size());

        cluster.setMapper(newMapper);

        for (Map.Entry<IntVec3, BlockData> entry : realBlocks.entrySet()) {
            IntVec3 newProxy = newMapper.toProxy(entry.getKey());
            newProxyCoords.add(newProxy);
            adapter.setBlockSilent(proxyHostSublevelId, newProxy, entry.getValue());
            written.add(new ProxyWrite(newProxy, cluster.targetSublevelId(), entry.getKey(), entry.getValue()));
            touched.add(newProxy);
        }

        for (IntVec3 realPos : realBlocks.keySet()) {
            IntVec3 oldProxy = oldMapper.toProxy(realPos);
            if (!newProxyCoords.contains(oldProxy)) {
                adapter.setBlockSilent(proxyHostSublevelId, oldProxy, BlockData.AIR);
                cleared.add(new ProxyWrite(oldProxy, cluster.targetSublevelId(), realPos, BlockData.AIR));
                touched.add(oldProxy);
            }
        }

        adapter.triggerPostTransformSync(proxyHostSublevelId, touched);

        return new SeamChangeResult(true, okMessage, clearance.status(), clearance.nudgeOffset(), cleared, written);
    }

    /**
     * Executes an atomic transform on the given target sub-level and syncs affected proxy positions.
     */
    public TransformResult executeTransform(
        UUID targetSublevelId,
        Set<IntVec3> selectedPositions,
        TransformOp op,
        UUID actorUuid,
        String actorName,
        int actorColor,
        long currentTick,
        long timestampMs,
        ISublevelAdapter adapter
    ) {
        if (!isEditable()) {
            return TransformResult.fail(TransformResult.Status.BLOCKED_BY_LOCK, "Room is transitioning.", Set.of());
        }
        touchActivity(currentTick);
        TransformResult result = TransformEngine.execute(
            targetSublevelId,
            selectedPositions,
            op,
            actorUuid,
            actorName,
            actorColor,
            currentTick,
            timestampMs,
            adapter,
            lockManager,
            timeline
        );
        if (result.success() && result.timelineEntry() != null) {
            syncFootprintToProxy(result.timelineEntry().footprint().keySet(), adapter);
        }
        return result;
    }

    /**
     * Syncs a set of real coordinates from the real sub-level into the shared ProxyView.
     */
    public void syncFootprintToProxy(Collection<SublevelCoord> realCoords, ISublevelAdapter adapter) {
        List<IntVec3> touchedProxy = new ArrayList<>(realCoords.size());
        for (SublevelCoord coord : realCoords) {
            ProxyCluster cluster = clusters.get(coord.sublevelId());
            if (cluster == null) continue;
            IntVec3 proxyPos = cluster.mapper().toProxy(coord.pos());
            BlockData live = adapter.getBlock(coord.sublevelId(), coord.pos());
            adapter.setBlockSilent(proxyHostSublevelId, proxyPos, live);
            touchedProxy.add(proxyPos);
        }
        if (!touchedProxy.isEmpty()) {
            adapter.triggerPostTransformSync(proxyHostSublevelId, touchedProxy);
        }
    }

    /**
     * Returns all real coordinates in the tracked sub-levels that currently fail {@code canSurvive}.
     */
    public List<SublevelCoord> findInvalidSupportBlocks(ISublevelAdapter adapter) {
        List<SublevelCoord> invalid = new ArrayList<>();
        for (UUID subId : frozenSublevels) {
            Map<IntVec3, BlockData> blocks = adapter.snapshotNonAirBlocks(subId);
            for (Map.Entry<IntVec3, BlockData> e : blocks.entrySet()) {
                if (!e.getValue().canSurvive()) {
                    invalid.add(new SublevelCoord(subId, e.getKey()));
                }
            }
        }
        return invalid;
    }

    /**
     * Evaluates idle auto-collapse (Design Doc Section 2A):
     * collapses cleanly into a ViewPreset if no players remain active for {@code idleTimeoutTicks}
     * AND zero invalid support blocks exist; stays safely parked if WIP blocks would pop off.
     */
    public Optional<ViewPreset> tryIdleAutoCollapse(long currentTick, long idleTimeoutTicks, ISublevelAdapter adapter) {
        if (state != RoomState.ACTIVE && state != RoomState.PAUSED_UNLOADED) {
            return Optional.empty();
        }
        if (!players.isEmpty()) {
            return Optional.empty();
        }
        if (currentTick - lastActivityTick < idleTimeoutTicks) {
            return Optional.empty();
        }
        if (!findInvalidSupportBlocks(adapter).isEmpty()) {
            // Stay safely parked so fragile WIP blocks never pop off unattended
            return Optional.empty();
        }
        return Optional.of(collapse(adapter, false));
    }

    /**
     * Captures a lightweight ViewPreset for manual "Resume Exploded View".
     */
    public ViewPreset toViewPreset(ISublevelAdapter adapter, boolean dirtyRestart) {
        ProxyCluster root = rootCluster();
        SublevelPose pose = adapter.exists(proxyHostSublevelId)
            ? adapter.getPose(proxyHostSublevelId)
            : adapter.getPose(rootTargetId);
        return new ViewPreset(
            rootTargetId,
            root.mapper().baseStride(),
            root.mapper().seams(Axis3D.X),
            root.mapper().seams(Axis3D.Y),
            root.mapper().seams(Axis3D.Z),
            pose,
            overlays,
            dirtyRestart
        );
    }

    /**
     * Cleanly collapses the room: discards the ephemeral ProxyView, releases chunk tickets,
     * unfreezes physics & restores Sable splitting on all tracked sub-levels, clears in-memory
     * timeline snapshots, and returns a lightweight ViewPreset.
     */
    public ViewPreset collapse(ISublevelAdapter adapter, boolean dirtyRestart) {
        ViewPreset preset = toViewPreset(adapter, dirtyRestart);
        state = RoomState.CLOSING;
        pendingOpenQueue.clear();

        adapter.releaseLoadingTickets(proxyHostSublevelId);
        adapter.removeProxyHostSublevel(proxyHostSublevelId);

        for (UUID subId : frozenSublevels) {
            adapter.releaseLoadingTickets(subId);
            adapter.setSplittingSuppressed(subId, false);
            adapter.setPhysicsFrozen(subId, false);
        }

        timeline.clear();
        lockManager.clear();
        players.clear();
        state = RoomState.CLOSED;
        return preset;
    }
}
