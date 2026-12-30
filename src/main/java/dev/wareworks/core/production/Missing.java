package dev.wareworks.core.production;

import java.util.Objects;

/**
 * What a pattern is first short of (issue #83, {@link ProduciblePlanner#firstMissing}): an item cell's ingredient, a
 * fluid cell's fluid, or the empty containers a bucket-route fluid cell is carried in. A Stock Keeper row that waits
 * names exactly this, so a fluid is never mistaken for its filled bucket as an item, and an empty container is the
 * delivery's own (a Glass Bottle where that is the empty), never assumed to be a Bucket.
 *
 * @param <K> item key type
 */
public sealed interface Missing<K> permits Missing.Item, Missing.Fluid, Missing.EmptyContainer {
    /** An item ingredient (or a choice cell, named by its filter entry) is short. */
    record Item<K>(K key) implements Missing<K> {
        public Item {
            Objects.requireNonNull(key, "key");
        }
    }

    /** The fluid of a fluid cell (a registry id) is short or cannot be delivered at all. */
    record Fluid<K>(String fluid) implements Missing<K> {
        public Fluid {
            Objects.requireNonNull(fluid, "fluid");
            if (fluid.isBlank())
                throw new IllegalArgumentException("fluid must not be blank");
        }
    }

    /** The empty containers a bucket-route fluid cell is filled in are short. */
    record EmptyContainer<K>(K empty) implements Missing<K> {
        public EmptyContainer {
            Objects.requireNonNull(empty, "empty");
        }
    }
}
