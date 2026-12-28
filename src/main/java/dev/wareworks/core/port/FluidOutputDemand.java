package dev.wareworks.core.port;

import java.util.Objects;
import java.util.Optional;

/**
 * The arithmetic of a <b>fluid output</b> (issue #77, ADR-094): what a redstone pulse orders, what a crane's pour fills
 * and what moves from the stock tank into the released tank inside the block.
 * <p>
 * A pure, stateless calculator. It holds no copy of any tank: the block entity builds a {@link View} from its two
 * fluid buffers and its saved pending amount on every call, applies the result to the buffers (the stock → released
 * move is the only fluid the block moves by itself) and stores the new pending amount. A pipe that drains the released
 * tank needs no bookkeeping: the next call reads the buffer.
 * <p>
 * <b>The two tanks.</b> The <b>released</b> tank is what the player's pump draws from; it only ever receives what was
 * ordered by a pulse. The optional <b>stock</b> tank (a Crane Fluid Tank fitted into the output) keeps fluid of the
 * filter ready, so a pulse can be served at once.
 * <p>
 * <b>Old fluid never reaches the pipes.</b> While {@link #needsReclaim} is true (either tank holds a fluid that is not
 * the filter fluid, or there is no filter while either holds fluid) nothing moves: {@link #pulse} only counts the pulse,
 * {@link #settle} and {@link #pour} move nothing, and a reclaim trip takes the old fluid back into storage first.
 * <p>
 * All amounts are millibuckets.
 */
public final class FluidOutputDemand {
    /** What the released tank holds. */
    public static final int RELEASED_MB = 4000;
    /** What the stock tank (a fitted Crane Fluid Tank) holds. */
    public static final int STOCK_MB = 4000;

    private FluidOutputDemand() {
    }

    /**
     * What a fluid output holds and owes right now, read from its buffers.
     *
     * @param pendingMb     what pulses ordered and the released tank has not received yet
     * @param filter        the filter fluid, empty without a filter
     * @param releasedFluid the released tank's fluid, empty while it is empty
     * @param releasedMb    what the released tank holds
     * @param stockFluid    the stock tank's fluid, empty while it is empty or not fitted
     * @param stockMb       what the stock tank holds
     * @param stockFitted   whether a Crane Fluid Tank is fitted as the stock tank
     * @param <F>           the fluid key type
     */
    public record View<F>(int pendingMb, Optional<F> filter, Optional<F> releasedFluid, int releasedMb,
            Optional<F> stockFluid, int stockMb, boolean stockFitted) {
        public View {
            Objects.requireNonNull(filter, "filter");
            Objects.requireNonNull(releasedFluid, "releasedFluid");
            Objects.requireNonNull(stockFluid, "stockFluid");
            pendingMb = Math.max(0, pendingMb);
            releasedMb = Math.max(0, Math.min(RELEASED_MB, releasedMb));
            stockMb = stockFitted ? Math.max(0, Math.min(STOCK_MB, stockMb)) : 0;
        }

        /** The released tank's free room. */
        public int releasedRoom() {
            return RELEASED_MB - releasedMb;
        }

        /** The stock tank's free room, 0 without a fitted tank. */
        public int stockRoom() {
            return stockFitted ? STOCK_MB - stockMb : 0;
        }

        /** What the stock holds of the filter fluid; 0 without a filter or with another fluid in it. */
        int stockOfFilter() {
            return filter.isPresent() && stockMb > 0 && stockFluid.equals(filter) ? stockMb : 0;
        }
    }

    /**
     * The result of a pulse.
     *
     * @param stockToReleased what moves from the stock into the released tank inside the block
     * @param newPendingMb    the pending amount after the pulse
     */
    public record Pulse(int stockToReleased, int newPendingMb) {
    }

    /**
     * The result of a settle, after the player's pump freed room in the released tank.
     *
     * @param stockToReleased what moves from the stock into the released tank inside the block
     * @param newPendingMb    the pending amount after the move
     */
    public record Settle(int stockToReleased, int newPendingMb) {
    }

    /**
     * How a crane's pour into the output splits between the two tanks.
     *
     * @param toReleased   what goes into the released tank; only this lowers the pending amount
     * @param toStock      what goes into the stock tank
     * @param newPendingMb the pending amount after the pour
     */
    public record Split(int toReleased, int toStock, int newPendingMb) {
        /** What the output takes of the pour in all. */
        public int total() {
            return toReleased + toStock;
        }
    }

    /**
     * Whether the output must hand fluid back before it may move anything: the released or the stock tank holds a
     * fluid that is not the filter fluid, or there is no filter while either holds fluid.
     */
    public static <F> boolean needsReclaim(View<F> v) {
        return holdsOther(v.releasedFluid(), v.releasedMb(), v.filter())
                || holdsOther(v.stockFluid(), v.stockMb(), v.filter());
    }

    private static <F> boolean holdsOther(Optional<F> fluid, int mb, Optional<F> filter) {
        return mb > 0 && fluid.isPresent() && !fluid.equals(filter);
    }

    /**
     * A rising redstone edge ordering {@code amountMb}. Stock of the filter fluid moves into the released tank first
     * (capped by the released room and by the stock), and only the remainder is added to the pending amount. The new
     * pending amount is capped at {@code maxOpen × amountMb}, but never below the old pending amount: a pulse already
     * counted is never taken back by a later change of the amount or the cap.
     * <p>
     * While {@link #needsReclaim} is true nothing moves and the whole pulse is counted (under the same cap): the next
     * {@link #settle} after the reclaim serves it. Without a filter a pulse orders nothing.
     */
    public static <F> Pulse pulse(View<F> v, int amountMb, int maxOpen) {
        int pending = v.pendingMb();
        if (amountMb < 1 || v.filter().isEmpty())
            return new Pulse(0, pending);
        long cap = Math.max(pending, (long) Math.max(0, maxOpen) * amountMb);
        if (needsReclaim(v))
            return new Pulse(0, capped(pending + (long) amountMb, cap));
        int move = Math.min(amountMb, Math.min(v.stockOfFilter(), v.releasedRoom()));
        return new Pulse(move, capped(pending + (long) (amountMb - move), cap));
    }

    private static int capped(long value, long cap) {
        return (int) Math.min(Integer.MAX_VALUE, Math.min(value, cap));
    }

    /**
     * Serves the pending amount from the stock once there is room: {@code min(pending, stock, released room)} moves
     * from the stock into the released tank, and the pending amount drops by the same. Nothing moves while
     * {@link #needsReclaim} is true.
     */
    public static <F> Settle settle(View<F> v) {
        int pending = v.pendingMb();
        if (pending == 0 || needsReclaim(v))
            return new Settle(0, pending);
        int move = Math.min(pending, Math.min(v.stockOfFilter(), v.releasedRoom()));
        return new Settle(move, pending - move);
    }

    /**
     * How a crane's pour of {@code mb} of the filter fluid splits: into the released tank up to the pending amount and
     * the released room (only that lowers the pending amount), the rest into the stock up to its room. A pending share
     * that lands in the stock because the released tank was full does <b>not</b> lower the pending amount; the next
     * {@link #settle} serves it from the stock. Nothing is taken while {@link #needsReclaim} is true or without a filter.
     */
    public static <F> Split pour(View<F> v, int mb) {
        int pending = v.pendingMb();
        if (mb < 1 || v.filter().isEmpty() || needsReclaim(v))
            return new Split(0, 0, pending);
        int toReleased = Math.min(mb, Math.min(pending, v.releasedRoom()));
        int toStock = v.stockFitted() ? Math.min(mb - toReleased, v.stockRoom()) : 0;
        return new Split(toReleased, toStock, pending - toReleased);
    }

    /** What the output's pour ledger line owes: the pending amount, what the player ordered and has not got yet. */
    public static <F> long releasedDemandMb(View<F> v) {
        return v.pendingMb();
    }

    /**
     * What a stock refill may bring: the stock tank's room, 0 without a fitted tank. It is a separate need of the
     * lowest priority and owes nothing in the pour ledger.
     */
    public static <F> long stockRefillMb(View<F> v) {
        return v.stockRoom();
    }

    /** What a pour may bring now: the pending amount up to the released room, plus the stock's room. */
    public static <F> long pourRoom(View<F> v) {
        return (long) Math.min(v.pendingMb(), v.releasedRoom()) + v.stockRoom();
    }
}
