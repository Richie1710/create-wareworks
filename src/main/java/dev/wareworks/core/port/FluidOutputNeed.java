package dev.wareworks.core.port;

/**
 * What a Fluid Output with "From stock, else make it" switched on still needs made (issue #84, ADR-098 D3), worked out
 * from one set of ledgers for the output's fluid {@code f} and its line (demand id) {@code L}:
 * <ul>
 *   <li>{@code P}: the output's pending millibuckets.</li>
 *   <li>{@code I}: what is in flight for the line, trips planned but not pumped plus fluid a crane holds for it.</li>
 *   <li>{@code net}: the stock of {@code f} plus what cranes hold for the line, minus what other lines are owed: the
 *   term inside the controller's available amount before the keeper reserve clamp. It already contains all of
 *   {@code I} (a planned, unpumped trip is still in the stock, a pumped one is held), so {@code I} is never added to it
 *   (R1). It may be negative when others are owed more than the bays hold.</li>
 *   <li>{@code R}: the outstanding millibuckets of open <em>restock</em> orders of {@code f} only, whatever backs them;
 *   only these fill the keeper reserve, a terminal or requester order is consumed by its own request (R3).</li>
 *   <li>{@code reserved}: the keeper reserve of {@code f} for automation.</li>
 *   <li>{@code M}: the outstanding millibuckets of open orders backed by the line's demand id.</li>
 * </ul>
 * Then {@code A' = min(net, max(0, net + R - reserved))} is what of the present {@code net} will be the line's once
 * the restock orders have filled the reserve, {@code need = P - max(A', I) - M} (production starts when it is at least
 * 1) and {@code reserveGap = max(0, reserved - max(0, net) - R)} is the part of the reserve no restock order fills,
 * made in the same order because fluid made while the reserve is short lands under it.
 * <p>
 * All arithmetic saturates; negative inputs other than {@code net} count as 0.
 *
 * @param need       the millibuckets the output still needs made; below 1 nothing starts
 * @param reserveGap the millibuckets of the keeper reserve no open restock order fills, never negative
 */
public record FluidOutputNeed(long need, long reserveGap) {

    /**
     * The need of one output.
     *
     * @param pendingMb            {@code P}
     * @param inFlightMb           {@code I}
     * @param net                  {@code net}, may be negative
     * @param restockOutstandingMb {@code R}
     * @param reservedMb           {@code reserved}
     * @param makingMb             {@code M}
     */
    public static FluidOutputNeed of(long pendingMb, long inFlightMb, long net, long restockOutstandingMb,
            long reservedMb, long makingMb) {
        long p = Math.max(0L, pendingMb);
        long i = Math.max(0L, inFlightMb);
        long r = Math.max(0L, restockOutstandingMb);
        long reserved = Math.max(0L, reservedMb);
        long m = Math.max(0L, makingMb);
        long aPrime = Math.min(net, Math.max(0L, sub(add(net, r), reserved)));
        long need = sub(sub(p, Math.max(aPrime, i)), m);
        long gap = Math.max(0L, sub(sub(reserved, Math.max(0L, net)), r));
        return new FluidOutputNeed(need, gap);
    }

    /** Whether production starts: the need is at least 1 mB. */
    public boolean starts() {
        return need >= 1L;
    }

    /** The millibuckets one plan asks for: the need plus the reserve gap when production starts, else 0. */
    public long planMb() {
        return starts() ? add(need, reserveGap) : 0L;
    }

    private static long add(long a, long b) {
        long s = a + b;
        if (((a ^ s) & (b ^ s)) < 0)
            return a < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        return s;
    }

    private static long sub(long a, long b) {
        long d = a - b;
        if (((a ^ b) & (a ^ d)) < 0)
            return a < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        return d;
    }
}
