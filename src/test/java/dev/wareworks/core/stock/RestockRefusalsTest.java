package dev.wareworks.core.stock;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.FluidSupply;
import dev.wareworks.core.production.PlanRefusal;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionPattern;

/** How a production plan's refusal reads on a keeper row (issue #83, spec D6). */
class RestockRefusalsTest {
    private static final String DIRT = "dirt";
    private static final String MUD = "mud";
    private static final String WATER = "minecraft:water";
    private static final String WATER_BUCKET = "water_bucket";
    private static final String HONEY = "create:honey";
    private static final String HONEY_BOTTLE = "honey_bottle";
    private static final String HONEY_DIRT = "honey_dirt";
    private static final String GOO = "modded:goo";
    private static final String GOO_BUCKET = "goo_bucket";
    private static final String LAVA = "minecraft:lava";
    private static final String LAVA_BUCKET = "lava_bucket";
    private static final String COBBLE = "cobble";

    /** Dirt and a Water Bucket as items, and 250 mB of water as a fluid cell: the bucket is both. */
    private static final ProductionPattern<String> MUD_BOTH = new ProductionPattern<>(
            List.of(new ProductionEntry<>(DIRT, 1), new ProductionEntry<>(WATER_BUCKET, 1)),
            new ProductionEntry<>(MUD, 1), Set.of(), List.of(new FluidCell(WATER, 250)));
    /** Dirt and 250 mB of water. */
    private static final ProductionPattern<String> MUD_FLUID = new ProductionPattern<>(
            List.of(new ProductionEntry<>(DIRT, 1)), new ProductionEntry<>(MUD, 1), Set.of(),
            List.of(new FluidCell(WATER, 250)));
    /** Dirt and 250 mB of honey, delivered in Glass Bottles. */
    private static final ProductionPattern<String> HONEYED = new ProductionPattern<>(
            List.of(new ProductionEntry<>(DIRT, 1)), new ProductionEntry<>(HONEY_DIRT, 1), Set.of(),
            List.of(new FluidCell(HONEY, 250)));
    /** Dirt and 250 mB of a fluid no container delivers. */
    private static final ProductionPattern<String> GOOEY = new ProductionPattern<>(
            List.of(new ProductionEntry<>(DIRT, 1)), new ProductionEntry<>(MUD, 1), Set.of(),
            List.of(new FluidCell(WATER, 250), new FluidCell(GOO, 250)));
    /** Lava made from cobblestone and goo: a fluid-result pattern for a lava row. */
    private static final ProductionPattern<String> LAVA_FROM_GOO = ProductionPattern.makingFluid(
            List.of(new ProductionEntry<>(COBBLE, 1)), Set.of(), List.of(new FluidCell(GOO, 250)),
            new FluidCell(LAVA, 1000));

    /** Water in buckets, honey in bottles, lava in buckets; goo has a bucket but no delivery. */
    private static FluidSupply<String> supply(boolean gooHasABucket) {
        return new FluidSupply<>() {
            @Override
            public Optional<Delivery<String>> delivery(String fluid) {
                return switch (fluid) {
                    case WATER -> Optional.of(new Delivery<>(WATER_BUCKET, "bucket", 1000, 0L));
                    case HONEY -> Optional.of(new Delivery<>(HONEY_BOTTLE, "glass_bottle", 250, 0L));
                    case LAVA -> Optional.of(new Delivery<>(LAVA_BUCKET, "bucket", 1000, 0L));
                    default -> Optional.empty();
                };
            }

            @Override
            public Optional<String> bucketOf(String fluid) {
                if (fluid.equals(GOO))
                    return gooHasABucket ? Optional.of(GOO_BUCKET) : Optional.empty();
                return FluidSupply.super.bucketOf(fluid);
            }
        };
    }

    private static RestockPass.Result<String> item(PlanRefusal refusal, String about, ProductionPattern<String> pattern,
            String rowKey) {
        return RestockRefusals.map(refusal, Optional.ofNullable(about), List.of(pattern), rowKey, supply(true), false,
                false);
    }

    private static void assertResult(RestockOutcome outcome, String missing, RestockPass.Result<String> result) {
        assertEquals(outcome, result.outcome());
        assertEquals(Optional.ofNullable(missing), result.missing());
    }

    @Test
    void filledBucketItemCellAndFluidCellAreToldApartByKind() {
        assertResult(RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET,
                item(PlanRefusal.FLUID_MISSING, WATER_BUCKET, MUD_BOTH, MUD));
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, WATER_BUCKET,
                item(PlanRefusal.MISSING_INGREDIENT, WATER_BUCKET, MUD_BOTH, MUD));
        // The bucket's empty is named for a short delivery, whether or not an item cell holds the filled bucket too.
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, "bucket",
                item(PlanRefusal.NO_EMPTY_CONTAINER, WATER_BUCKET, MUD_BOTH, MUD));
        // Any other kind about a filled bucket that is also an item cell reads as the item.
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, WATER_BUCKET,
                item(PlanRefusal.PAUSED, WATER_BUCKET, MUD_BOTH, MUD));
    }

    @Test
    void emptyContainerIsTheDeliverysEmpty() {
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, "glass_bottle",
                item(PlanRefusal.NO_EMPTY_CONTAINER, HONEY_BOTTLE, HONEYED, HONEY_DIRT));
        // A container that no fluid cell of the plan is delivered in names nothing rather than a guessed Bucket.
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, null,
                item(PlanRefusal.NO_EMPTY_CONTAINER, "milk_bucket", HONEYED, HONEY_DIRT));
    }

    @Test
    void pausedIngredientIsNeverTheRowsPause() {
        assertResult(RestockOutcome.PAUSED, null, item(PlanRefusal.PAUSED, MUD, MUD_FLUID, MUD));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET,
                item(PlanRefusal.PAUSED, WATER_BUCKET, MUD_FLUID, MUD));
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, DIRT, item(PlanRefusal.PAUSED, DIRT, MUD_FLUID, MUD));
    }

    @Test
    void ingredientRefusalsNameTheirItem() {
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, DIRT,
                item(PlanRefusal.MISSING_INGREDIENT, DIRT, MUD_FLUID, MUD));
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, DIRT,
                item(PlanRefusal.NO_MATCHING_ITEM, DIRT, MUD_FLUID, MUD));
    }

    @Test
    void bufferAndIngredientCapAreStationTooSmall() {
        assertResult(RestockOutcome.STATION_TOO_SMALL, null,
                item(PlanRefusal.BUFFER_TOO_SMALL, MUD, MUD_FLUID, MUD));
        assertResult(RestockOutcome.STATION_TOO_SMALL, null,
                item(PlanRefusal.TOO_MANY_INGREDIENT_ITEMS, MUD, MUD_FLUID, MUD));
    }

    @Test
    void noRoomOnAFluidRowIsTheBayUnlessTheMaximumBites() {
        List<ProductionPattern<String>> lava = List.of(LAVA_FROM_GOO);
        assertResult(RestockOutcome.NO_ROOM, null, RestockRefusals.map(PlanRefusal.NO_ROOM, Optional.of(LAVA_BUCKET),
                lava, LAVA_BUCKET, supply(true), true, true));
        assertResult(RestockOutcome.NO_FLUID_BAY, null, RestockRefusals.map(PlanRefusal.NO_ROOM,
                Optional.of(LAVA_BUCKET), lava, LAVA_BUCKET, supply(true), true, false));
        assertResult(RestockOutcome.NO_ROOM, null, item(PlanRefusal.NO_ROOM, MUD, MUD_FLUID, MUD));
        assertResult(RestockOutcome.NO_ROOM, null, RestockRefusals.map(PlanRefusal.NO_ROOM, Optional.of(MUD),
                List.of(MUD_FLUID), MUD, supply(true), false, true));
    }

    @Test
    void stepsAndLoopsAreNoPatternForTheRowItself() {
        assertResult(RestockOutcome.NO_PATTERN, null, item(PlanRefusal.TOO_MANY_STEPS, MUD, MUD_FLUID, MUD));
        assertResult(RestockOutcome.NO_PATTERN, null, item(PlanRefusal.TOO_MANY_STEPS, null, MUD_FLUID, MUD));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET,
                item(PlanRefusal.TOO_MANY_STEPS, WATER_BUCKET, MUD_FLUID, MUD));
        assertResult(RestockOutcome.WAITING_FOR_INGREDIENTS, DIRT,
                item(PlanRefusal.TOO_MANY_STEPS, DIRT, MUD_FLUID, MUD));
        assertResult(RestockOutcome.NO_PATTERN, null, item(PlanRefusal.LOOP, MUD, MUD_FLUID, MUD));
        assertResult(RestockOutcome.NO_PATTERN, null, item(PlanRefusal.LOOP, DIRT, MUD_FLUID, MUD));
    }

    @Test
    void busyAndNoPatternPassThrough() {
        assertResult(RestockOutcome.ORDERS_BUSY, null, item(PlanRefusal.ORDERS_BUSY, MUD, MUD_FLUID, MUD));
        assertResult(RestockOutcome.NO_PATTERN, null, item(PlanRefusal.NO_PATTERN, MUD, MUD_FLUID, MUD));
    }

    @Test
    void aFluidWithoutADeliveryNamesTheCellNotTheRow() {
        assertResult(RestockOutcome.WAITING_FOR_FLUID, GOO_BUCKET, item(PlanRefusal.FLUID_MISSING, MUD, GOOEY, MUD));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, GOO_BUCKET, item(PlanRefusal.FLUID_MISSING, null, GOOEY, MUD));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, null, RestockRefusals.map(PlanRefusal.FLUID_MISSING,
                Optional.of(MUD), List.of(GOOEY), MUD, supply(false), false, false));
        // Every cell delivered: nothing to name, and never the row's own item.
        assertResult(RestockOutcome.WAITING_FOR_FLUID, null, item(PlanRefusal.FLUID_MISSING, MUD, MUD_FLUID, MUD));
        // A lava row (its own key is the Lava Bucket): the refusal about its own bucket names the goo cell's bucket.
        assertResult(RestockOutcome.WAITING_FOR_FLUID, GOO_BUCKET, RestockRefusals.map(PlanRefusal.FLUID_MISSING,
                Optional.of(LAVA_BUCKET), List.of(LAVA_FROM_GOO), LAVA_BUCKET, supply(true), true, false));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, null, RestockRefusals.map(PlanRefusal.FLUID_MISSING,
                Optional.of(LAVA_BUCKET), List.of(LAVA_FROM_GOO), LAVA_BUCKET, supply(false), true, false));
    }

    @Test
    void aShortFluidWhoseContainerIsTheRowsItemNamesThatFluid() {
        // A Honey Bottle row filled by a spout: Glass Bottle and 250 mB of honey make one Honey Bottle. Honey has a
        // delivery but too little stock, so the plan names the cell's container, which is the row's own key.
        ProductionPattern<String> bottling = new ProductionPattern<>(
                List.of(new ProductionEntry<>("glass_bottle", 1)), new ProductionEntry<>(HONEY_BOTTLE, 1), Set.of(),
                List.of(new FluidCell(HONEY, 250)));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, HONEY_BOTTLE,
                item(PlanRefusal.FLUID_MISSING, HONEY_BOTTLE, bottling, HONEY_BOTTLE));
        // The same for a Water Bucket row filled from water.
        ProductionPattern<String> bucketing = new ProductionPattern<>(
                List.of(new ProductionEntry<>("bucket", 1)), new ProductionEntry<>(WATER_BUCKET, 1), Set.of(),
                List.of(new FluidCell(WATER, 1000)));
        assertResult(RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET,
                item(PlanRefusal.FLUID_MISSING, WATER_BUCKET, bucketing, WATER_BUCKET));
    }
}
