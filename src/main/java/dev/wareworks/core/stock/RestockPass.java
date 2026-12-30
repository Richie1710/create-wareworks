package dev.wareworks.core.stock;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One restock pass over an aisle's keeper rows (issue #83): item rows and fluid rows, merged in rule order.
 * <p>
 * Every row is asked once what it would do ({@link Row#decide()}). A row with a final answer keeps it. The first row
 * that would order is let {@link Row#tryStart() start} its order; once one has started, every later row that would
 * order reads {@link RestockOutcome#DEFERRED} and is never asked to start, so a pass starts at most one order, exactly
 * as {@link RestockPlanner#plan} always did. A start can still be refused — the full production plan sees what the
 * cheap decision did not, such as a station buffer too small for one run — and then the refusal is that row's answer
 * and the next row that would order gets its turn, so one stuck row cannot hold every row below it back for ever.
 * <p>
 * Pure Java: the content layer supplies the rows; this class only decides the order of the questions.
 */
public final class RestockPass {
    private RestockPass() {
    }

    /**
     * A row's answer for this pass.
     *
     * @param outcome what the row reads
     * @param missing the item (or a fluid's filled bucket) it waits for; cleared unless the outcome
     *                {@link RestockOutcome#namesMissing() names one}
     * @param <M>     missing-key type
     */
    public record Result<M>(RestockOutcome outcome, Optional<M> missing) {
        public Result {
            Objects.requireNonNull(outcome, "outcome");
            if (missing == null || !outcome.namesMissing())
                missing = Optional.empty();
        }

        /** {@code outcome} with nothing named. */
        public static <M> Result<M> of(RestockOutcome outcome) {
            return new Result<>(outcome, Optional.empty());
        }
    }

    /**
     * What a row would do: a final answer, or empty for "would order".
     *
     * @param finalResult the row's answer when it does not order; never {@link RestockOutcome#ORDERED} or
     *                    {@link RestockOutcome#DEFERRED}, which only the pass itself gives
     */
    public record Verdict<M>(Optional<Result<M>> finalResult) {
        public Verdict {
            Objects.requireNonNull(finalResult, "finalResult");
            finalResult.ifPresent(result -> requireNotOrdering(result, "a final verdict"));
        }

        /** The row will not order; {@code result} is its answer. */
        public static <M> Verdict<M> finalOutcome(Result<M> result) {
            return new Verdict<>(Optional.of(Objects.requireNonNull(result, "result")));
        }

        /** The row would order if it gets the turn. */
        public static <M> Verdict<M> ordering() {
            return new Verdict<>(Optional.empty());
        }

        public boolean wouldOrder() {
            return finalResult.isEmpty();
        }
    }

    /**
     * What a row's start did.
     *
     * @param started whether the order was started
     * @param refusal the row's answer when it was not: never {@link RestockOutcome#ORDERED} or
     *                {@link RestockOutcome#DEFERRED}; {@link RestockOutcome#ORDERED} itself when it started
     */
    public record Attempt<M>(boolean started, Result<M> refusal) {
        public Attempt {
            Objects.requireNonNull(refusal, "refusal");
            if (started != (refusal.outcome() == RestockOutcome.ORDERED))
                throw new IllegalArgumentException("a started attempt reads ORDERED, a refused one never does");
            if (!started)
                requireNotOrdering(refusal, "a refusal");
        }

        /** The order was started. */
        public static <M> Attempt<M> startedOrder() {
            return new Attempt<>(true, Result.of(RestockOutcome.ORDERED));
        }

        /** The order was not started; {@code result} says why. */
        public static <M> Attempt<M> refused(Result<M> result) {
            Objects.requireNonNull(result, "result");
            requireNotOrdering(result, "a refusal");
            return new Attempt<>(false, result);
        }
    }

    /** One keeper row as the pass sees it. */
    public interface Row<M> {
        /** What the row would do; asked exactly once per pass. */
        Verdict<M> decide();

        /** Starts the row's order; asked at most once per pass, and only when {@link #decide()} would order. */
        Attempt<M> tryStart();
    }

    /**
     * Walks {@code rows} in order and gives each its answer.
     *
     * @return one result per row, at the row's index
     */
    public static <M> List<Result<M>> run(List<? extends Row<M>> rows) {
        Objects.requireNonNull(rows, "rows");
        List<Result<M>> results = new ArrayList<>(rows.size());
        boolean started = false;
        for (Row<M> row : rows) {
            Verdict<M> verdict = Objects.requireNonNull(row.decide(), "verdict");
            if (!verdict.wouldOrder()) {
                results.add(verdict.finalResult().get());
            } else if (started) {
                results.add(Result.of(RestockOutcome.DEFERRED));
            } else {
                Attempt<M> attempt = Objects.requireNonNull(row.tryStart(), "attempt");
                started = attempt.started();
                results.add(attempt.refusal());
            }
        }
        return List.copyOf(results);
    }

    private static void requireNotOrdering(Result<?> result, String what) {
        if (result.outcome() == RestockOutcome.ORDERED || result.outcome() == RestockOutcome.DEFERRED)
            throw new IllegalArgumentException(what + " cannot read " + result.outcome());
    }
}
