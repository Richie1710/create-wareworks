package dev.wareworks.dev;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The settlement of the {@code fluidrestock} scenario's chocolate (dev tooling, ADR-014; pure Java, so JUnit can pin it):
 * what the crane landed from the Fluid Intake against what the restock fluid orders were credited.
 * <p>
 * A fluid restock order asks for its row's exact shortfall, and the plan promises that amount, but the mixer only runs
 * whole recipes ({@code ProductionPlan#rootPromise}: "a pattern makes whole runs, so the root may still yield more").
 * When the bar row has taken chocolate while the first order was still open, the chocolate row may order a shortfall
 * that is not a whole run (500 mB), and the crane then lands the whole run (1000 mB) with only 500 mB to credit. The
 * surplus stays in the bay. So the settlement is not {@code credited == landed}, which held for one timing of the crane
 * only, but:
 * <ul>
 *   <li>every chocolate order counted exactly the amount it asked for (it completed);</li>
 *   <li>the crane landed at least what was credited;</li>
 *   <li>the surplus is less than one run per order (each order's last run may overshoot, never a whole run);</li>
 *   <li>at rest everything the crane landed and the bars did not take is in the bay.</li>
 * </ul>
 */
final class FluidRestockSettlement {
    private FluidRestockSettlement() {
    }

    /**
     * Why the chocolate does not settle, or empty when it does.
     *
     * @param ordered   each chocolate order's asked amount in mB
     * @param produced  each chocolate order's credited amount in mB, as last seen
     * @param landedMb  what the crane landed from the Fluid Intake
     * @param perRunMb  what one mixer recipe makes
     * @param inBayMb   what the chocolate bay holds at rest
     * @param baseMb    the scene's chocolate before the run
     * @param pouredMb  what the bars took from the bay
     */
    static Optional<String> problem(Map<UUID, Long> ordered, Map<UUID, Long> produced, long landedMb, long perRunMb,
            long inBayMb, long baseMb, long pouredMb) {
        if (!ordered.keySet().equals(produced.keySet()))
            return Optional.of("the orders asked " + ordered + ", the credits are " + produced);
        long credited = 0L;
        for (Map.Entry<UUID, Long> order : ordered.entrySet()) {
            long counted = produced.get(order.getKey());
            if (counted != order.getValue())
                return Optional.of("order " + order.getKey() + " counted " + counted + " of " + order.getValue()
                        + " mB");
            credited += counted;
        }
        if (landedMb < credited)
            return Optional.of("the orders were credited " + credited + " mB, the crane landed only " + landedMb);
        long surplus = landedMb - credited;
        if (surplus >= perRunMb * Math.max(1, ordered.size()))
            return Optional.of("the crane landed " + surplus + " mB beyond the credits, a whole run or more per order ("
                    + ordered.size() + " orders of " + perRunMb + " mB runs)");
        if (inBayMb != baseMb + landedMb - pouredMb)
            return Optional.of("the bay holds " + inBayMb + " mB, but " + baseMb + " + " + landedMb + " landed - "
                    + pouredMb + " poured should be there");
        return Optional.empty();
    }
}
