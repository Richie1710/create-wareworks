package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.warehouse.FluidRoute;

/** The route of a plan line (issue #70, ADR-093): every line made the old way goes by bucket. */
class NodeLineTest {
    @Test
    void fourArgumentConstructorIsBucket() {
        NodeLine<String> line = new NodeLine<>("water_bucket", 2L, Optional.empty(), Optional.of("minecraft:water"));
        assertEquals(FluidRoute.BUCKET, line.route());
        assertEquals(FluidRoute.BUCKET, NodeLine.fluid("water_bucket", 2L, "minecraft:water").route());
        assertEquals(FluidRoute.BUCKET, NodeLine.exact("dirt", 4L).route());
    }

    @Test
    void theFluidOverloadKeepsItsRoute() {
        NodeLine<String> tank = NodeLine.fluid("water_bucket", 750L, "minecraft:water", FluidRoute.TANK);
        assertEquals(FluidRoute.TANK, tank.route());
        assertEquals(750L, tank.amount());
        assertEquals(Optional.of("minecraft:water"), tank.fluid());
    }

    @Test
    void anItemLineIsNeverATankLine() {
        assertThrows(IllegalArgumentException.class,
                () -> new NodeLine<>("dirt", 4L, Optional.empty(), Optional.empty(), FluidRoute.TANK));
        assertThrows(NullPointerException.class,
                () -> new NodeLine<>("dirt", 4L, Optional.empty(), Optional.empty(), null));
    }
}
