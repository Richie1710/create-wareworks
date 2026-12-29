package dev.wareworks.client.gui;

import java.util.function.LongFunction;

import dev.wareworks.core.terminal.BucketFormat;
import dev.wareworks.util.WareworksLang;

/**
 * How an order's amount reads on the station screen and at the terminal (issue #82): an item order counts items
 * ({@code "Oak Planks x128"}), an order that makes a fluid counts millibuckets as buckets or mB, without the
 * {@code "x"} ({@code "Lava 1 B"}, {@code "Lava 250 mB"}). Without this a 1000 mB lava order read as a thousand lava
 * buckets.
 * <p>
 * Pure: the keys and the amount text only, so a unit test pins them without a client.
 */
final class OrderAmountText {
    private OrderAmountText() {
    }

    /** The amount of an order: buckets or millibuckets for a fluid order, {@code items} for an item order. */
    static String amount(boolean fluid, long amount, LongFunction<String> items) {
        return fluid ? BucketFormat.bucketsOrMillibuckets(amount) : items.apply(amount);
    }

    /** {@code "%1$s x%2$s"} for an item order, {@code "%1$s %2$s"} for a fluid order. */
    static String countKey(boolean fluid) {
        return fluid ? WareworksLang.GOGGLES_FLUID_COUNT : WareworksLang.GOGGLES_ITEM_COUNT;
    }

    /** The order line with its state, ended with ingredients lost or not. */
    static String orderKey(boolean fluid, boolean lost) {
        if (fluid)
            return lost ? WareworksLang.PRODUCTION_ORDER_FLUID_LOST : WareworksLang.PRODUCTION_ORDER_FLUID;
        return lost ? WareworksLang.PRODUCTION_ORDER_LOST : WareworksLang.PRODUCTION_ORDER;
    }

    /** The title of a chain's step panel. */
    static String planTitleKey(boolean fluid) {
        return fluid ? WareworksLang.TERMINAL_PLAN_TITLE_FLUID : WareworksLang.TERMINAL_PLAN_TITLE;
    }
}
