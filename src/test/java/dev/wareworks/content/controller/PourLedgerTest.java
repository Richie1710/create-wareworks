package dev.wareworks.content.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.warehouse.LocationKind;

/**
 * {@link PourLedger} (issue #70, ADR-093): what the open tank lines and the pour trips of a warehouse have promised, in
 * millibuckets. A pour is <b>reserved at its bay</b> until the crane has pumped, then <b>held</b> in its tank; it is
 * <b>inbound</b> to its station in both stages, and the fluid a line still owes the bays is its remainder less what the
 * tanks already hold for it.
 */
class PourLedgerTest {
    private static final String WATER_BUCKET = "water_bucket";
    private static final String LAVA_BUCKET = "lava_bucket";
    private static final String WATER = "water";
    private static final String LAVA = "lava";
    private static final String BAY = "bay";
    private static final String OTHER_BAY = "other_bay";
    private static final String STATION = "station";
    private static final UUID WATER_LINE = new UUID(0L, 1L);
    private static final UUID LAVA_LINE = new UUID(0L, 2L);
    private static final UUID FOREIGN_LINE = new UUID(0L, 3L);

    private static PourLedger.Line<String, String, String> waterLine(int remainingMb) {
        return new PourLedger.Line<>(WATER_LINE, WATER_BUCKET, WATER, STATION, remainingMb);
    }

    private static PourLedger.Line<String, String, String> lavaLine(int remainingMb) {
        return new PourLedger.Line<>(LAVA_LINE, LAVA_BUCKET, LAVA, STATION, remainingMb);
    }

    private static TransportJob<String, String> pour(UUID line, String bay, String key, int mb) {
        return TransportJob.pour(UUID.randomUUID(), bay, STATION, key, mb, line);
    }

    @Test
    void unpickedPourReservesAtItsBay() {
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(waterLine(750)),
                List.of(pour(WATER_LINE, BAY, WATER_BUCKET, 500)));
        assertEquals(500L, ledger.reservedAtBay(BAY), "a planned pour holds its millibuckets at its bay");
        assertEquals(0L, ledger.reservedAtBay(OTHER_BAY));
        assertEquals(750L, ledger.owedFluid(WATER), "nothing is in a tank yet: the line owes all of it");
        assertEquals(500L, ledger.inFlight(WATER_LINE));
        assertFalse(ledger.isEmpty());
    }

    @Test
    void pickedPourIsHeldNotReserved() {
        TransportJob<String, String> picked = pour(WATER_LINE, BAY, WATER_BUCKET, 500).withPicked(500);
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(waterLine(750)), List.of(picked));
        assertEquals(0L, ledger.reservedAtBay(BAY), "the pump took it out of the bay");
        assertEquals(500L, ledger.inFlight(WATER_LINE), "it is still on its way");
        assertEquals(250L, ledger.owedFluid(WATER), "the bays still owe what no tank holds");
    }

    @Test
    void owedFluidIsRemainingMinusHeld() {
        TransportJob<String, String> held = pour(WATER_LINE, BAY, WATER_BUCKET, 1000).withPicked(1000);
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(waterLine(600)), List.of(held));
        assertEquals(0L, ledger.owedFluid(WATER), "never negative");
        PourLedger<String, String, String> two = PourLedger.of(List.of(waterLine(600), lavaLine(300)),
                List.of(pour(WATER_LINE, BAY, WATER_BUCKET, 400).withPicked(400)));
        assertEquals(200L, two.owedFluid(WATER));
        assertEquals(300L, two.owedFluid(LAVA));
    }

    @Test
    void inboundCountsBothStages() {
        TransportJob<String, String> planned = pour(WATER_LINE, BAY, WATER_BUCKET, 300);
        TransportJob<String, String> held = pour(WATER_LINE, OTHER_BAY, WATER_BUCKET, 200).withPicked(200);
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(waterLine(1000)), List.of(planned, held));
        assertEquals(500L, ledger.inboundAt(STATION, WATER), "planned and held both come to the station");
        assertEquals(0L, ledger.inboundAt(STATION, LAVA));
        assertEquals(0L, ledger.inboundAt(BAY, WATER), "a bay is no station");
        // Partly poured: only what is still in the tank is on its way.
        TransportJob<String, String> partly = held.plusDelivered(150);
        assertEquals(50L, PourLedger.of(List.of(waterLine(850)), List.of(partly)).inboundAt(STATION, WATER));
    }

    /** Fluid rerouted back into a bay goes to no station: the line still owes all of it out of the bays. */
    @Test
    void aPourReroutedToABayLowersNothing() {
        TransportJob<String, String> back = pour(WATER_LINE, BAY, WATER_BUCKET, 500).withPicked(500)
                .withTarget(OTHER_BAY, LocationKind.STORAGE);
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(waterLine(750)), List.of(back));
        assertEquals(750L, ledger.owedFluid(WATER), "the fluid on its way back is no part of the line");
        assertEquals(0L, ledger.inFlight(WATER_LINE));
        assertEquals(0L, ledger.inboundAt(STATION, WATER));
    }

    @Test
    void jobsOfOtherLinesAreIgnored() {
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(waterLine(750)),
                List.of(pour(FOREIGN_LINE, BAY, WATER_BUCKET, 500),
                        TransportJob.fill(UUID.randomUUID(), "rack", BAY, "bucket", 1, WATER_LINE)));
        assertEquals(0L, ledger.reservedAtBay(BAY), "a pour of an unknown line and a fill trip reserve nothing here");
        assertEquals(0L, ledger.inboundAt(STATION, WATER));
        assertEquals(0L, ledger.inFlight(FOREIGN_LINE));
        assertEquals(750L, ledger.owedFluid(WATER));
        assertTrue(PourLedger.<String, String, String>of(List.of(), List.of()).isEmpty());
    }

    /**
     * Water waits as a line with no trip and lava is poured to the same station: only lava claims a compartment, before
     * and after the pump, and nothing once it is delivered.
     */
    @Test
    void inboundFluidsClaimEmptyCompartments() {
        TransportJob<String, String> lava = pour(LAVA_LINE, BAY, LAVA_BUCKET, 1000);
        List<PourLedger.Line<String, String, String>> lines = List.of(waterLine(750), lavaLine(1000));
        assertEquals(Set.of(LAVA), PourLedger.of(lines, List.of(lava)).inboundFluids(STATION), "planned");
        TransportJob<String, String> picked = lava.withPicked(1000);
        assertEquals(Set.of(LAVA), PourLedger.of(lines, List.of(picked)).inboundFluids(STATION), "in the tank");
        TransportJob<String, String> delivered = picked.plusDelivered(1000);
        assertEquals(Set.of(), PourLedger.of(List.of(waterLine(750)), List.of(delivered)).inboundFluids(STATION),
                "poured");
        assertEquals(Set.of(), PourLedger.of(lines, List.of()).inboundFluids(STATION), "a line alone claims nothing");
    }

    private static final String OUTPUT = "output";
    private static final UUID DEMAND = new UUID(0L, 4L);

    private static PourLedger.Line<String, String, String> outputLine(int remainingMb) {
        return new PourLedger.Line<>(DEMAND, WATER_BUCKET, WATER, OUTPUT, remainingMb);
    }

    private static TransportJob<String, String> deliver(String bay, int mb) {
        return TransportJob.tankDeliver(UUID.randomUUID(), bay, OUTPUT, WATER_BUCKET, mb, DEMAND);
    }

    /** A delivery to a fluid output (issue #77) is booked exactly like a pour to a station. */
    @Test
    void deliverTripsCountLikePours() {
        TransportJob<String, String> planned = deliver(BAY, 600);
        PourLedger<String, String, String> before = PourLedger.of(List.of(outputLine(1000)), List.of(planned));
        assertEquals(600L, before.reservedAtBay(BAY), "reserved at the bay before the pump");
        assertEquals(600L, before.inboundAt(OUTPUT, WATER), "inbound to the output");
        assertEquals(600L, before.inFlight(DEMAND));
        assertEquals(1000L, before.owedFluid(WATER), "nothing in a tank yet");
        PourLedger<String, String, String> after = PourLedger.of(List.of(outputLine(1000)),
                List.of(planned.withPicked(600)));
        assertEquals(0L, after.reservedAtBay(BAY));
        assertEquals(600L, after.inboundAt(OUTPUT, WATER));
        assertEquals(600L, after.inFlight(DEMAND));
        assertEquals(400L, after.owedFluid(WATER), "the bays still owe what no tank holds");
    }

    /** An output whose chunk is unloaded has no line, but its planned delivery still holds its bay fluid. */
    @Test
    void unpickedDeliverWithoutALineStillReservesItsBay() {
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(), List.of(deliver(BAY, 700)));
        assertEquals(700L, ledger.reservedAtBay(BAY));
        assertEquals(0L, ledger.inFlight(DEMAND), "no line: nothing in flight");
        assertEquals(0L, ledger.inboundAt(OUTPUT, WATER), "no line: nothing inbound");
        PourLedger<String, String, String> picked = PourLedger.of(List.of(), List.of(deliver(BAY, 700).withPicked(700)));
        assertEquals(0L, picked.reservedAtBay(BAY), "pumped: the bay no longer holds it");
        PourLedger<String, String, String> pour = PourLedger.of(List.of(),
                List.of(pour(WATER_LINE, BAY, WATER_BUCKET, 500)));
        assertEquals(0L, pour.reservedAtBay(BAY), "a pour without its line stays skipped, as before");
    }

    @Test
    void collectAndReclaimTripsAreIgnored() {
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(outputLine(1000)),
                List.of(TransportJob.tankCollect(UUID.randomUUID(), "intake", BAY, WATER_BUCKET, 2000),
                        TransportJob.tankReclaim(UUID.randomUUID(), OUTPUT, BAY, WATER_BUCKET, 2000)));
        assertEquals(0L, ledger.reservedAtBay(BAY));
        assertEquals(0L, ledger.inboundAt(OUTPUT, WATER));
        assertEquals(0L, ledger.inFlight(DEMAND));
        assertEquals(1000L, ledger.owedFluid(WATER));
    }

    /** Each line's own share (issue #77): what its picked trips hold and what it alone still owes the bays. */
    @Test
    void heldAndOwedArePerLine() {
        PourLedger<String, String, String> ledger = PourLedger.of(List.of(outputLine(1000), waterLine(600)),
                List.of(deliver(BAY, 600).withPicked(600), deliver(BAY, 300),
                        pour(WATER_LINE, BAY, WATER_BUCKET, 200)));
        assertEquals(600L, ledger.heldFor(DEMAND), "only the picked delivery is held");
        assertEquals(400L, ledger.owedBy(DEMAND), "1000 less the 600 held");
        assertEquals(0L, ledger.heldFor(WATER_LINE), "the pour has not pumped");
        assertEquals(600L, ledger.owedBy(WATER_LINE));
        assertEquals(1000L, ledger.owedFluid(WATER), "the two shares together");
        PourLedger<String, String, String> idle = PourLedger.of(List.of(outputLine(0)),
                List.of(deliver(BAY, 500).withPicked(500)));
        assertEquals(500L, idle.inFlight(DEMAND), "a line of 0 still counts its trips (a stock refill)");
        assertEquals(500L, idle.heldFor(DEMAND));
        assertEquals(0L, idle.owedBy(DEMAND), "and owes nothing");
        assertEquals(0L, idle.owedFluid(WATER));
    }
}
