package io.github.exotria.cutaway.core.transform;

import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java Survival material accounting interface used by Clone, Mirror-Clone, Palette Swap,
 * and Live Symmetry Plane so Survival builds enforce exact item conservation.
 */
public interface MaterialInventory {

    boolean isCreative();

    int countAvailable(String blockId);

    boolean consume(String blockId, int count);

    void giveOrDrop(String blockId, int count);

    /**
     * Simple in-memory implementation for headless unit tests.
     */
    final class InMemory implements MaterialInventory {
        private final boolean creative;
        private final Map<String, Integer> counts = new HashMap<>();

        public InMemory(boolean creative) {
            this.creative = creative;
        }

        public InMemory add(String blockId, int count) {
            counts.merge(blockId, count, Integer::sum);
            return this;
        }

        @Override
        public boolean isCreative() {
            return creative;
        }

        @Override
        public int countAvailable(String blockId) {
            return creative ? Integer.MAX_VALUE : counts.getOrDefault(blockId, 0);
        }

        @Override
        public boolean consume(String blockId, int count) {
            if (creative) return true;
            int have = counts.getOrDefault(blockId, 0);
            if (have < count) return false;
            int left = have - count;
            if (left == 0) counts.remove(blockId);
            else counts.put(blockId, left);
            return true;
        }

        @Override
        public void giveOrDrop(String blockId, int count) {
            if (!creative && count > 0) {
                counts.merge(blockId, count, Integer::sum);
            }
        }
    }
}
