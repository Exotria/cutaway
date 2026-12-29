package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.HeadlessSublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.timeline.EditTimeline;
import io.github.exotria.cutaway.core.timeline.EntryState;
import io.github.exotria.cutaway.core.timeline.SublevelCoord;
import io.github.exotria.cutaway.core.timeline.TimelineActionResult;
import io.github.exotria.cutaway.core.transform.ConflictLockManager;
import io.github.exotria.cutaway.core.transform.TransformEngine;
import io.github.exotria.cutaway.core.transform.TransformOp;
import io.github.exotria.cutaway.core.transform.TransformResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EditTimelineTest {

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void symmetricUndoRedoUnlocksDependentTransformsInReverseOrder() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));
        BlockData chest = BlockData.container("minecraft:chest", "{Items:[{id:\"minecraft:diamond\",Count:64}]}");
        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), chest);

        EditTimeline timeline = new EditTimeline(50);
        ConflictLockManager locks = new ConflictLockManager();

        // Transform 1: (0,0,0) -> (1,0,0)
        TransformResult t1 = TransformEngine.execute(
            sub, Set.of(new IntVec3(0, 0, 0)), new TransformOp.Translate(new IntVec3(1, 0, 0)),
            alice, "Alice", 0x3BA7FF, 10, 1000L, adapter, locks, timeline
        );
        assertTrue(t1.success());

        // Transform 2: (1,0,0) -> (2,0,0) (depends on Transform 1)
        TransformResult t2 = TransformEngine.execute(
            sub, Set.of(new IntVec3(1, 0, 0)), new TransformOp.Translate(new IntVec3(1, 0, 0)),
            alice, "Alice", 0x3BA7FF, 11, 1100L, adapter, locks, timeline
        );
        assertTrue(t2.success());

        // Cannot revert Transform 1 directly while Transform 2 is still APPLIED
        TimelineActionResult blockedT1 = timeline.revertEntry(t1.timelineEntry().entryId(), alice, "Alice", true, adapter);
        assertFalse(blockedT1.success());
        assertEquals(TimelineActionResult.Status.BLOCKED_BY_VERSION_CONFLICT, blockedT1.status());

        // Personal Undo reverts Transform 2 first -> cleanly restores preVersion at (1,0,0)
        TimelineActionResult undo2 = timeline.undoPersonal(alice, "Alice", adapter);
        assertTrue(undo2.success());
        assertEquals(EntryState.REVERTED, t2.timelineEntry().state());
        assertEquals(chest, adapter.getBlock(sub, new IntVec3(1, 0, 0)));
        assertTrue(adapter.getBlock(sub, new IntVec3(2, 0, 0)).air());

        // Now Personal Undo unlocks and reverts Transform 1!
        TimelineActionResult undo1 = timeline.undoPersonal(alice, "Alice", adapter);
        assertTrue(undo1.success());
        assertEquals(chest, adapter.getBlock(sub, new IntVec3(0, 0, 0)));
        assertTrue(adapter.getBlock(sub, new IntVec3(1, 0, 0)).air());

        // Redo Transform 1 -> then Redo Transform 2!
        TimelineActionResult redo1 = timeline.redoEntry(t1.timelineEntry().entryId(), alice, true, adapter);
        assertTrue(redo1.success());
        assertEquals(chest, adapter.getBlock(sub, new IntVec3(1, 0, 0)));

        TimelineActionResult redo2 = timeline.redoEntry(t2.timelineEntry().entryId(), alice, true, adapter);
        assertTrue(redo2.success());
        assertEquals(chest, adapter.getBlock(sub, new IntVec3(2, 0, 0)));

        // Zero container drops across every move, undo, and redo!
        assertEquals(0, adapter.getContainerDropsTriggered());
    }

    @Test
    void survivalAntiDupeBlocksUndoWhenContainerLootedOrRealEditedOrTicked() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));
        BlockData fullChest = BlockData.container("minecraft:chest", "{Items:[{id:\"minecraft:gold_ingot\",Count:32}]}");
        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), fullChest);

        EditTimeline timeline = new EditTimeline(50);
        ConflictLockManager locks = new ConflictLockManager();

        TransformResult move = TransformEngine.execute(
            sub, Set.of(new IntVec3(0, 0, 0)), new TransformOp.Translate(new IntVec3(0, 1, 0)),
            alice, "Alice", 0x3BA7FF, 1, 100L, adapter, locks, timeline
        );
        assertTrue(move.success());

        // Player loots chest at (0,1,0) directly -> NBT changes -> Undo MUST be rejected!
        adapter.setBlockSilent(sub, new IntVec3(0, 1, 0), BlockData.container("minecraft:chest", "{Items:[]}"));
        TimelineActionResult lootedUndo = timeline.undoPersonal(alice, "Alice", adapter);
        assertFalse(lootedUndo.success());
        assertEquals(TimelineActionResult.Status.BLOCKED_BY_STATE_OR_NBT_MISMATCH, lootedUndo.status());

        // Restore NBT, then test direct real-contraption manual edit stamping versionId
        adapter.setBlockSilent(sub, new IntVec3(0, 1, 0), fullChest);
        timeline.recordManualEdit(bob, "Bob", 0xFFB83B, 200L, "Direct real edit", List.of(new SublevelCoord(sub, new IntVec3(0, 1, 0))));
        TimelineActionResult postManualUndo = timeline.undoPersonal(alice, "Alice", adapter);
        assertFalse(postManualUndo.success());
        assertEquals(TimelineActionResult.Status.BLOCKED_BY_VERSION_CONFLICT, postManualUndo.status());
    }

    @Test
    void redoBlockedIfBlockPlacedIntoOldDestinationAndTickBarrierLocksOlderEntries() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));
        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), BlockData.solid("minecraft:iron_block"));

        EditTimeline timeline = new EditTimeline(50);
        ConflictLockManager locks = new ConflictLockManager();

        TransformResult move = TransformEngine.execute(
            sub, Set.of(new IntVec3(0, 0, 0)), new TransformOp.Translate(new IntVec3(1, 0, 0)),
            alice, "Alice", 0x3BA7FF, 1, 100L, adapter, locks, timeline
        );
        assertTrue(move.success());
        assertTrue(timeline.undoPersonal(alice, "Alice", adapter).success());

        // Someone places stone at the old destination (1,0,0) -> Redo MUST fail!
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), BlockData.solid("minecraft:stone"));
        timeline.recordManualEdit(bob, "Bob", 0xFFB83B, 150L, "Placed stone", List.of(new SublevelCoord(sub, new IntVec3(1, 0, 0))));
        TimelineActionResult blockedRedo = timeline.redoPersonal(alice, adapter);
        assertFalse(blockedRedo.success());
        assertEquals(TimelineActionResult.Status.BLOCKED_BY_VERSION_CONFLICT, blockedRedo.status());

        // New independent transform followed by Tick Barrier -> locked!
        adapter.setBlockSilent(sub, new IntVec3(5, 0, 0), BlockData.solid("minecraft:brass_block"));
        TransformResult move2 = TransformEngine.execute(
            sub, Set.of(new IntVec3(5, 0, 0)), new TransformOp.Translate(new IntVec3(1, 0, 0)),
            alice, "Alice", 0x3BA7FF, 2, 200L, adapter, locks, timeline
        );
        assertTrue(move2.success());

        timeline.recordTickBarrier(bob, "Bob", 0xFFB83B, 300L, "Tick Step (+1t)");
        TimelineActionResult barrierBlocked = timeline.undoPersonal(alice, "Alice", adapter);
        assertFalse(barrierBlocked.success());
        assertEquals(TimelineActionResult.Status.BLOCKED_BY_TICK_BARRIER, barrierBlocked.status());
    }

    @Test
    void teammateRevertHonorsConfigFlagAndRecordsAttribution() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));
        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), BlockData.solid("minecraft:oak_planks"));

        EditTimeline timeline = new EditTimeline(50);
        ConflictLockManager locks = new ConflictLockManager();

        TransformResult move = TransformEngine.execute(
            sub, Set.of(new IntVec3(0, 0, 0)), new TransformOp.Translate(new IntVec3(1, 0, 0)),
            alice, "Alice", 0x3BA7FF, 1, 100L, adapter, locks, timeline
        );
        long entryId = move.timelineEntry().entryId();

        // Disabled by config -> rejected
        TimelineActionResult denied = timeline.revertEntry(entryId, bob, "Bob", false, adapter);
        assertFalse(denied.success());
        assertEquals(TimelineActionResult.Status.TEAMMATE_REVERT_DISABLED, denied.status());

        // Enabled by config -> succeeds with teammate flag & attribution
        TimelineActionResult allowed = timeline.revertEntry(entryId, bob, "Bob", true, adapter);
        assertTrue(allowed.success());
        assertTrue(allowed.teammateAction());
        assertEquals("Bob", allowed.entry().lastRevertedByName());
        assertEquals(bob, allowed.entry().lastRevertedByUuid());
    }
}
