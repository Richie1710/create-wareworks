package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.warehouse.FluidRoute;

/**
 * The one scheduling rule of a Recipe Selector station (ADR-085, design §5.2): one result in the line, a switch only
 * when it is drained, FIFO between results, and deadlines that run only where something physical is awaited.
 */
class SelectorGateTest {
    private static final String LOG = "log";
    private static final String STAIRS = "stairs";
    private static final String SLAB = "slab";
    private static final String WALL = "wall";
    private static final String STATION = "station";
    private static final String RETURN = "return";
    private static final String INTAKE = "intake";
    private static final String CHOCOLATE = "create:chocolate";
    private static final String CHOCOLATE_BUCKET = "create:chocolate_bucket";
    /** The content key in small: an item order by its result, a fluid order by its fluid's bucket. */
    static final SelectorLineKey<String, String> BUCKETS =
            o -> o.itemResult().or(() -> o.resultFluid().map(f -> f + "_bucket"));
    /** A key that knows no bucket for any fluid (R6). */
    private static final SelectorLineKey<String, String> NO_BUCKETS = SelectorLineKey.items();
    private static final long START = 1000L;
    private static final long TIMEOUT = 100L;
    private static final Predicate<UUID> NOT_BLOCKED = id -> false;

    private final Supplier<UUID> lineIds = sequentialIds();

    private static Supplier<UUID> sequentialIds() {
        long[] next = {1};
        return () -> new UUID(0L, next[0]++);
    }

    /** A selector order of {@code runs} runs of one log to one {@code result}. */
    private ProductionOrder<String, String> order(String result, int runs) {
        return ProductionOrder.start(UUID.randomUUID(), STATION, ProductionPattern.of(LOG, 1, result, 1), runs,
                lineIds, START, TIMEOUT, 0L, null).withSelector(RETURN, runs);
    }

    /** {@code order} after the crane dropped {@code amount} logs at the station: it has handed something over. */
    private static ProductionOrder<String, String> delivered(ProductionOrder<String, String> order, int amount) {
        return order.withDelivered(order.lines().getFirst().id(), amount, START, TIMEOUT);
    }

    /** A drained, armed local station set to {@code selection}. */
    private static SelectorGate.StationFacts<String> local(Optional<String> selection) {
        return facts(SelectorMode.LOCAL, selection, true, Optional.empty(), false, Optional.empty(), true, true, true);
    }

    private static SelectorGate.StationFacts<String> facts(SelectorMode mode, Optional<String> selection, boolean armed,
            Optional<SelectorWait> fault, boolean hold, Optional<UUID> probe, boolean bufferEmpty,
            boolean inboundZero, boolean packagersIdle) {
        return new SelectorGate.StationFacts<>(mode, selection, armed, fault, hold, probe, bufferEmpty, inboundZero,
                packagersIdle);
    }

    /** A drained, armed local station set to {@code selection} whose fluid return has {@code fluidReturnFault}. */
    private static SelectorGate.StationFacts<String> local(Optional<String> selection, SelectorWait fluidReturnFault) {
        return new SelectorGate.StationFacts<>(SelectorMode.LOCAL, selection, true, Optional.empty(), false,
                Optional.empty(), true, true, true, Optional.of(fluidReturnFault));
    }

    private static SelectorGate.Decision<String> decide(List<ProductionOrder<String, String>> open,
            SelectorGate.StationFacts<String> facts) {
        return SelectorGate.decide(open, NOT_BLOCKED, facts, BUCKETS);
    }

    /** A selector-bound order of {@code runs} runs of one log to {@code mb} mB of {@code fluid}. */
    private ProductionOrder<String, String> fluidOrder(String fluid, int mb, int runs) {
        return unboundFluidOrder(fluid, mb, runs).withSelector(INTAKE, runs);
    }

    private ProductionOrder<String, String> unboundFluidOrder(String fluid, int mb, int runs) {
        return ProductionOrder.start(UUID.randomUUID(), STATION,
                ProductionPattern.makingFluid(List.of(new ProductionEntry<>(LOG, 1)), Set.of(), List.of(),
                        new FluidCell(fluid, mb)), runs, lineIds, START, TIMEOUT, 0L, null);
    }

    @Test
    void noOrderDecidesNothing() {
        SelectorGate.Decision<String> decision = decide(List.of(), local(Optional.of(STAIRS)));
        assertEquals(SelectorGate.Decision.empty(), decision);
        assertEquals(SelectorGate.Decision.empty(),
                decide(List.of(order(STAIRS, 1).cancelled(START)), local(Optional.empty())),
                "a finished order is no candidate");
    }

    @Test
    void anEmptySelectionSwitchesToTheHeadFirst() {
        ProductionOrder<String, String> stairs = order(STAIRS, 4);
        SelectorGate.Decision<String> decision = decide(List.of(stairs), local(Optional.empty()));
        assertEquals(Set.of(), decision.admitted(), "nothing fetches before the machine is set");
        assertEquals(Optional.of(STAIRS), decision.switchTo());
        assertEquals(SelectorWait.SWITCHING, decision.waitOf(stairs.id()));
        assertEquals(Set.of(), decision.paused(), "the head waits for something physical: its deadline runs");
        assertEquals(Optional.of(STAIRS), decision.firstResult());

        SelectorGate.Decision<String> set = decide(List.of(stairs), local(Optional.of(STAIRS)));
        assertEquals(Set.of(stairs.id()), set.admitted());
        assertEquals(Optional.empty(), set.switchTo());
        assertEquals(SelectorWait.NONE, set.waitOf(stairs.id()));
    }

    @Test
    void sameResultNeighboursFetchTogether() {
        ProductionOrder<String, String> first = order(STAIRS, 2);
        ProductionOrder<String, String> second = order(STAIRS, 3);
        SelectorGate.Decision<String> decision = decide(List.of(first, second), local(Optional.of(STAIRS)));
        assertEquals(Set.of(first.id(), second.id()), decision.admitted());
        assertEquals(Map.of(), decision.waits());
        assertEquals(Set.of(), decision.paused());
    }

    @Test
    void resultsTakeTurnsInCreationOrder() {
        ProductionOrder<String, String> a1 = order(STAIRS, 2);
        ProductionOrder<String, String> b1 = order(SLAB, 2);
        ProductionOrder<String, String> a2 = order(STAIRS, 2);

        SelectorGate.Decision<String> first = decide(List.of(a1, b1, a2), local(Optional.of(STAIRS)));
        assertEquals(Set.of(a1.id()), first.admitted(), "A2 is not next to A1, so it waits for B1");
        assertEquals(SelectorWait.BEHIND, first.waitOf(b1.id()));
        assertEquals(SelectorWait.BEHIND, first.waitOf(a2.id()));
        assertEquals(Set.of(b1.id(), a2.id()), first.paused(), "a queue never times out");

        // A1 has come back and completed: B1 is the head, nothing of another result is in the line.
        SelectorGate.Decision<String> second = decide(List.of(b1, a2), local(Optional.of(STAIRS)));
        assertEquals(Set.of(), second.admitted());
        assertEquals(Optional.of(SLAB), second.switchTo());
        assertEquals(SelectorWait.SWITCHING, second.waitOf(b1.id()));
        assertEquals(SelectorWait.BEHIND, second.waitOf(a2.id()), "A2 runs after B1, not before it");

        SelectorGate.Decision<String> third = decide(List.of(b1, a2), local(Optional.of(SLAB)));
        assertEquals(Set.of(b1.id()), third.admitted());
        assertEquals(SelectorWait.BEHIND, third.waitOf(a2.id()));

        SelectorGate.Decision<String> fourth = decide(List.of(a2), local(Optional.of(SLAB)));
        assertEquals(Optional.of(STAIRS), fourth.switchTo());
    }

    @Test
    void aNewOrderOfAnotherResultIsHeldInTheSameCall() {
        ProductionOrder<String, String> stairs = delivered(order(STAIRS, 4), 1);
        ProductionOrder<String, String> slab = order(SLAB, 4);
        SelectorGate.Decision<String> decision = decide(List.of(stairs, slab), local(Optional.of(STAIRS)));
        assertEquals(Set.of(stairs.id()), decision.admitted());
        assertFalse(decision.admitted().contains(slab.id()), "no tick passes before the newcomer is held");
        assertEquals(SelectorWait.BEHIND, decision.waitOf(slab.id()));
        assertEquals(Optional.empty(), decision.switchTo());
    }

    @Test
    void aSwitchWaitsForTheLineToDrainInReasonOrder() {
        ProductionOrder<String, String> slab = order(SLAB, 2);
        ProductionOrder<String, String> engagedStairs = delivered(order(STAIRS, 4), 2);
        // The stairs order is engaged but behind the slab order (another station's chain could do that): its lane is
        // kept, and the slab order may not switch while stairs are in the line.
        SelectorGate.Decision<String> busy = decide(List.of(slab, engagedStairs),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), false,
                        false, false));
        assertEquals(SelectorWait.LINE_BUSY, busy.waitOf(slab.id()), "first reason: another result in the line");
        assertEquals(Set.of(engagedStairs.id()), busy.admitted());

        ProductionOrder<String, String> trimmed = engagedStairs.trimmedToDelivered(START, TIMEOUT);
        assertTrue(trimmed.isOpen() && trimmed.engaged());
        assertEquals(SelectorWait.LINE_BUSY, decide(List.of(slab, trimmed), local(Optional.of(STAIRS)))
                .waitOf(slab.id()), "a trimmed order still holds the line");

        assertEquals(SelectorWait.BUFFER_NOT_EMPTY, decide(List.of(slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), false,
                        false, false)).waitOf(slab.id()));
        assertEquals(SelectorWait.CRANE_INBOUND, decide(List.of(slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), true,
                        false, false)).waitOf(slab.id()));
        SelectorGate.Decision<String> packager = decide(List.of(slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), true,
                        true, false));
        assertEquals(SelectorWait.PACKAGER_BUSY, packager.waitOf(slab.id()));
        assertEquals(Optional.empty(), packager.switchTo());
        assertEquals(Set.of(), packager.paused(), "the head runs its deadline while it waits for something physical");

        SelectorGate.Decision<String> localIgnoresPackagers = decide(List.of(slab),
                facts(SelectorMode.LOCAL, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), true,
                        true, false));
        assertEquals(Optional.of(SLAB), localIgnoresPackagers.switchTo());

        SelectorGate.Decision<String> drained = decide(List.of(slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), true,
                        true, true));
        assertEquals(Optional.of(SLAB), drained.switchTo());
        assertEquals(SelectorWait.SWITCHING, drained.waitOf(slab.id()));
    }

    @Test
    void aStationFaultStopsTheSwitchAfterThePhysicalReasons() {
        ProductionOrder<String, String> slab = order(SLAB, 2);
        SelectorGate.Decision<String> noPackager = decide(List.of(slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.of(SelectorWait.NO_PACKAGER), false,
                        Optional.empty(), true, true, true));
        assertEquals(SelectorWait.NO_PACKAGER, noPackager.waitOf(slab.id()));
        assertEquals(Optional.empty(), noPackager.switchTo());
        assertEquals(Set.of(), noPackager.paused(), "a fault at the non-engaged head keeps its deadline running");

        assertEquals(SelectorWait.BUFFER_NOT_EMPTY, decide(List.of(slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.of(SelectorWait.NO_PACKAGER), false,
                        Optional.empty(), false, true, true)).waitOf(slab.id()));
    }

    @Test
    void aLocalStationThatIsNotArmedAdmitsNothing() {
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> arming = decide(List.of(stairs),
                facts(SelectorMode.LOCAL, Optional.of(STAIRS), false, Optional.empty(), false, Optional.empty(), true,
                        true, true));
        assertEquals(Set.of(), arming.admitted());
        assertEquals(SelectorWait.ARMING, arming.waitOf(stairs.id()));
        assertEquals(Set.of(), arming.paused(), "the head runs its deadline");

        SelectorGate.Decision<String> noSelector = decide(List.of(stairs),
                facts(SelectorMode.LOCAL, Optional.of(STAIRS), false, Optional.of(SelectorWait.NO_SELECTOR), false,
                        Optional.empty(), true, true, true));
        assertEquals(Set.of(), noSelector.admitted());
        assertEquals(SelectorWait.NO_SELECTOR, noSelector.waitOf(stairs.id()));

        SelectorGate.Decision<String> firstSwitch = decide(List.of(stairs),
                facts(SelectorMode.LOCAL, Optional.empty(), false, Optional.empty(), false, Optional.empty(), true,
                        true, true));
        assertEquals(Optional.of(STAIRS), firstSwitch.switchTo(), "arming is what a switch does, so it may start one");
        assertEquals(SelectorWait.SWITCHING, firstSwitch.waitOf(stairs.id()));
    }

    /**
     * Issue #72: an order of fluid only whose fluid already stood in the station's tank is served from the start, but it
     * has not had its turn. It must neither stop the head of another result nor take the line without a switch.
     */
    @Test
    void residueOfAQueuedOrderNeverHoldsTheLine() {
        ProductionOrder<String, String> bars = ProductionOrder.start(UUID.randomUUID(), STATION,
                new ProductionPattern<>(List.of(), new ProductionEntry<>(WALL, 1), Set.of(),
                        List.of(new FluidCell("minecraft:lava", 1000))), 1,
                List.of(NodeLine.fluid("lava_bucket", 1000L, "minecraft:lava", FluidRoute.TANK)), lineIds, START,
                TIMEOUT, 0L, null, 0L).withSelector(RETURN, 1);
        ProductionOrder<String, String> served = bars.withCredited(bars.lines().getFirst().id(), 1000, START, TIMEOUT);
        assertEquals(ProductionOrderState.DELIVERED, served.state());
        ProductionOrder<String, String> slab = order(SLAB, 2);

        SelectorGate.Decision<String> running = decide(List.of(slab, served), local(Optional.of(SLAB)));
        assertEquals(Set.of(slab.id()), running.admitted(), "the head fetches");
        assertEquals(SelectorWait.BEHIND, running.waitOf(served.id()));
        assertEquals(Optional.of(SLAB), decide(List.of(slab, served), local(Optional.of(STAIRS))).switchTo(),
                "and the line switches to the head");
        assertEquals(Optional.of(SLAB), decide(List.of(slab, served), local(Optional.empty())).switchTo());

        assertEquals(Optional.of(WALL), decide(List.of(served), local(Optional.of(SLAB))).switchTo(), "then its turn");
        SelectorGate.Decision<String> own = decide(List.of(slab, served), local(Optional.of(WALL)));
        assertEquals(Set.of(served.id()), own.admitted(), "on its own line it is in the machine and keeps it");
        assertEquals(SelectorWait.LINE_BUSY, own.waitOf(slab.id()));
    }

    @Test
    void aBusyMachineKeepsTheSwitchPendingAndTheLaneRunning() {
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        ProductionOrder<String, String> slab = order(SLAB, 2);
        SelectorGate.StationFacts<String> busy = facts(SelectorMode.LOCAL, Optional.of(STAIRS), false,
                Optional.of(SelectorWait.MACHINE_BUSY), false, Optional.empty(), true, true, true);
        SelectorGate.Decision<String> lane = decide(List.of(stairs, slab), busy);
        assertEquals(Set.of(stairs.id()), lane.admitted(), "a working machine does not stop its own lane");

        SelectorGate.Decision<String> pending = decide(List.of(slab), busy);
        assertEquals(Optional.of(SLAB), pending.switchTo(), "kept, so the switch is retried once the saw runs empty");
        assertEquals(SelectorWait.MACHINE_BUSY, pending.waitOf(slab.id()));
        assertEquals(Set.of(), pending.paused());
    }

    @Test
    void aChainWithTwoResultsAtOneStationNeverDeadlocks() {
        ProductionOrder<String, String> parent = order(WALL, 1);
        ProductionOrder<String, String> child = order(SLAB, 2);
        Predicate<UUID> parentBlocked = parent.id()::equals;
        for (List<ProductionOrder<String, String>> open : List.of(List.of(parent, child), List.of(child, parent))) {
            SelectorGate.Decision<String> first = SelectorGate.decide(open, parentBlocked, local(Optional.empty()), BUCKETS);
            assertEquals(Optional.of(SLAB), first.switchTo(), "the child gets the lane");
            assertFalse(first.waits().containsKey(parent.id()), "a blocked parent is no candidate");

            ProductionOrder<String, String> working = delivered(child, 1);
            List<ProductionOrder<String, String>> running = open.getFirst() == parent ? List.of(parent, working)
                    : List.of(working, parent);
            assertEquals(Set.of(working.id()),
                    SelectorGate.decide(running, parentBlocked, local(Optional.of(SLAB)), BUCKETS).admitted());

            // The child completed: the parent is unblocked and nothing of another result is engaged.
            SelectorGate.Decision<String> after = SelectorGate.decide(List.of(parent), NOT_BLOCKED,
                    local(Optional.of(SLAB)), BUCKETS);
            assertEquals(Optional.of(WALL), after.switchTo());
        }
    }

    @Test
    void anEngagedOrderOfTheSelectionKeepsFetchingWhenAnOlderOrderBecomesHead() {
        ProductionOrder<String, String> parent = order(WALL, 1);
        ProductionOrder<String, String> stairs = delivered(order(STAIRS, 4), 1);
        SelectorGate.Decision<String> decision = decide(List.of(parent, stairs), local(Optional.of(STAIRS)));
        assertEquals(Set.of(stairs.id()), decision.admitted());
        assertEquals(SelectorWait.LINE_BUSY, decision.waitOf(parent.id()));
        assertEquals(Set.of(parent.id()), decision.paused(), "waiting for another result's line is a queue");
        assertEquals(Optional.empty(), decision.switchTo());
        assertEquals(Optional.of(STAIRS), decision.firstResult());
    }

    /**
     * Review fix (conservation 2): a station that lost its selection while an order is engaged (a selector registered
     * again mid-run) restores the selection to the engaged order's result at once, although its buffer still holds that
     * order's logs. Without the rule the engaged order waited BEHIND the older head, which waited LINE_BUSY for it, and
     * neither ever moved nor timed out.
     */
    @Test
    void anEmptySelectionWithAnEngagedOrderGoesBackToItsResult() {
        ProductionOrder<String, String> parent = order(WALL, 1);
        ProductionOrder<String, String> stairs = delivered(order(STAIRS, 4), 1);
        SelectorGate.StationFacts<String> lost = facts(SelectorMode.LOCAL, Optional.empty(), false, Optional.empty(),
                false, Optional.empty(), false, false, true);
        SelectorGate.Decision<String> decision = decide(List.of(parent, stairs), lost);
        assertEquals(Optional.of(STAIRS), decision.switchTo(), "back to the result in the line, buffer or not");
        assertEquals(Set.of(), decision.admitted(), "nothing fetches before the machine is confirmed");
        assertEquals(SelectorWait.SWITCHING, decision.waitOf(stairs.id()));
        assertEquals(SelectorWait.BEHIND, decision.waitOf(parent.id()));
        assertEquals(Set.of(parent.id(), stairs.id()), decision.paused());
        assertEquals(Optional.of(STAIRS), decision.firstResult());

        SelectorGate.Decision<String> faulted = decide(List.of(parent, stairs), facts(SelectorMode.LOCAL,
                Optional.empty(), false, Optional.of(SelectorWait.NO_SELECTOR), false, Optional.empty(), false, true,
                true));
        assertEquals(SelectorWait.NO_SELECTOR, faulted.waitOf(stairs.id()), "a fault still says why");

        SelectorGate.Decision<String> restored = decide(List.of(parent, stairs), local(Optional.of(STAIRS)));
        assertEquals(Set.of(stairs.id()), restored.admitted(), "and once restored the engaged order fetches again");
        assertEquals(SelectorWait.LINE_BUSY, restored.waitOf(parent.id()));
    }

    @Test
    void aHoldStopsTheWholeStation() {
        ProductionOrder<String, String> stairs = delivered(order(STAIRS, 4), 1);
        ProductionOrder<String, String> slab = order(SLAB, 2);
        SelectorGate.Decision<String> decision = decide(List.of(stairs, slab),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.empty(), true, Optional.empty(), true,
                        true, true));
        assertEquals(Set.of(), decision.admitted());
        assertEquals(Map.of(stairs.id(), SelectorWait.HOLD, slab.id(), SelectorWait.HOLD), decision.waits());
        assertEquals(Set.of(stairs.id(), slab.id()), decision.paused(), "no deadline runs under a hold");
        assertEquals(Optional.empty(), decision.switchTo());
        assertEquals(Optional.of(STAIRS), decision.firstResult(), "the selection is kept");
    }

    @Test
    void anEngagedOrderStoppedByAFaultIsPaused() {
        ProductionOrder<String, String> stairs = delivered(order(STAIRS, 4), 1);
        SelectorGate.Decision<String> decision = decide(List.of(stairs),
                facts(SelectorMode.SLIPS, Optional.of(STAIRS), true, Optional.of(SelectorWait.PACKAGER_LINKED), false,
                        Optional.empty(), true, true, true));
        assertEquals(Set.of(), decision.admitted());
        assertEquals(SelectorWait.PACKAGER_LINKED, decision.waitOf(stairs.id()));
        assertEquals(Set.of(stairs.id()), decision.paused(), "its ingredients are in the line: it waits for the player");
    }

    @Test
    void theProbeFetchesOneRunAndHoldsTheRestUntilItsFirstResult() {
        ProductionOrder<String, String> probe = order(STAIRS, 8);
        ProductionOrder<String, String> next = order(STAIRS, 8);
        SelectorGate.StationFacts<String> probing = facts(SelectorMode.SLIPS, Optional.of(STAIRS), true,
                Optional.empty(), false, Optional.of(probe.id()), true, true, true);
        SelectorGate.Decision<String> first = decide(List.of(probe, next), probing);
        assertEquals(Set.of(probe.id()), first.admitted());
        assertEquals(Map.of(probe.id(), 1), first.runCaps());
        assertEquals(SelectorWait.PROBE_ONE_RUN, first.waitOf(probe.id()));
        assertEquals(SelectorWait.PROBE_BEHIND, first.waitOf(next.id()));
        assertEquals(Set.of(next.id()), first.paused());

        ProductionOrder<String, String> cameBack = delivered(probe, 1).withStored(1L, START, TIMEOUT);
        assertEquals(1L, cameBack.produced());
        SelectorGate.Decision<String> lifted = decide(List.of(cameBack, next), probing);
        assertEquals(Set.of(cameBack.id(), next.id()), lifted.admitted());
        assertEquals(Map.of(), lifted.runCaps());
        assertEquals(Set.of(), lifted.paused());
    }

    @Test
    void onlyTheNonEngagedHeadWaitingForSomethingPhysicalRunsItsDeadline() {
        ProductionOrder<String, String> slab = order(SLAB, 2);
        ProductionOrder<String, String> wall = order(WALL, 2);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> decision = decide(List.of(slab, wall, stairs),
                facts(SelectorMode.LOCAL, Optional.of(STAIRS), true, Optional.empty(), false, Optional.empty(), false,
                        true, true));
        assertEquals(SelectorWait.BUFFER_NOT_EMPTY, decision.waitOf(slab.id()));
        assertEquals(SelectorWait.BEHIND, decision.waitOf(wall.id()));
        assertEquals(SelectorWait.BEHIND, decision.waitOf(stairs.id()), "not next to the head: no lane of its own");
        assertEquals(Set.of(wall.id(), stairs.id()), decision.paused());
        assertEquals(Set.of(), decision.admitted());
        assertEquals(Optional.of(SLAB), decision.firstResult());
    }

    @Test
    void aStationWithoutSelectorAdmitsEveryCandidate() {
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        ProductionOrder<String, String> slab = order(SLAB, 2);
        SelectorGate.Decision<String> decision = decide(List.of(stairs, slab),
                facts(SelectorMode.NONE, Optional.empty(), false, Optional.empty(), false, Optional.empty(), false,
                        false, false));
        assertEquals(Set.of(stairs.id(), slab.id()), decision.admitted());
        assertEquals(Map.of(), decision.waits());
        assertEquals(Optional.empty(), decision.switchTo());
    }

    /**
     * Issue #82, ADR-096 P1a, kept by issue #91 (R7): an unbound fluid order still open at a selecting station (created
     * before the selector was switched on) runs outside the gate: admitted, never the head of a switch, stopped only by
     * a hold, and while it has something in the line it keeps the line from switching.
     */
    @Test
    void anUnboundFluidOrderRunsOutsideTheGate() {
        ProductionOrder<String, String> chocolate = ProductionOrder.start(UUID.randomUUID(), STATION,
                ProductionPattern.makingFluid(List.of(new ProductionEntry<>(LOG, 1)), Set.of(), List.of(),
                        new FluidCell("create:chocolate", 250)), 2, lineIds, START, TIMEOUT, 0L, null);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);

        SelectorGate.Decision<String> alone = decide(List.of(chocolate), local(Optional.empty()));
        assertEquals(Set.of(chocolate.id()), alone.admitted());
        assertEquals(Optional.empty(), alone.switchTo(), "a fluid is nothing the line could be set to");

        SelectorGate.Decision<String> withStairs = decide(List.of(chocolate, stairs), local(Optional.empty()));
        assertTrue(withStairs.admitted().contains(chocolate.id()));
        assertEquals(Optional.of(STAIRS), withStairs.switchTo(), "the first item order is the head");

        ProductionOrder<String, String> inLine = delivered(chocolate, 1);
        SelectorGate.Decision<String> busy = decide(List.of(inLine, stairs), local(Optional.of(SLAB)));
        assertEquals(Optional.empty(), busy.switchTo(), "the fluid order's ingredients are in the line");
        assertEquals(SelectorWait.LINE_BUSY, busy.waitOf(stairs.id()));

        SelectorGate.Decision<String> held = decide(List.of(chocolate, stairs), facts(SelectorMode.LOCAL,
                Optional.of(STAIRS), true, Optional.empty(), true, Optional.empty(), true, true, true));
        assertEquals(Set.of(), held.admitted());
        assertEquals(SelectorWait.HOLD, held.waitOf(chocolate.id()));
        assertTrue(held.paused().contains(chocolate.id()));
    }

    // --- Fluid orders in the gate (issue #91, ADR-099) ---

    @Test
    void aBoundFluidOrderSwitchesTheLineToItsBucket() {
        ProductionOrder<String, String> chocolate = fluidOrder(CHOCOLATE, 250, 2);
        SelectorGate.Decision<String> decision = decide(List.of(chocolate), local(Optional.empty()));
        assertEquals(Optional.of(CHOCOLATE_BUCKET), decision.switchTo());
        assertEquals(SelectorWait.SWITCHING, decision.waitOf(chocolate.id()));
        assertEquals(Set.of(), decision.admitted());
        assertEquals(Optional.of(CHOCOLATE_BUCKET), decision.firstResult());

        SelectorGate.Decision<String> set = decide(List.of(chocolate), local(Optional.of(CHOCOLATE_BUCKET)));
        assertEquals(Set.of(chocolate.id()), set.admitted());
        assertEquals(Optional.empty(), set.switchTo());
    }

    @Test
    void fluidAndItemOrdersQueueFifo() {
        ProductionOrder<String, String> chocolate = fluidOrder(CHOCOLATE, 250, 2);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> fluidFirst = decide(List.of(chocolate, stairs),
                local(Optional.of(CHOCOLATE_BUCKET)));
        assertEquals(Set.of(chocolate.id()), fluidFirst.admitted());
        assertEquals(SelectorWait.BEHIND, fluidFirst.waitOf(stairs.id()));
        assertTrue(fluidFirst.paused().contains(stairs.id()));

        SelectorGate.Decision<String> itemFirst = decide(List.of(stairs, chocolate), local(Optional.of(STAIRS)));
        assertEquals(Set.of(stairs.id()), itemFirst.admitted());
        assertEquals(SelectorWait.BEHIND, itemFirst.waitOf(chocolate.id()));
        assertTrue(itemFirst.paused().contains(chocolate.id()));
    }

    /** R1: a fluid order whose fluid return is missing is skipped, so the item order behind it is the head. */
    @Test
    void aFluidOrderWithoutItsReturnIsSkippedNotHead() {
        for (SelectorWait fault : List.of(SelectorWait.NO_FLUID_RETURN, SelectorWait.FLUID_RETURN_MISSING)) {
            ProductionOrder<String, String> chocolate = fluidOrder(CHOCOLATE, 250, 2);
            ProductionOrder<String, String> stairs = order(STAIRS, 2);
            SelectorGate.Decision<String> empty = decide(List.of(chocolate, stairs), local(Optional.empty(), fault));
            assertEquals(Optional.of(STAIRS), empty.switchTo(), fault + ": the item order is the head");
            assertEquals(fault, empty.waitOf(chocolate.id()));
            assertTrue(empty.paused().contains(chocolate.id()), "no deadline runs for a missing fluid return");
            assertFalse(empty.admitted().contains(chocolate.id()));

            SelectorGate.Decision<String> set = decide(List.of(chocolate, stairs),
                    local(Optional.of(STAIRS), fault));
            assertEquals(Set.of(stairs.id()), set.admitted());
            assertEquals(fault, set.waitOf(chocolate.id()));
            assertTrue(set.paused().contains(chocolate.id()));
        }
    }

    /** R1: a fluid order in the line keeps it while its return is missing, but fetches nothing. */
    @Test
    void aFluidOrderInLineKeepsTheLineWhileItsReturnIsMissing() {
        ProductionOrder<String, String> chocolate = delivered(fluidOrder(CHOCOLATE, 250, 2), 1);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> decision = decide(List.of(chocolate, stairs),
                local(Optional.of(CHOCOLATE_BUCKET), SelectorWait.FLUID_RETURN_MISSING));
        assertFalse(decision.admitted().contains(chocolate.id()));
        assertEquals(SelectorWait.FLUID_RETURN_MISSING, decision.waitOf(chocolate.id()));
        assertTrue(decision.paused().contains(chocolate.id()), "in the line: it waits for the player");
        assertEquals(Optional.empty(), decision.switchTo());
        assertEquals(SelectorWait.BEHIND, decision.waitOf(stairs.id()));
        assertFalse(decision.admitted().contains(stairs.id()));
    }

    /** R2: a fluid order engaged by fluid standing in the station's tank is in the line only on its own bucket. */
    @Test
    void aFluidOrderEngagedByStandingFluidIsInLineOnlyOnItsBucket() {
        ProductionPattern<String> fromMilk = ProductionPattern.makingFluid(List.of(), Set.of(),
                List.of(new FluidCell("create:milk", 250)), new FluidCell(CHOCOLATE, 250));
        ProductionOrder<String, String> start = ProductionOrder.start(UUID.randomUUID(), STATION, fromMilk, 1,
                List.of(NodeLine.fluid("milk_bucket", 250L, "create:milk", FluidRoute.TANK)), lineIds, START,
                TIMEOUT, 0L, null, 0L).withSelector(INTAKE, 1);
        ProductionOrder<String, String> o = start.withCredited(start.lines().getFirst().id(), 250, START, TIMEOUT);
        assertTrue(o.engaged(), "the milk that stood in the tank pays for it");
        assertFalse(o.handedOver(), "no trip handed anything over");

        assertTrue(SelectorGate.inLine(o, Optional.of(CHOCOLATE_BUCKET), BUCKETS));
        assertFalse(SelectorGate.inLine(o, Optional.of(STAIRS), BUCKETS));

        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> decision = decide(List.of(o, stairs), local(Optional.of(CHOCOLATE_BUCKET)));
        assertTrue(decision.admitted().contains(o.id()));
        assertFalse(decision.admitted().contains(stairs.id()));
        SelectorWait stairsWait = decision.waitOf(stairs.id());
        assertTrue(stairsWait == SelectorWait.LINE_BUSY || stairsWait == SelectorWait.BEHIND, stairsWait.name());
    }

    /** R6: a fluid order whose fluid has no bucket can never be selected: paused, never the head. */
    @Test
    void aFluidOrderWithoutABucketIsPausedNotHead() {
        ProductionOrder<String, String> chocolate = fluidOrder(CHOCOLATE, 250, 2);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> decision = SelectorGate.decide(List.of(chocolate, stairs), NOT_BLOCKED,
                local(Optional.empty()), NO_BUCKETS);
        assertEquals(SelectorWait.FLUID_NO_BUCKET, decision.waitOf(chocolate.id()));
        assertTrue(decision.paused().contains(chocolate.id()));
        assertFalse(decision.admitted().contains(chocolate.id()));
        assertEquals(Optional.of(STAIRS), decision.switchTo());
    }

    /** R6, in the line: it keeps the line from switching, but is never the head. */
    @Test
    void anInLineFluidOrderWithoutABucketKeepsTheLineButIsNeverHead() {
        ProductionOrder<String, String> chocolate = delivered(fluidOrder(CHOCOLATE, 250, 2), 1);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        for (Optional<String> selection : List.of(Optional.of(SLAB), Optional.<String>empty())) {
            SelectorGate.Decision<String> decision = SelectorGate.decide(List.of(chocolate, stairs), NOT_BLOCKED,
                    local(selection), NO_BUCKETS);
            assertEquals(SelectorWait.FLUID_NO_BUCKET, decision.waitOf(chocolate.id()), selection.toString());
            assertTrue(decision.paused().contains(chocolate.id()));
            assertFalse(decision.admitted().contains(chocolate.id()));
            assertEquals(Optional.empty(), decision.switchTo(), "nothing restores or switches: " + selection);
            assertEquals(SelectorWait.LINE_BUSY, decision.waitOf(stairs.id()), selection.toString());
            assertFalse(decision.admitted().contains(stairs.id()));
        }
    }

    /** R1, R6: when every candidate is a faulted fluid order the early return still says why each waits. */
    @Test
    void everyCandidateAFaultedFluidOrderLeavesTheirWaits() {
        SelectorLineKey<String, String> noMudBucket = o -> o.itemResult()
                .or(() -> o.resultFluid().filter(f -> !f.equals("mud")).map(f -> f + "_bucket"));
        ProductionOrder<String, String> chocolate = fluidOrder(CHOCOLATE, 250, 2);
        ProductionOrder<String, String> mud = fluidOrder("mud", 250, 1);
        Optional<String> selection = Optional.of(SLAB);
        SelectorGate.Decision<String> decision = SelectorGate.decide(List.of(chocolate, mud), NOT_BLOCKED,
                local(selection, SelectorWait.FLUID_RETURN_MISSING), noMudBucket);
        assertEquals(Set.of(), decision.admitted());
        assertEquals(SelectorWait.FLUID_RETURN_MISSING, decision.waitOf(chocolate.id()));
        assertEquals(SelectorWait.FLUID_NO_BUCKET, decision.waitOf(mud.id()));
        assertEquals(Set.of(chocolate.id(), mud.id()), decision.paused());
        assertEquals(Optional.empty(), decision.switchTo());
        assertEquals(selection, decision.firstResult());
    }

    /** R7: an unbound fluid order never sets the line, nor restores it. */
    @Test
    void anUnboundFluidOrderIsNeverASwitchTarget() {
        ProductionOrder<String, String> chocolate = unboundFluidOrder(CHOCOLATE, 250, 2);
        ProductionOrder<String, String> stairs = order(STAIRS, 2);
        SelectorGate.Decision<String> alone = decide(List.of(chocolate), local(Optional.empty()));
        assertEquals(Set.of(chocolate.id()), alone.admitted());
        assertEquals(Optional.empty(), alone.switchTo());

        ProductionOrder<String, String> handed = delivered(chocolate, 1);
        assertEquals(Optional.empty(), decide(List.of(handed), local(Optional.empty())).switchTo(),
                "an unbound fluid order never restores the line");
        assertEquals(Optional.of(STAIRS), decide(List.of(chocolate, stairs), local(Optional.empty())).switchTo());
        assertEquals(SelectorWait.LINE_BUSY,
                decide(List.of(handed, stairs), local(Optional.of(SLAB))).waitOf(stairs.id()),
                "it still keeps the line");
    }

    @Test
    void stationFactsRefusesAnotherFluidReturnFault() {
        assertThrows(IllegalArgumentException.class, () -> new SelectorGate.StationFacts<String>(SelectorMode.LOCAL,
                Optional.empty(), true, Optional.empty(), false, Optional.empty(), true, true, true,
                Optional.of(SelectorWait.HOLD)));
    }
}
