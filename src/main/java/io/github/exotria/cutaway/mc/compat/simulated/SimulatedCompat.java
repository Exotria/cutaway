package io.github.exotria.cutaway.mc.compat.simulated;

import dev.simulated_team.simulated.content.entities.honey_glue.HoneyGlueEntity;
import io.github.exotria.cutaway.core.math.IntBounds;
import io.github.exotria.cutaway.core.math.IntVec3;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;

/**
 * Soft-loaded Create: Aeronautics / Simulated compatibility bridge for authentic
 * {@link HoneyGlueEntity} spawning and discovery.
 */
public final class SimulatedCompat {

    private static final boolean LOADED = ModList.get().isLoaded("simulated");

    private SimulatedCompat() {}

    public static boolean isLoaded() {
        return LOADED;
    }

    /**
     * Spawns authentic Aeronautics/Simulated {@link HoneyGlueEntity} volumes for each decomposed
     * box produced by {@code AutoGluePlanner}. Adjacent boxes include 1-block overlap bridges so
     * Simulated's Physics Assembler unifies them cleanly into one contraption.
     */
    public static int spawnHoneyGlueBoxes(ServerLevel level, List<IntBounds> boxes) {
        if (!LOADED || boxes == null || boxes.isEmpty()) {
            return 0;
        }
        return Impl.spawnHoneyGlueBoxes(level, boxes);
    }

    /**
     * Collects existing Aeronautics/Simulated {@link HoneyGlueEntity} volumes intersecting {@code region}.
     */
    public static List<IntBounds> collectHoneyGlueBoxes(ServerLevel level, IntBounds region) {
        if (!LOADED || region == null) {
            return List.of();
        }
        return Impl.collectHoneyGlueBoxes(level, region);
    }

    private static final class Impl {

        static int spawnHoneyGlueBoxes(ServerLevel level, List<IntBounds> boxes) {
            int spawned = 0;
            for (IntBounds b : boxes) {
                AABB bb = new AABB(
                    b.min().x(), b.min().y(), b.min().z(),
                    b.max().x() + 1.0, b.max().y() + 1.0, b.max().z() + 1.0
                );
                HoneyGlueEntity entity = new HoneyGlueEntity(level, bb);
                if (level.addFreshEntity(entity)) {
                    entity.setBoundsAndSync(bb);
                    entity.spawnParticles();
                    spawned++;
                }
            }
            return spawned;
        }

        static List<IntBounds> collectHoneyGlueBoxes(ServerLevel level, IntBounds region) {
            AABB search = new AABB(
                region.min().x() - 1, region.min().y() - 1, region.min().z() - 1,
                region.max().x() + 2, region.max().y() + 2, region.max().z() + 2
            );
            List<HoneyGlueEntity> entities = level.getEntitiesOfClass(HoneyGlueEntity.class, search);
            List<IntBounds> out = new ArrayList<>(entities.size());
            for (HoneyGlueEntity e : entities) {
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
    }
}
