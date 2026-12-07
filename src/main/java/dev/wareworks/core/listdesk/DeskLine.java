package dev.wareworks.core.listdesk;

import java.util.Objects;

/**
 * One entry of a List Desk (issue #59): a ghost and how many of it the list asks for.
 *
 * @param key    the ghost, never null
 * @param amount how many; always within {@link ListDeskLimits#MIN_AMOUNT} to {@link ListDeskLimits#MAX_AMOUNT}, the
 *               constructor clamps
 * @param <K>    item key type
 */
public record DeskLine<K>(K key, int amount) {
    public DeskLine {
        Objects.requireNonNull(key, "key");
        amount = ListDeskLimits.clampAmount(amount);
    }
}
