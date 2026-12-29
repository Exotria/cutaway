package io.github.exotria.cutaway.core;

import io.github.exotria.cutaway.core.adapter.BlockData;
import io.github.exotria.cutaway.core.adapter.HeadlessSublevelAdapter;
import io.github.exotria.cutaway.core.adapter.SublevelPose;
import io.github.exotria.cutaway.core.math.Axis3D;
import io.github.exotria.cutaway.core.math.Direction3D;
import io.github.exotria.cutaway.core.math.DraftingFloorMath;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import io.github.exotria.cutaway.core.room.PlayerRoomState;
import io.github.exotria.cutaway.core.timeline.EditTimeline;
import io.github.exotria.cutaway.core.transform.CadOperations;
import io.github.exotria.cutaway.core.transform.CreateNbtRemapper;
import io.github.exotria.cutaway.core.transform.MaterialInventory;
import io.github.exotria.cutaway.core.transform.SelectionTools;
import io.github.exotria.cutaway.core.transform.TransformOp;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Milestone3CadTest {

    private final UUID alice = UUID.randomUUID();

    @Test
    void boxPlaneFloodFillAndHighlightMatchingSelectionsWork() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));

        BlockData shaft = BlockData.withProps("create:shaft", Map.of("axis", "x"));
        BlockData plank = BlockData.solid("minecraft:oak_planks");
        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), shaft);
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), shaft);
        adapter.setBlockSilent(sub, new IntVec3(2, 0, 0), shaft);
        adapter.setBlockSilent(sub, new IntVec3(5, 0, 0), shaft); // disconnected shaft
        adapter.setBlockSilent(sub, new IntVec3(0, 1, 0), plank);
        adapter.setBlockSilent(sub, new IntVec3(1, 1, 0), plank);

        assertEquals(4, SelectionTools.selectPlane(sub, Axis3D.Y, 0, adapter).size());
        assertEquals(2, SelectionTools.selectPlane(sub, Axis3D.Y, 1, adapter).size());
        assertEquals(4, SelectionTools.selectBox(sub, new IntVec3(0, 0, 0), new IntVec3(1, 1, 0), adapter).size());

        // Connected flood-fill captures only the 3 adjacent shafts, NOT the disconnected one at x=5
        Set<IntVec3> connected = SelectionTools.selectConnectedSameBlock(sub, new IntVec3(0, 0, 0), 64, adapter);
        assertEquals(Set.of(new IntVec3(0, 0, 0), new IntVec3(1, 0, 0), new IntVec3(2, 0, 0)), connected);

        // Highlight matching finds all 4 shafts across the whole sub-level
        assertEquals(4, SelectionTools.findMatchingBlocks(sub, "create:shaft", adapter).size());
    }

    @Test
    void survivalCloneAndMirrorCloneEnforceMaterialPaymentAndStripContainerNbt() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));

        BlockData stair = BlockData.withProps("minecraft:oak_stairs", Map.of("facing", "east"));
        BlockData chest = BlockData.container("minecraft:chest", "{Items:[{id:\"minecraft:diamond\",Count:64}]}");
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), stair);
        adapter.setBlockSilent(sub, new IntVec3(2, 0, 0), chest);

        EditTimeline timeline = new EditTimeline(20);
        MaterialInventory.InMemory survivalInv = new MaterialInventory.InMemory(false)
            .add("minecraft:oak_stairs", 1); // missing 1 chest!

        CadOperations.CadResult missingRes = CadOperations.executeClone(
            sub, Set.of(new IntVec3(1, 0, 0), new IntVec3(2, 0, 0)),
            new IntVec3(0, 0, 3), Axis3D.X, 0,
            survivalInv, alice, "Alice", 0x3BA7FF, 100L, adapter, timeline
        );
        assertFalse(missingRes.success());
        assertEquals(1, missingRes.missingMaterials().get("minecraft:chest"));

        // Supply chest -> Mirror-Clone succeeds, consumes exact items, flips stair east->west, strips chest NBT!
        survivalInv.add("minecraft:chest", 1);
        CadOperations.CadResult okRes = CadOperations.executeClone(
            sub, Set.of(new IntVec3(1, 0, 0), new IntVec3(2, 0, 0)),
            new IntVec3(0, 0, 3), Axis3D.X, 0,
            survivalInv, alice, "Alice", 0x3BA7FF, 200L, adapter, timeline
        );
        assertTrue(okRes.success());
        assertEquals(0, survivalInv.countAvailable("minecraft:oak_stairs"));
        assertEquals(0, survivalInv.countAvailable("minecraft:chest"));
        assertEquals("west", adapter.getBlock(sub, new IntVec3(-1, 0, 3)).property("facing"));
        assertEquals("", adapter.getBlock(sub, new IntVec3(-2, 0, 3)).nbtPayload());
    }

    @Test
    void survivalPaletteSwapExchangesMaterialsAndPreservesOrientation() {
        HeadlessSublevelAdapter adapter = new HeadlessSublevelAdapter();
        UUID sub = UUID.randomUUID();
        adapter.registerSublevel(sub, "ship", new SublevelPose(0, 64, 0, 0, 0, 0));

        adapter.setBlockSilent(sub, new IntVec3(0, 0, 0), BlockData.withProps("minecraft:oak_stairs", Map.of("facing", "north", "half", "top")));
        adapter.setBlockSilent(sub, new IntVec3(1, 0, 0), BlockData.withProps("minecraft:oak_stairs", Map.of("facing", "south", "half", "bottom")));

        EditTimeline timeline = new EditTimeline(20);
        MaterialInventory.InMemory inv = new MaterialInventory.InMemory(false)
            .add("minecraft:spruce_stairs", 2);

        CadOperations.CadResult swap = CadOperations.executePaletteSwap(
            sub, Set.of(new IntVec3(0, 0, 0), new IntVec3(1, 0, 0)),
            "minecraft:oak_stairs", "minecraft:spruce_stairs",
            inv, alice, "Alice", 0x3BA7FF, 300L, adapter, timeline
        );
        assertTrue(swap.success());
        assertEquals(0, inv.countAvailable("minecraft:spruce_stairs"));
        assertEquals(2, inv.countAvailable("minecraft:oak_stairs")); // refunded!
        assertEquals("minecraft:spruce_stairs", adapter.getBlock(sub, new IntVec3(0, 0, 0)).blockId());
        assertEquals("north", adapter.getBlock(sub, new IntVec3(0, 0, 0)).property("facing"));
        assertEquals("top", adapter.getBlock(sub, new IntVec3(0, 0, 0)).property("half"));
    }

    @Test
    void createNbtRemapperTranslatesRotatesAndDetectsPartialMultiblockCuts() {
        String tankNbt = "{Controller:{X:10,Y:64,Z:20},Size:2}";
        String shifted = CreateNbtRemapper.remapSnbtPositions(tankNbt, new TransformOp.Translate(new IntVec3(2, -1, 3)));
        assertEquals("{Controller:{X:12,Y:63,Z:23},Size:2}", shifted);

        // Partial multiblock cut: block at (11,64,20) references Controller at (10,64,20) which is NOT selected
        CreateNbtRemapper.MultiblockCheck partial = CreateNbtRemapper.detectPartialMultiblockCut(
            Map.of(new IntVec3(11, 64, 20), tankNbt)
        );
        assertTrue(partial.partialCut());
        assertEquals(Set.of(new IntVec3(10, 64, 20)), partial.externalLinkedCoords());

        // Full multiblock selected -> no partial cut warning
        CreateNbtRemapper.MultiblockCheck full = CreateNbtRemapper.detectPartialMultiblockCut(
            Map.of(new IntVec3(10, 64, 20), tankNbt, new IntVec3(11, 64, 20), tankNbt)
        );
        assertFalse(full.partialCut());
    }

    @Test
    void draftingFloorAntiFlightCeilingClipAndSymmetryPlaneWork() {
        IntBounds proxyBounds = new IntBounds(new IntVec3(10, 64, 10), new IntVec3(20, 80, 20));
        assertTrue(DraftingFloorMath.isStandingOnVirtualFloor(proxyBounds, 70, 15.0, 70.0625, 15.0));
        assertFalse(DraftingFloorMath.isStandingOnVirtualFloor(proxyBounds, 70, 50.0, 70.0625, 15.0));
        assertTrue(DraftingFloorMath.isHiddenByCeilingClip(76, 70, 4));
        assertFalse(DraftingFloorMath.isHiddenByCeilingClip(74, 70, 4));
        assertEquals(new IntVec3(10, 72, 15), DraftingFloorMath.hingePivot(proxyBounds, Direction3D.WEST));

        CadOperations.SymmetryPlacement sym = CadOperations.computeSymmetryMirror(
            new IntVec3(3, 2, 0),
            BlockData.withProps("minecraft:oak_stairs", Map.of("facing", "east")),
            new PlayerRoomState.SymmetryPlane(Axis3D.X, 0)
        );
        assertEquals(new IntVec3(-3, 2, 0), sym.mirroredPos());
        assertEquals("west", sym.mirroredBlock().property("facing"));
    }
}
