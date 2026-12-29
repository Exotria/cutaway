# Cutaway

**Interactive CAD Cutaway & Seam-Drafting Workspace for Minecraft 1.21.1 (NeoForge / Create: Aeronautics / Sable)**

Cutaway projects a frozen, stride-spaced, seam-splittable **proxy mirror** (`cutaway:proxy_block`) into a level (`0°` pitch/roll), non-colliding Sable sub-level alongside your real contraption. Builders collaborate inside a single ownerless **`CutawayRoom`** in Creative or Survival—splitting seams, selecting and transforming sub-assemblies (`Push/Pull`, `Rotate`, `Mirror`), stepping redstone/Create ticks with locked physics, and inspecting a unified `versionId`-verified **Edit Timeline**—while the real contraption stays intact as a live preview.

## Architecture

- `io.github.exotria.cutaway.core` — Pure-Java engine with zero Minecraft/Sable runtime dependencies (`ISublevelAdapter`, `CoordinateMapper`, `TerrainClearanceSolver`, `EditTimeline`, `TransformEngine`, `ConflictLockManager`, `CutawayRoom`), covered by fast headless JUnit 5 tests.
- `io.github.exotria.cutaway.mc` — NeoForge 1.21.1 integration (`ProxyBlock`, `ProxyBlockEntity`, `DraftingConsoleBlock`, `DraftingMultitoolItem`, `SableSublevelAdapter`, Mixins, `CutawaySavedData`, compact batch networking, and chunk-baked `IDynamicBakedModel` client rendering).

## Building & Testing

```bash
# Run headless pure-logic unit tests
./gradlew test

# Build the NeoForge 1.21.1 mod JAR
./gradlew build
```

See [docs/DESIGN.md](docs/DESIGN.md) for the full technical design document and milestone roadmap.
