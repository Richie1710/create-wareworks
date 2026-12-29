package dev.wareworks.core.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/**
 * The fluid question and its answer (M31, issue #21, ADR-073): covering is <b>equality</b> on the served amount, the
 * containers per portion and the containers to be made, because serving more costs containers the player did not agree
 * to and serving less is not what they asked for.
 */
class FluidQuestionTest {
    private static FluidQuestion<String, String> question(long served, List<ContainerPlan.Portion<String>> portions,
            Optional<FluidQuestion.MakeOffer<String>> make) {
        return new FluidQuestion<>("lava", 10_000, served, portions, make, 10, 1, ContainerPlan.Shortfall.NONE,
                32_000, 12, 1000, 9, 0, 0, List.of());
    }

    private static final List<ContainerPlan.Portion<String>> TEN_BUCKETS =
            List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 10));

    @Test
    void anAnswerCoversExactlyItsQuestion() {
        FluidQuestion<String, String> asked = question(10_000, TEN_BUCKETS, Optional.empty());
        FluidAcknowledgement yes = asked.acknowledgement();
        assertTrue(yes.covers(asked));
        assertTrue(yes.covers(question(10_000, TEN_BUCKETS, Optional.empty())), "an equal question is covered");
    }

    @Test
    void moreOrLessIsANewQuestion() {
        FluidAcknowledgement yes = question(10_000, TEN_BUCKETS, Optional.empty()).acknowledgement();
        assertFalse(yes.covers(question(9_000, List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 9)),
                Optional.empty())), "serving less");
        assertFalse(yes.covers(question(11_000, List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000,
                11)), Optional.empty())), "serving more costs containers nobody agreed to");
        assertFalse(yes.covers(question(10_000, List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 6),
                new ContainerPlan.Portion<>("cell", "lava_cell", 1000, 4)), Optional.empty())),
                "the same amount in other containers");
        assertFalse(yes.covers(question(10_000, List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 6)),
                Optional.of(new FluidQuestion.MakeOffer<>("bucket", "lava_bucket", 1000, 4)))),
                "the same amount with containers made first");
    }

    @Test
    void noAnswerAndNothingToFetchAreNeverCovered() {
        FluidQuestion<String, String> asked = question(10_000, TEN_BUCKETS, Optional.empty());
        assertFalse(FluidAcknowledgement.NONE.covers(asked), "a first click asks");
        FluidQuestion<String, String> nothing = question(0, List.of(), Optional.empty());
        assertFalse(nothing.canFetch());
        assertFalse(nothing.acknowledgement().covers(nothing), "a question that serves nothing has no Fetch");
    }

    @Test
    void theQuestionCountsItsContainersAndTheStationsRoom() {
        FluidQuestion<String, String> asked = question(10_000, List.of(new ContainerPlan.Portion<>("bucket",
                "lava_bucket", 1000, 6)), Optional.of(new FluidQuestion.MakeOffer<>("bucket", "lava_bucket", 1000, 4)));
        assertEquals(10, asked.containers());
        assertEquals(List.of(6), asked.portionCounts());
        assertEquals(4, asked.makeCount());
        assertTrue(asked.overflowsStation(), "ten filled buckets into nine slots: the crane waits");
        assertEquals(4_000, asked.make().orElseThrow().millibuckets());
    }

    @Test
    void theUnservedRestIsWhatNoContainerHolds() {
        FluidQuestion<String, String> asked = new FluidQuestion<>("lava", 2_500, 2_000, List.of(
                new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 2)), Optional.empty(), 2, 1,
                ContainerPlan.Shortfall.NO_CONTAINER_FITS, 32_000, 5, 1000, 9, 0, 0, List.of());
        assertEquals(500, asked.unservedMb());
    }

    @Test
    void readingIsBounded() {
        List<Integer> many = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        assertEquals(ContainerPlan.MAX_PORTIONS, new FluidAcknowledgement(true, 1, many, 0).portionCounts().size());
    }

    // --- the fluid make (issue #82, ADR-096) ---------------------------------------------------------------------------

    /** 2000 mB served from stock in two buckets, the rest made: {@code made} mB in buckets, {@code madeBuckets} made. */
    private static FluidQuestion<String, String> withMake(long made, int madeBuckets, int stockBuckets) {
        List<ContainerPlan.Portion<String>> portions = new java.util.ArrayList<>();
        int fromStock = (int) (made / 1000) - madeBuckets;
        if (fromStock > 0)
            portions.add(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, fromStock));
        if (madeBuckets > 0)
            portions.add(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, madeBuckets));
        Optional<FluidQuestion.FluidMake<String>> make = Optional.of(FluidQuestion.FluidMake.of(portions,
                madeBuckets));
        return new FluidQuestion<>("lava", 5_000, stockBuckets * 1000L + made, List.of(new ContainerPlan.Portion<>(
                "bucket", "lava_bucket", 1000, stockBuckets)), Optional.empty(), 5, 1, ContainerPlan.Shortfall.NONE,
                stockBuckets * 1000L, 8, 1000, 9, 0, 0, List.of(), make);
    }

    @Test
    void makeFluidCountsAsServed() {
        FluidQuestion<String, String> asked = withMake(3_000, 0, 2);
        assertEquals(5_000, asked.servedMb(), "2000 mB from stock and 3000 mB made");
        assertEquals(3_000, asked.makeFluidMb());
        assertEquals(5, asked.containers(), "two buckets of stock fluid, three of made fluid");
        assertTrue(asked.canFetch());
        assertTrue(asked.makesAnything());
        assertEquals(0, asked.makeCount(), "no container offer");
    }

    @Test
    void acknowledgementBindsTheMadeFluid() {
        FluidAcknowledgement yes = withMake(3_000, 0, 2).acknowledgement();
        assertTrue(yes.covers(withMake(3_000, 0, 2)));
        FluidQuestion<String, String> less = new FluidQuestion<>("lava", 5_000, 5_000, List.of(
                new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 2)), Optional.empty(), 5, 1,
                ContainerPlan.Shortfall.NONE, 2_000, 8, 1000, 9, 0, 0, List.of(), Optional.of(
                FluidQuestion.FluidMake.of(List.of(new ContainerPlan.Portion<>("bottle", "lava_bottle", 250, 3),
                        new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 3)), 0)));
        assertEquals(3_750, less.makeFluidMb());
        assertFalse(yes.covers(less), "the same served amount with other made fluid is a new question");
        FluidAcknowledgement smaller = new FluidAcknowledgement(true, 5_000, List.of(2), 0, 750, 0);
        assertFalse(smaller.covers(withMake(3_000, 0, 2)), "750 mB made is not 1000");
    }

    @Test
    void unservedRestOfMadeFluidReachesPastTheBays() {
        // 2500 mB in the bays, 5200 asked: 2 buckets from stock, 3 made (500 of the stock rest shares the made ones),
        // 200 mB left that no bucket is small enough for.
        FluidQuestion<String, String> asked = new FluidQuestion<>("lava", 5_200, 5_000, List.of(
                new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 2)), Optional.empty(), 5, 1,
                ContainerPlan.Shortfall.NO_CONTAINER_FITS, 2_500, 8, 1000, 9, 0, 0, List.of(), Optional.of(
                FluidQuestion.FluidMake.of(List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 3)),
                        0)));
        assertEquals(200, asked.unservedMb(), "the rest is measured against the asked amount");
        FluidQuestion<String, String> stockOnly = new FluidQuestion<>("lava", 5_200, 2_000, List.of(
                new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 2)), Optional.empty(), 2, 1,
                ContainerPlan.Shortfall.NO_CONTAINER_FITS, 2_500, 8, 1000, 9, 0, 0, List.of());
        assertEquals(500, stockOnly.unservedMb(), "without made fluid only against the bays");
    }

    @Test
    void madeFluidTakesTheOffersContainerKind() {
        FluidQuestion.MakeOffer<String> bottles = new FluidQuestion.MakeOffer<>("bottle", "water_bottle", 250, 2);
        assertEquals(Optional.of(new ContainerPlan.Row<>("bottle", "water_bottle", 250, 0L)), bottles.rowFor(4_500),
                "the made fluid goes into the offer's bottles, whatever larger kind a pattern makes");
        assertEquals(Optional.empty(), bottles.rowFor(200), "a rest smaller than a bottle takes none");
    }

    @Test
    void oldAcknowledgementCoversNoFluidMake() {
        FluidQuestion<String, String> asked = withMake(3_000, 0, 2);
        FluidAcknowledgement old = new FluidAcknowledgement(true, asked.servedMb(), asked.portionCounts(),
                asked.makeCount());
        assertEquals(0, old.makeFluidMb());
        assertFalse(old.covers(asked), "an answer that names no made fluid never accepts one");
        assertFalse(FluidAcknowledgement.NONE.covers(asked));
    }

    @Test
    void acknowledgementBindsTheMadeFluidsContainers() {
        // No water in stock: 1000 mB made into one bucket, then the bucket is taken and the same 1000 mB would be made
        // into four bottles. Same served amount, same made mB, no made containers: still another question.
        FluidQuestion<String, String> bucket = madeOnly(new ContainerPlan.Portion<>("bucket", "water_bucket", 1000, 1));
        FluidQuestion<String, String> bottles = madeOnly(new ContainerPlan.Portion<>("bottle", "water_bottle", 250,
                4));
        assertEquals(bucket.makeFluidMb(), bottles.makeFluidMb());
        assertEquals(bucket.madeContainers(), bottles.madeContainers());
        assertEquals(List.of(1), bucket.madePortionCounts());
        assertTrue(bucket.acknowledgement().covers(bucket));
        assertFalse(bucket.acknowledgement().covers(bottles), "four bottles were never agreed to");
        assertFalse(new FluidAcknowledgement(true, 1_000, List.of(), 0, 1_000, 0).covers(bucket),
                "an answer naming no made portion accepts none");
    }

    private static FluidQuestion<String, String> madeOnly(ContainerPlan.Portion<String> portion) {
        return new FluidQuestion<>("water", 1_000, 1_000, List.of(), Optional.empty(), 1, 1,
                ContainerPlan.Shortfall.NONE, 0, 9, portion.capacityMb(), 9, 0, 0, List.of(), Optional.of(
                FluidQuestion.FluidMake.of(List.of(portion), 0)));
    }

    @Test
    void acknowledgementBindsMadeContainers() {
        FluidAcknowledgement oneMade = withMake(3_000, 1, 2).acknowledgement();
        assertEquals(1, oneMade.madeContainers());
        assertTrue(oneMade.covers(withMake(3_000, 1, 2)));
        assertFalse(oneMade.covers(withMake(3_000, 2, 2)), "the same mB with two buckets made is a new question");
    }

    @Test
    void aFluidMakeHoldsExactlyItsPortions() {
        List<ContainerPlan.Portion<String>> two = List.of(new ContainerPlan.Portion<>("bucket", "lava_bucket", 1000, 2));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new FluidQuestion.FluidMake<>(1_500, two, 0), "the mB must be what the portions hold");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new FluidQuestion.FluidMake<>(2_000, two, 3), "no more made than the last portion");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> FluidQuestion.FluidMake.of(List.<ContainerPlan.Portion<String>>of(), 0), "at least one portion");
    }
}
