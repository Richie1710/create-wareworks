package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MadeFluidRoomTest {
    @Test
    void anOpenOrderTakesItsShareOfTheRoom() {
        assertEquals(8_000L, MadeFluidRoom.roomMb(8_000L, Long.MAX_VALUE, 0L, 0L), "an empty bay");
        assertEquals(0L, MadeFluidRoom.roomMb(8_000L, Long.MAX_VALUE, 8_000L, 0L),
                "a second order finds no room left by the first");
        assertEquals(3_000L, MadeFluidRoom.roomMb(8_000L, Long.MAX_VALUE, 5_000L, 0L));
    }

    @Test
    void fluidWaitingAtAnIntakeTakesRoomToo() {
        assertEquals(2_000L, MadeFluidRoom.roomMb(3_000L, Long.MAX_VALUE, 0L, 1_000L));
        assertEquals(0L, MadeFluidRoom.roomMb(3_000L, Long.MAX_VALUE, 2_000L, 1_000L));
    }

    @Test
    void theKeepersMaximumCapsFirst() {
        assertEquals(500L, MadeFluidRoom.roomMb(8_000L, 1_500L, 1_000L, 0L));
        assertEquals(0L, MadeFluidRoom.roomMb(8_000L, 0L, 0L, 0L));
    }

    @Test
    void neverBelowZeroNorOverflowing() {
        assertEquals(0L, MadeFluidRoom.roomMb(1_000L, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, MadeFluidRoom.roomMb(Long.MAX_VALUE, Long.MAX_VALUE, 0L, 0L));
    }
}
