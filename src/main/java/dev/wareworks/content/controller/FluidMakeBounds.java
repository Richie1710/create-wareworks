package dev.wareworks.content.controller;

import java.util.List;
import java.util.Objects;

import dev.wareworks.content.controller.WarehouseControllerBlockEntity.AislePattern;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.core.stock.StockLevels;
import dev.wareworks.core.stock.StockRule;

/**
 * The two bounds a made fluid is measured against before its plan's refusal is read (issue #83, ADR-097 P12; shared
 * with the Fluid Output's make evaluation since issue #84, ADR-098): the smallest output of one run of the fluid's own
 * patterns, and whether a keeper's maximum leaves less room than that over the whole pipeline.
 */
final class FluidMakeBounds {
    private FluidMakeBounds() {
    }

    /** The smallest output one run of {@code own} makes, in millibuckets; 1 without a pattern. */
    static long minRunOutput(List<AislePattern> own) {
        long smallest = Long.MAX_VALUE;
        for (AislePattern candidate : own)
            smallest = Math.min(smallest, Math.max(1, candidate.pattern().resultPerRun()));
        return smallest == Long.MAX_VALUE ? 1L : smallest;
    }

    /**
     * Whether {@code rule}'s maximum leaves less room than {@code run} millibuckets over the whole pipeline (P12):
     * {@code maximum - (stocked + inbound + expected)}, never {@link StockRule#headroom(StockLevels)}, which counts the
     * open orders as an allowance. False without a maximum.
     */
    static boolean maximumBites(StockRule<FluidKey> rule, StockLevels levels, long run) {
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(levels, "levels");
        if (!rule.hasMaximum())
            return false;
        long room = rule.headroom(levels.stocked(), levels.inbound(), 0L);
        long expected = Math.max(0L, levels.expected());
        return room - expected < run;
    }
}
