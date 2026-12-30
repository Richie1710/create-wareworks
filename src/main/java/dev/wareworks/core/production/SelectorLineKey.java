package dev.wareworks.core.production;

import java.util.Optional;

/**
 * The result a Recipe Selector station's line must be set to for one of its orders (issue #91, ADR-099): the one key
 * the {@link SelectorGate} compares with the station's selection. An item order is keyed by its result; content keys a
 * fluid order by its fluid's filled bucket, the item a selector sets the machine's filter to.
 *
 * @param <K> item key type
 * @param <L> location type
 */
@FunctionalInterface
public interface SelectorLineKey<K, L> {
    /** The result the station's line must be set to for {@code order}; empty when it cannot be set (R6). Never throws. */
    Optional<K> keyOf(ProductionOrder<K, L> order);

    /** Item orders by their result, fluid orders empty: the meaning every test had before issue #91. */
    static <K, L> SelectorLineKey<K, L> items() {
        return ProductionOrder::itemResult;
    }
}
