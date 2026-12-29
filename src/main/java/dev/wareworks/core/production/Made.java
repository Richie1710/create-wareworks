package dev.wareworks.core.production;

import java.util.Objects;
import java.util.Optional;

/**
 * What one run of a pattern makes (issue #82, ADR-096): an item or a fluid, never both.
 * <p>
 * <b>Why a type of its own.</b> A fluid is named elsewhere by its filled bucket's item key (tank lines, crane jobs), but
 * a pattern may also legally make a filled bucket as an <i>item</i>. Keying a fluid result by its bucket would make the
 * two indistinguishable, so everything that asks "what does this make" uses a {@code Made}: an {@link Item} and a
 * {@link Fluid} are never equal, even when the item is the fluid's own bucket.
 * <p>
 * Pure and immutable: the fluid is its registry id as a string, like {@link FluidCell#fluid()}.
 *
 * @param <K> item key type
 */
public sealed interface Made<K> permits Made.Item, Made.Fluid {
    /**
     * An item result, counted in items.
     *
     * @param key the item
     */
    record Item<K>(K key) implements Made<K> {
        public Item {
            Objects.requireNonNull(key, "key");
        }

        @Override
        public boolean isFluid() {
            return false;
        }

        @Override
        public Optional<K> itemKey() {
            return Optional.of(key);
        }

        @Override
        public Optional<String> fluidId() {
            return Optional.empty();
        }
    }

    /**
     * A fluid result, counted in millibuckets.
     *
     * @param fluid the fluid's registry id; never blank, at most {@value FluidCell#MAX_ID_LENGTH} characters
     */
    record Fluid<K>(String fluid) implements Made<K> {
        public Fluid {
            Objects.requireNonNull(fluid, "fluid");
            if (fluid.isBlank())
                throw new IllegalArgumentException("a fluid result needs a fluid");
            if (fluid.length() > FluidCell.MAX_ID_LENGTH)
                throw new IllegalArgumentException("a fluid id is at most " + FluidCell.MAX_ID_LENGTH
                        + " characters: " + fluid.length());
        }

        @Override
        public boolean isFluid() {
            return true;
        }

        @Override
        public Optional<K> itemKey() {
            return Optional.empty();
        }

        @Override
        public Optional<String> fluidId() {
            return Optional.of(fluid);
        }
    }

    /** The item {@code key}. */
    static <K> Made<K> item(K key) {
        return new Item<>(key);
    }

    /** The fluid {@code fluid}, by registry id. */
    static <K> Made<K> fluid(String fluid) {
        return new Fluid<>(fluid);
    }

    /** Whether this is a fluid, counted in millibuckets. */
    boolean isFluid();

    /** The item, empty for a fluid. */
    Optional<K> itemKey();

    /** The fluid's registry id, empty for an item. */
    Optional<String> fluidId();
}
