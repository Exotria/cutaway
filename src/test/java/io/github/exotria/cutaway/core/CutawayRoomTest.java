package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.HeadlessSublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.math.TerrainClearanceSolver;
import io.github.exotria.cutaway.core.math.ViewMode;
import io.github.exotria.cutaway.core.room.CutawayRoom;
import io.github.exotria.cutaway.core.room.RoomState;
import io.github.exotria.cutaway.core.room.ViewPreset;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CutawayRoomTest {

    @Test
    void opensLevelProxyForTiltedShipWithRecursiveFreezeAndBudgetedQueue() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID hull = UUID.randomUUID();
        UUID turret = UUID.randomUUID();

        // Tilted mid-flight airship (yaw=97, pitch=24, roll=-18)
        HeadlessSublevelAdapter.SublevelRecord hullRec = adapter.registerSublevel(
            hull, "airship", new SublevelPose(100.4, 120.2, -50.8, 97.0f, 24.0f, -18.0f)
        );
        HeadlessSublevelAdapter.SublevelRecord turretRec = adapter.registerSublevel(
            turret, "turret", new SublevelPose(102.0, 123.0, -50.0, 12.0f, 5.0f, 0.0f)
        );
        hullRec.children.add(turret);

        for (int x = 0; x < 3; x++) {
            hullRec.blocks.put(new IntVec3(x, 0, 0), BlockData.solid("minecraft:spruce_planks"));
        }
        turretRec.blocks.put(new IntVec3(0, 0, 0), BlockData.solid("create:brass_casing"));

        // Budget = 2 blocks/tick for 4 total blocks -> takes 2 ticks to become ACTIVE
        CutawayRoom room = CutawayRoom.open(hull, ViewMode.GLOBAL_STRIDE_2, 10_000, 50, 2, 6, 100L, adapter);

        // ProxyView MUST be level (0 pitch, 0 roll, cardinal yaw snapped to 90)
        SublevelPose proxyPose = adapter.getPose(room.proxyHostSublevelId());
        assertEquals(0.0f, proxyPose.pitchDegrees());
        assertEquals(0.0f, proxyPose.rollDegrees());
        assertEquals(90.0f, proxyPose.yawDegrees());

        // Recursive freeze & Sable splitter suppression active on hull, turret, and proxy host
        assertTrue(hullRec.physicsFrozen);
        assertTrue(hullRec.splittingSuppressed);
        assertTrue(turretRec.physicsFrozen);
        assertTrue(turretRec.splittingSuppressed);
        assertTrue(adapter.getRecord(room.proxyHostSublevelId()).splittingSuppressed);

        assertEquals(RoomState.OPENING, room.state());
        assertEquals(0.0f, room.openProgress(), 0.001f);

        List<CutawayRoom.ProxyWrite> batch1 = room.tick(101L, adapter);
        assertEquals(2, batch1.size());
        assertEquals(RoomState.OPENING, room.state());
        assertEquals(0.5f, room.openProgress(), 0.001f);

        List<CutawayRoom.ProxyWrite> batch2 = room.tick(102L, adapter);
        assertEquals(2, batch2.size());
        assertEquals(RoomState.ACTIVE, room.state());
        assertEquals(1.0f, room.openProgress(), 0.001f);

        // Collapse cleans up everything cleanly
        ViewPreset preset = room.collapse(adapter, false);
        assertEquals(RoomState.CLOSED, room.state());
        assertFalse(adapter.exists(room.proxyHostSublevelId()));
        assertFalse(hullRec.physicsFrozen);
        assertFalse(hullRec.splittingSuppressed);
        assertFalse(turretRec.physicsFrozen);
        assertFalse(turretRec.splittingSuppressed);
        assertEquals(hull, preset.rootTargetId());
    }

    @Test
    void chunkUnloadSplitPausesRoomAndIdleAutoCollapseProtectsInvalidWipBlocks() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID hull = UUID.randomUUID();
        HeadlessSublevelAdapter.SublevelRecord hullRec = adapter.registerSublevel(
            hull, "hull", new SublevelPose(0, 64, 0, 0, 0, 0)
        );
        hullRec.blocks.put(new IntVec3(0, 0, 0), BlockData.solid("minecraft:stone"));
        hullRec.blocks.put(new IntVec3(1, 0, 0), BlockData.nonTiltable("minecraft:torch", java.util.Map.of(), false));

        CutawayRoom room = CutawayRoom.open(hull, ViewMode.COMPACT_SEAMS, 10_000, 50, 100, 4, 0L, adapter);
        room.tick(1L, adapter);
        assertEquals(RoomState.ACTIVE, room.state());

        // Unexpected chunk unload -> safe-pauses instead of throwing
        hullRec.chunksLoaded = false;
        room.tick(2L, adapter);
        assertEquals(RoomState.PAUSED_UNLOADED, room.state());
        hullRec.chunksLoaded = true;
        room.tick(3L, adapter);
        assertEquals(RoomState.ACTIVE, room.state());

        // Idle timeout elapsed, but floating torch has canSurvive=false -> MUST stay parked!
        Optional<ViewPreset> blockedCollapse = room.tryIdleAutoCollapse(20_000L, 12_000L, adapter);
        assertTrue(blockedCollapse.isEmpty());
        assertEquals(RoomState.ACTIVE, room.state());

        // Fix the floating torch -> now clean idle room auto-collapses into a ViewPreset!
        hullRec.blocks.put(new IntVec3(1, 0, 0), BlockData.solid("minecraft:stone"));
        Optional<ViewPreset> autoCollapsed = room.tryIdleAutoCollapse(20_000L, 12_000L, adapter);
        assertTrue(autoCollapsed.isPresent());
        assertEquals(RoomState.CLOSED, room.state());
    }

    @Test
    void seamWidenAutoNudgesAroundObstacleAndAbortsWhenBoxedIn() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID hull = UUID.randomUUID();
        HeadlessSublevelAdapter.SublevelRecord hullRec = adapter.registerSublevel(
            hull, "hull", new SublevelPose(0, 64, 0, 0, 0, 0)
        );
        hullRec.blocks.put(new IntVec3(0, 0, 0), BlockData.solid("minecraft:stone"));
        hullRec.blocks.put(new IntVec3(1, 0, 0), BlockData.solid("minecraft:stone"));

        CutawayRoom room = CutawayRoom.open(hull, ViewMode.COMPACT_SEAMS, 10_000, 50, 100, 4, 0L, adapter);
        room.tick(1L, adapter);

        SublevelPose poseBefore = adapter.getPose(room.proxyHostSublevelId());
        int px = (int) Math.floor(poseBefore.x());
        int py = (int) Math.floor(poseBefore.y());
        int pz = (int) Math.floor(poseBefore.z());

        // Place a wall right where the widened seam's +X block would land
        adapter.addWorldObstacle(new IntBounds(new IntVec3(px + 2, py, pz - 1), new IntVec3(px + 4, py, pz + 1)));

        CutawayRoom.SeamChangeResult nudged = room.widenSeam(Axis3D.X, 1, 2, 10L, adapter);
        assertTrue(nudged.success());
        assertEquals(TerrainClearanceSolver.Status.AUTO_NUDGED, nudged.clearanceStatus());
        assertEquals(new IntVec3(0, 1, 0), nudged.nudgeOffset());

        // Completely enclose proxy -> widening MUST abort cleanly
        adapter.addWorldObstacle(new IntBounds(new IntVec3(px - 20, py - 20, pz - 20), new IntVec3(px + 20, py + 20, pz + 20)));
        CutawayRoom.SeamChangeResult blocked = room.widenSeam(Axis3D.X, 1, 2, 20L, adapter);
        assertFalse(blocked.success());
        assertEquals(TerrainClearanceSolver.Status.BLOCKED, blocked.clearanceStatus());
    }

    @Test
    void tickSteppingInsertsBarrierAndOverlayTogglesWork() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID hull = UUID.randomUUID();
        UUID alice = UUID.randomUUID();
        HeadlessSublevelAdapter.SublevelRecord hullRec = adapter.registerSublevel(
            hull, "hull", new SublevelPose(0, 64, 0, 0, 0, 0)
        );
        hullRec.blocks.put(new IntVec3(0, 0, 0), BlockData.solid("minecraft:stone"));

        CutawayRoom room = CutawayRoom.open(hull, ViewMode.GLOBAL_STRIDE_2, 10_000, 50, 100, 4, 0L, adapter);
        room.tick(1L, adapter);
        assertEquals(RoomState.ACTIVE, room.state());

        assertTrue(room.stepTicks(2, alice, "Alice", 0x3BA7FF, 2L, 200L));
        assertEquals(io.github.exotria.cutaway.core.room.TickMode.STEPPING, room.tickMode());
        room.tick(3L, adapter);
        assertEquals(io.github.exotria.cutaway.core.room.TickMode.STEPPING, room.tickMode());
        room.tick(4L, adapter);
        assertEquals(io.github.exotria.cutaway.core.room.TickMode.PAUSED, room.tickMode());
        assertEquals(1, room.timeline().entriesNewestFirst().size());

        room.toggleOverlay(io.github.exotria.cutaway.core.room.OverlayFlag.GLUE_ORPHANS);
        assertTrue(room.overlays().contains(io.github.exotria.cutaway.core.room.OverlayFlag.GLUE_ORPHANS));
        room.toggleOverlay(io.github.exotria.cutaway.core.room.OverlayFlag.GLUE_ORPHANS);
        assertFalse(room.overlays().contains(io.github.exotria.cutaway.core.room.OverlayFlag.GLUE_ORPHANS));
    }

    @Test
    void openSnapshotsRootOnceAndReprojectionNeverEmptiesProxySublevel() {
        final int[] rootSnapshotCalls = { 0 };
        final boolean[] proxyEverEmptiedDuringReprojection = { false };
        final UUID[] trackedProxyId = { null };
        final boolean[] trackingReprojection = { false };

        HeadlessSublevelAdapter base = new HeadlessSublevelAdapter();
        io.github.exotria.cutaway.core.adapter.ISublevelAdapter spy = new io.github.exotria.cutaway.core.adapter.ISublevelAdapter() {
            @Override public boolean exists(UUID id) { return base.exists(id); }
            @Override public Optional<IntBounds> getLocalBounds(UUID id) { return base.getLocalBounds(id); }
            @Override public java.util.Map<IntVec3, BlockData> snapshotNonAirBlocks(UUID id) {
                if (!id.equals(trackedProxyId[0])) {
                    rootSnapshotCalls[0]++;
                }
                return base.snapshotNonAirBlocks(id);
            }
            @Override public SublevelPose getPose(UUID id) { return base.getPose(id); }
            @Override public void setPose(UUID id, SublevelPose pose) { base.setPose(id, pose); }
            @Override public UUID createProxyHostSublevel(SublevelPose pose, String name) {
                UUID id = base.createProxyHostSublevel(pose, name);
                trackedProxyId[0] = id;
                return id;
            }
            @Override public void removeProxyHostSublevel(UUID id) { base.removeProxyHostSublevel(id); }
            @Override public void setPhysicsFrozen(UUID id, boolean frozen) { base.setPhysicsFrozen(id, frozen); }
            @Override public void setSplittingSuppressed(UUID id, boolean suppressed) { base.setSplittingSuppressed(id, suppressed); }
            @Override public void acquireLoadingTickets(UUID id, IntBounds b) { base.acquireLoadingTickets(id, b); }
            @Override public void releaseLoadingTickets(UUID id) { base.releaseLoadingTickets(id); }
            @Override public boolean areChunksLoaded(UUID id, IntBounds b) { return base.areChunksLoaded(id, b); }
            @Override public BlockData getBlock(UUID id, IntVec3 p) { return base.getBlock(id, p); }
            @Override public void setBlockSilent(UUID id, IntVec3 p, BlockData d) {
                base.setBlockSilent(id, p, d);
                if (trackingReprojection[0] && id.equals(trackedProxyId[0])) {
                    if (base.getRecord(id).blocks.isEmpty()) {
                        proxyEverEmptiedDuringReprojection[0] = true;
                    }
                }
            }
            @Override public void setBlockNormal(UUID id, IntVec3 p, BlockData d) { base.setBlockNormal(id, p, d); }
            @Override public void triggerPostTransformSync(UUID id, java.util.Collection<IntVec3> pos) { base.triggerPostTransformSync(id, pos); }
            @Override public List<UUID> getAttachedChildSublevels(UUID id) { return base.getAttachedChildSublevels(id); }
            @Override public boolean isWorldBoundsObstructed(IntBounds b, UUID ignore) { return base.isWorldBoundsObstructed(b, ignore); }
        };

        UUID hull = UUID.randomUUID();
        HeadlessSublevelAdapter.SublevelRecord hullRec = base.registerSublevel(
            hull, "hull", new SublevelPose(10, 64, 10, 0, 0, 0)
        );
        hullRec.blocks.put(new IntVec3(-1, 0, 0), BlockData.solid("minecraft:stone"));
        hullRec.blocks.put(new IntVec3(1, 0, 0), BlockData.solid("minecraft:oak_planks"));

        CutawayRoom room = CutawayRoom.open(hull, ViewMode.GLOBAL_STRIDE_2, 10_000, 50, 100, 4, 0L, spy);
        assertEquals(1, rootSnapshotCalls[0], "CutawayRoom.open() should snapshot the root sublevel exactly once");
        room.tick(1L, spy);
        assertEquals(RoomState.ACTIVE, room.state());

        trackingReprojection[0] = true;
        CutawayRoom.SeamChangeResult res = room.switchViewMode(ViewMode.COMPACT_SEAMS, 2L, spy);
        assertTrue(res.success());
        assertFalse(proxyEverEmptiedDuringReprojection[0], "Reprojection must never transiently empty the proxy sublevel");
    }

    @Test
    void directionalSeamSeparationPushesClickedHalfAndKeepsOppositeHalfStationary() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID hull = UUID.randomUUID();
        HeadlessSublevelAdapter.SublevelRecord hullRec = adapter.registerSublevel(
            hull, "hull", new SublevelPose(0, 64, 0, 0, 0, 0)
        );
        IntVec3 left = new IntVec3(0, 0, 0);
        IntVec3 right = new IntVec3(1, 0, 0);
        hullRec.blocks.put(left, BlockData.solid("minecraft:stone"));
        hullRec.blocks.put(right, BlockData.solid("minecraft:oak_planks"));

        CutawayRoom room = CutawayRoom.open(hull, ViewMode.COMPACT_SEAMS, 10_000, 50, 100, 4, 0L, adapter);
        room.tick(1L, adapter);
        assertEquals(new IntVec3(0, 0, 0), room.rootCluster().mapper().toProxy(left));
        assertEquals(new IntVec3(1, 0, 0), room.rootCluster().mapper().toProxy(right));

        // Clicking the left block near the seam (pushNegativeSide = true) pushes the left block to -X while keeping right stationary
        CutawayRoom.SeamChangeResult pushLeft = room.widenSeam(Axis3D.X, 1, 2, true, 10L, adapter);
        assertTrue(pushLeft.success());
        assertEquals(new IntVec3(-2, 0, 0), room.rootCluster().mapper().toProxy(left));
        assertEquals(new IntVec3(1, 0, 0), room.rootCluster().mapper().toProxy(right));

        // Clicking the right block near the seam (pushNegativeSide = false) pushes the right block to +X while keeping left stationary
        CutawayRoom.SeamChangeResult pushRight = room.widenSeam(Axis3D.X, 1, 2, false, 11L, adapter);
        assertTrue(pushRight.success());
        assertEquals(new IntVec3(-2, 0, 0), room.rootCluster().mapper().toProxy(left));
        assertEquals(new IntVec3(3, 0, 0), room.rootCluster().mapper().toProxy(right));

        // Reducing from the left side pulls left back toward right while keeping right stationary
        CutawayRoom.SeamChangeResult pullLeft = room.reduceSeam(Axis3D.X, 1, 2, true, 12L, adapter);
        assertTrue(pullLeft.success());
        assertEquals(new IntVec3(0, 0, 0), room.rootCluster().mapper().toProxy(left));
        assertEquals(new IntVec3(3, 0, 0), room.rootCluster().mapper().toProxy(right));

        // Reset restores both to original origin
        room.resetAllSeams(13L, adapter);
        assertEquals(new IntVec3(0, 0, 0), room.rootCluster().mapper().toProxy(left));
        assertEquals(new IntVec3(1, 0, 0), room.rootCluster().mapper().toProxy(right));
    }
}

