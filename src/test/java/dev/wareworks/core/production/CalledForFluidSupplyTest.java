package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The supply that holds back a called-for fluid (issue #83, ADR-027). */
class CalledForFluidSupplyTest {
    private static final String WATER = "minecraft:water";
    private static final String LAVA = "minecraft:lava";

    private static final FluidSupply<String> BASE = new FluidSupply<>() {
        @Override
        public Optional<Delivery<String>> delivery(String fluid) {
            return switch (fluid) {
                case WATER -> Optional.of(new Delivery<>("water_bucket", "bucket", 1000, 8000L));
                case LAVA -> Optional.of(new Delivery<>("lava_bucket", "bucket", 1000, 4000L));
                default -> Optional.empty();
            };
        }

        @Override
        public int bufferSlots() {
            return 5;
        }

        @Override
        public int stackSize(String key) {
            return 16;
        }

        @Override
        public Optional<String> bucketOf(String fluid) {
            return Optional.of("lava_bucket");
        }

        @Override
        public long roomMb(String fluid) {
            return 3000L;
        }

        @Override
        public boolean paused(String fluid) {
            return true;
        }
    };

    @Test
    void emptySetIsTheBaseItself() {
        assertSame(BASE, CalledForFluidSupply.of(BASE, Set.of()));
    }

    @Test
    void calledForFluidOffersNothing() {
        FluidSupply.Delivery<String> delivery = CalledForFluidSupply.of(BASE, Set.of(WATER)).delivery(WATER)
                .orElseThrow();
        assertEquals(0L, delivery.fluidMb());
        assertEquals("water_bucket", delivery.container());
        assertEquals("bucket", delivery.empty());
        assertEquals(1000, delivery.containerMb());
    }

    @Test
    void otherFluidsPassThrough() {
        FluidSupply<String> supply = CalledForFluidSupply.of(BASE, Set.of(WATER));
        assertEquals(BASE.delivery(LAVA), supply.delivery(LAVA));
        assertTrue(supply.delivery("removedmod:goo").isEmpty());
        assertSame(BASE, ((CalledForFluidSupply<String>) supply).base());
    }

    @Test
    void roomPausedBucketAndSlotsDelegate() {
        FluidSupply<String> supply = CalledForFluidSupply.of(BASE, Set.of(WATER));
        assertEquals(3000L, supply.roomMb(WATER));
        assertTrue(supply.paused(WATER));
        assertEquals(5, supply.bufferSlots());
        assertEquals(16, supply.stackSize("bucket"));
        assertEquals(Optional.of("lava_bucket"), supply.bucketOf(WATER));
    }
}
