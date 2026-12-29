package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/**
 * What a pattern makes (issue #82): an item or a fluid, never confused even when the item is the fluid's own bucket.
 */
class MadeTest {
    @Test
    void itemAndFluidAreNeverEqual() {
        Made<String> bucket = Made.item("lava_bucket");
        Made<String> lava = Made.fluid("minecraft:lava");
        assertNotEquals(bucket, lava);
        Map<Made<String>, Integer> counted = new HashMap<>();
        counted.put(bucket, 1);
        counted.put(lava, 1000);
        assertEquals(2, counted.size(), "an item and a fluid are two keys");
        assertEquals(1, counted.get(Made.<String>item("lava_bucket")));
        assertEquals(1000, counted.get(Made.<String>fluid("minecraft:lava")));
    }

    @Test
    void theAccessorsTellTheKindApart() {
        Made<String> bucket = Made.item("lava_bucket");
        Made<String> lava = Made.fluid("minecraft:lava");
        assertFalse(bucket.isFluid());
        assertTrue(lava.isFluid());
        assertEquals(Optional.of("lava_bucket"), bucket.itemKey());
        assertEquals(Optional.empty(), bucket.fluidId());
        assertEquals(Optional.empty(), lava.itemKey());
        assertEquals(Optional.of("minecraft:lava"), lava.fluidId());
    }

    @Test
    void fluidIdIsChecked() {
        assertThrows(IllegalArgumentException.class, () -> Made.fluid(" "));
        assertThrows(IllegalArgumentException.class, () -> Made.fluid(""));
        assertThrows(IllegalArgumentException.class, () -> Made.fluid("a".repeat(FluidCell.MAX_ID_LENGTH + 1)));
        assertEquals(Optional.of("a".repeat(FluidCell.MAX_ID_LENGTH)),
                Made.fluid("a".repeat(FluidCell.MAX_ID_LENGTH)).fluidId());
        assertThrows(NullPointerException.class, () -> Made.fluid(null));
        assertThrows(NullPointerException.class, () -> Made.item(null));
    }
}
