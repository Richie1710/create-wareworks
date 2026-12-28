package dev.wareworks.content.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.job.TransportJob;

/** {@link InboundFluid}: the room of a fluid bay less what the cranes are already bringing there (issue #72). */
class InboundFluidTest {
    private static final String BAY = "bay";

    private static Optional<InboundFluid.Contents<String>> contents(String key) {
        return switch (key) {
            case "water_bucket" -> Optional.of(new InboundFluid.Contents<>("water", 1000));
            case "lava_bucket" -> Optional.of(new InboundFluid.Contents<>("lava", 1000));
            default -> Optional.empty();
        };
    }

    @SafeVarargs
    private static InboundFluid<String, String> of(TransportJob<String, String>... jobs) {
        return InboundFluid.of(List.of(jobs), InboundFluidTest::contents);
    }

    private static TransportJob<String, String> back(String key, int millibuckets) {
        return TransportJob.tankReturn(UUID.randomUUID(), BAY, key, millibuckets);
    }

    @Test
    void aReturnOfTheSameFluidTakesItsRoom() {
        InboundFluid<String, String> inbound = of(back("water_bucket", 750));
        assertEquals(7250L, inbound.roomFor(BAY, true, "water", 8000L));
        assertEquals(0L, inbound.roomFor(BAY, true, "water", 500L), "never negative");
        assertEquals(8000L, inbound.roomFor("other", true, "water", 8000L), "another bay is untouched");
    }

    @Test
    void anEmptyBayBelongsToTheFluidOnItsWay() {
        InboundFluid<String, String> inbound = of(back("lava_bucket", 100));
        assertEquals(0L, inbound.roomFor(BAY, true, "water", 8000L));
        assertEquals(7900L, inbound.roomFor(BAY, true, "lava", 8000L));
        assertEquals(5000L, inbound.roomFor(BAY, false, "water", 5000L), "a bay that got water meanwhile takes water");
    }

    @Test
    void storedContainersCountWhatTheyHold() {
        InboundFluid<String, String> inbound = of(
                TransportJob.store(UUID.randomUUID(), "input", BAY, "water_bucket", 3),
                TransportJob.store(UUID.randomUUID(), "input", BAY, "stone", 64));
        assertEquals(5000L, inbound.roomFor(BAY, true, "water", 8000L), "three buckets, and stone is no fluid");
    }

    @Test
    void aPourToAStationTakesNoBaysRoom() {
        InboundFluid<String, String> inbound = of(TransportJob.pour(UUID.randomUUID(), BAY, "station", "water_bucket",
                500, UUID.randomUUID()));
        assertEquals(8000L, inbound.roomFor(BAY, true, "water", 8000L));
        assertEquals(8000L, inbound.roomFor("station", true, "water", 8000L));
    }

    /** An intake collect trip (issue #77) counts millibuckets into its bay: its ceiling, then what it holds. */
    @Test
    void tankCollectCountsMillibucketsIntoItsBay() {
        TransportJob<String, String> collect = TransportJob.tankCollect(UUID.randomUUID(), "intake", BAY,
                "water_bucket", 2500);
        assertEquals(5500L, of(collect).roomFor(BAY, false, "water", 8000L), "the planned ceiling");
        assertEquals(6800L, of(collect.withPicked(1200)).roomFor(BAY, false, "water", 8000L), "what it holds");
    }
}
