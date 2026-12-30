package dev.wareworks.content.controller;

import java.util.Locale;
import java.util.Optional;

/**
 * Why a retrieval request from a warehouse output was refused ({@code docs/warehouse-system.md} §3.2, §7.2). The output
 * keeps the last reason for its goggle tooltip. {@link #name()} is the stable save name.
 * <p>
 * <b>Declaration order is part of the wire format:</b> {@code TerminalResultPayload} encodes a reason by its
 * {@link #ordinal()}. New constants therefore go at the <b>end</b>, and any change here needs a bump of
 * {@code WareworksNetwork.VERSION}, so that an older client fails the connection instead of reading a shifted reason.
 * Saves are unaffected either way, because they store {@link #name()}.
 */
public enum RequestRejection {
    /** The output is not an aligned output station of an aisle with a linked controller. */
    NO_CONTROLLER,
    /** The output's filter slot is empty. */
    NO_FILTER,
    /** Nothing of the requested item is in stock that is not already promised to another request. */
    NOT_IN_STOCK,
    /** The controller has {@code maxOpenRequests} open requests. */
    QUEUE_FULL,
    /** The output already has {@code maxOpenRequestsPerOutput} open requests, one per item type it waits for. */
    OUTPUT_FULL,
    /**
     * The player who asked is too far away from the block or cannot reach it, as vanilla containers check it
     * ({@code Container#stillValidBlockEntity}). Only terminals can produce this: a redstone request has no player.
     */
    OUT_OF_REACH,
    /**
     * The requested amount was not a positive number. Only terminals can produce this: the redstone path derives its
     * amount from the filter slot, which is always at least 1.
     */
    INVALID_AMOUNT,
    /**
     * The open request of this station for this item already waits for the largest amount one request may ask for, so
     * merging the repeated request into it would exceed that cap ({@code docs/warehouse-system.md} §7.2). Both entry
     * points have such a cap: a terminal passes {@code maxTerminalRequestAmount}, a warehouse output
     * {@code maxOpenRequestsPerOutput} times its filter amount. Delivered items free room again.
     */
    REQUEST_FULL,
    /**
     * The item is only producible, and the controller already runs {@code maxProductionOrders} production orders, so
     * no further one could be started for it ({@code docs/warehouse-system.md} §3.5.3).
     * <p>
     * It is told apart from {@link #NOT_IN_STOCK} because the cure is a different one: the ingredients may all be
     * there, and what the player has to do is wait for an order to finish or give one up — not go looking for an item
     * the warehouse is not missing. This mirrors {@code NoJobReason.PRODUCTION_FULL} on the planner side.
     */
    PRODUCTION_BUSY,
    /**
     * A stock rule keeps the rest of this item back from the warehouse's <b>own automation</b> (M15, issue #3): the
     * items are in stock, but they are below the reserve a warehouse stock keeper set for them, so a
     * redstone-triggered request at a warehouse output gets nothing more of them.
     * <p>
     * It is told apart from {@link #NOT_IN_STOCK} for the same reason {@link #PRODUCTION_BUSY} is: the cure is a
     * different one. Without it a player would read "not in stock" while standing in front of 412 iron ingots — the
     * masking defect M8 fixed for storage filters. A player at a terminal never sees it, because a reserve does not
     * hold anything back from them ({@code StockAccess}).
     */
    RESERVED,
    /**
     * The warehouse has <b>stopped making</b> the item, or one of the items its chain would have to make on the way
     * (the safety stop, ADR-027 extended by ADR-032): an order ended with ingredients already in a machine and nothing
     * coming back, so nothing orders that item again until a player has looked at the machine and resumed it.
     * <p>
     * It is told apart from {@link #PRODUCTION_BUSY} because waiting does not help: the cure is to go to the machine.
     * Unlike every other reason here it is not about the requested item alone — a chest can be refused because the
     * warehouse has stopped making the planks it would need ({@code PlanRefusal#PAUSED} names which one).
     */
    PRODUCTION_PAUSED,
    /**
     * A terminal click named a <b>package door</b> that is none (M27, issue #18, ADR-065): not a requesting warehouse
     * port of this terminal's own warehouse with a plain Create Packager at its back — an accepting or collecting port,
     * a port without a Packager or with a Repackager, a terminal, another warehouse's port, or a position that is not
     * loaded. Only terminals can produce this, and only for a click that named a door.
     * <p>
     * <b>Answered, never remembered</b> (ADR-065 D6): it is about the player's choice, not about the terminal, so it
     * never reaches a station's {@code lastRejection} and its goggles.
     */
    NOT_A_DOOR,
    /**
     * A terminal click named a package door whose Packager carries a Stock Link, so the Packager ignores redstone and
     * the door would never send what the crane hands it (M27, issue #18, ADR-065 D7). Answered, never remembered, like
     * {@link #NOT_A_DOOR}.
     */
    DOOR_IGNORES_REDSTONE,
    /**
     * A fill request (M31, issue #21, ADR-073): the bays hold the fluid, but the racks hold no empty container it could
     * be filled into, and no production pattern was accepted to make one. It is the more specific half of
     * {@link #NOT_IN_STOCK} — the fluid is not missing, the container is — and the cure is a different one: put empty
     * buckets into the warehouse, or draw the fluid off through a pipe at the back of a fluid bay, which needs no
     * container at all. Appended at the end: the constant travels by ordinal ({@code TerminalResultPayload}).
     */
    NO_EMPTY_CONTAINERS,
    /**
     * Package mode is on (issue #40, a server setting read at world load): the warehouse makes nothing new and hands
     * out sealed packages only. Given when the item would otherwise have been made, and for what a package-mode
     * terminal no longer does (a fluid fill). Loose stock from before the switch is still served. Appended at the end:
     * the constant travels by ordinal.
     */
    PACKAGE_MODE,
    /**
     * Package mode (issue #40, owner decision E7): a terminal click named a package door whose Packager has <b>no
     * sign</b>. A Packager always clears a box's address and writes only its sign's (ADR-065 D3, as corrected), so the
     * stored package would leave with no address at all. Answered, never remembered, like {@link #NOT_A_DOOR}.
     */
    DOOR_STRIPS_ADDRESS,
    /**
     * Package mode (issue #40, owner decision E11): a click on an address row named another destination than the
     * terminal's open address order, which has one destination for all its boxes. The player waits for it or cancels
     * it on its line. Answered, never remembered, and never given to a computer (computers ask for exact boxes).
     * Appended at the end: the constant travels by ordinal.
     */
    PACKAGE_ORDER_ELSEWHERE,
    /**
     * A fluid none of the bays hold is made only by LOCAL Recipe Selector stations without a fluid return (issue #91,
     * ADR-099 R4): nothing is ordered until a Fluid Intake is bound with the Recipe Selector.
     */
    NO_FLUID_RETURN;

    private static final String LANG_PREFIX = "gui.goggles.request_rejection.";

    /** Relative lang key of the reason text, e.g. {@code gui.goggles.request_rejection.not_in_stock}. */
    public String langKey() {
        return LANG_PREFIX + name().toLowerCase(Locale.ROOT);
    }

    /** The reason with the given save name, or empty for {@code null} or unknown names. */
    public static Optional<RequestRejection> byName(String name) {
        if (name == null)
            return Optional.empty();
        for (RequestRejection rejection : values()) {
            if (rejection.name().equals(name))
                return Optional.of(rejection);
        }
        return Optional.empty();
    }
}
