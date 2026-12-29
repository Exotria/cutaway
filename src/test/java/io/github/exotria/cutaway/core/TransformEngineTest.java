package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.HeadlessSublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.timeline.EditTimeline;
import io.github.exotria.cutaway.core.transform.ConflictLockManager;
import io.github.exotria.cutaway.core.transform.TransformEngine;
import io.github.exotria.cutaway.core.transform.TransformOp;
import io.github.exotria.cutaway.core.transform.TransformResult;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TransformEngineTest {

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void strictCollisionBlockingAbortsWithoutPartialMutation() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));

        BlockData plank = BlockData.solid("minecraft:oak_planks");
        BlockData obstacle = BlockData.solid("minecraft:obsidian");
        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), plank);
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), plank);
        adapter.setBlockSilent(sub, new IntVec3(2, 0, 0), obstacle);

        EditTimeline timeline = new EditTimeline(20);
        ConflictLockManager locks = new ConflictLockManager();

        // Pushing (0,0,0) and (1,0,0) by +X collides with unselected obstacle at (2,0,0)
        TransformResult result = TransformEngine.execute(
            sub,
            Set.of(new IntVec3(0, 0, 0), new IntVec3(1, 0, 0)),
            new TransformOp.Translate(new IntVec3(1, 0, 0)),
            alice, "Alice", 0x3BA7FF, 1, 100L, adapter, locks, timeline
        );

        assertFalse(result.success());
        assertEquals(TransformResult.Status.BLOCKED_BY_COLLISION, result.status());
        assertEquals(Set.of(new IntVec3(2, 0, 0)), result.collidingCoords());
        // World untouched
        assertEquals(plank, adapter.getBlock(sub, new IntVec3(0, 0, 0)));
        assertEquals(plank, adapter.getBlock(sub, new IntVec3(1, 0, 0)));
        assertEquals(obstacle, adapter.getBlock(sub, new IntVec3(2, 0, 0)));
        assertTrue(timeline.entriesNewestFirst().isEmpty());
    }

    @Test
    void rotationRemapsCreateShaftAxisAndStairFacingAndWarnsOnNonTiltable() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));

        BlockData shaft = BlockData.withProps("create:shaft", Map.of("axis", "x"));
        BlockData slab = BlockData.withProps("minecraft:oak_slab", Map.of("type", "bottom"));
        BlockData torch = BlockData.nonTiltable("minecraft:redstone_torch", Map.of(), true);

        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), shaft);
        adapter.setBlockSilent(sub, new IntVec3(0, 1, 0), slab);
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), torch);

        EditTimeline timeline = new EditTimeline(20);
        ConflictLockManager locks = new ConflictLockManager();

        // 1) Y-axis 90 deg CW around (0,0,0): shaft X -> Z; torch at (1,0,0) -> (0,0,1) without warning
        TransformResult yRot = TransformEngine.execute(
            sub,
            Set.of(new IntVec3(0, 0, 0), new IntVec3(0, 1, 0), new IntVec3(1, 0, 0)),
            new TransformOp.Rotate(Axis3D.Y, new IntVec3(0, 0, 0), 1),
            alice, "Alice", 0x3BA7FF, 1, 100L, adapter, locks, timeline
        );
        assertTrue(yRot.success());
        assertTrue(yRot.nonTiltableWarnings().isEmpty());
        assertEquals("z", adapter.getBlock(sub, new IntVec3(0, 0, 0)).property("axis"));
        assertEquals("minecraft:redstone_torch", adapter.getBlock(sub, new IntVec3(0, 0, 1)).blockId());

        // 2) X-axis 180 deg pitch around (0,0,0): slab at (0,1,0) -> (0,-1,0) flips bottom->top;
        //    non-tiltable torch at (0,0,1) -> (0,0,-1) stays upright & emits warning!
        TransformResult xRot = TransformEngine.execute(
            sub,
            Set.of(new IntVec3(0, 0, 0), new IntVec3(0, 1, 0), new IntVec3(0, 0, 1)),
            new TransformOp.Rotate(Axis3D.X, new IntVec3(0, 0, 0), 2),
            alice, "Alice", 0x3BA7FF, 2, 200L, adapter, locks, timeline
        );
        assertTrue(xRot.success());
        assertEquals("top", adapter.getBlock(sub, new IntVec3(0, -1, 0)).property("type"));
        assertEquals(Set.of(new IntVec3(0, 0, -1)), xRot.nonTiltableWarnings());
    }

    @Test
    void mirrorFlipsFacingAndDoorHingeAndConflictLockBlocksSameTickOverlap() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));

        BlockData door = BlockData.withProps("minecraft:oak_door", Map.of("facing", "east", "hinge", "left"));
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), door);

        EditTimeline timeline = new EditTimeline(20);
        ConflictLockManager locks = new ConflictLockManager();

        // Mirror across X=0: (1,0,0) -> (-1,0,0), east->west, left->right
        TransformResult mir = TransformEngine.execute(
            sub, Set.of(new IntVec3(1, 0, 0)), new TransformOp.Mirror(Axis3D.X, 0),
            alice, "Alice", 0x3BA7FF, 100, 1000L, adapter, locks, timeline
        );
        assertTrue(mir.success());
        BlockData mirrored = adapter.getBlock(sub, new IntVec3(-1, 0, 0));
        assertEquals("west", mirrored.property("facing"));
        assertEquals("right", mirrored.property("hinge"));

        // Same tick (100): Bob tries to shift (-1,0,0) -> blocked by Alice's conflict lock!
        TransformResult bobBlocked = TransformEngine.execute(
            sub, Set.of(new IntVec3(-1, 0, 0)), new TransformOp.Translate(new IntVec3(0, 1, 0)),
            bob, "Bob", 0xFFB83B, 100, 1001L, adapter, locks, timeline
        );
        assertFalse(bobBlocked.success());
        assertEquals(TransformResult.Status.BLOCKED_BY_LOCK, bobBlocked.status());

        // Next tick (101): lock expired -> Bob succeeds!
        TransformResult bobOk = TransformEngine.execute(
            sub, Set.of(new IntVec3(-1, 0, 0)), new TransformOp.Translate(new IntVec3(0, 1, 0)),
            bob, "Bob", 0xFFB83B, 101, 1050L, adapter, locks, timeline
        );
        assertTrue(bobOk.success());
    }
}
