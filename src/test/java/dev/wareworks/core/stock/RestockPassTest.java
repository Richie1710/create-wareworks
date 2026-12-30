package dev.wareworks.core.stock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** The pass over an aisle's restock rows (issue #83): one start per pass, a refused start hands the turn on. */
class RestockPassTest {
    /** A row whose verdict and start answer are fixed, counting how often each is asked. */
    private static final class FakeRow implements RestockPass.Row<String> {
        private final RestockPass.Verdict<String> verdict;
        private final RestockPass.Attempt<String> attempt;
        int decides;
        int starts;

        private FakeRow(RestockPass.Verdict<String> verdict, RestockPass.Attempt<String> attempt) {
            this.verdict = verdict;
            this.attempt = attempt;
        }

        @Override
        public RestockPass.Verdict<String> decide() {
            decides++;
            return verdict;
        }

        @Override
        public RestockPass.Attempt<String> tryStart() {
            starts++;
            return attempt;
        }
    }

    /** Would order, and starts. */
    private static FakeRow starting() {
        return new FakeRow(RestockPass.Verdict.ordering(), RestockPass.Attempt.startedOrder());
    }

    /** Would order, but the start is refused with {@code outcome}. */
    private static FakeRow refusing(RestockOutcome outcome) {
        return new FakeRow(RestockPass.Verdict.ordering(),
                RestockPass.Attempt.refused(RestockPass.Result.of(outcome)));
    }

    /** Never orders: {@code outcome} is its answer. */
    private static FakeRow finalRow(RestockOutcome outcome, String missing) {
        return new FakeRow(RestockPass.Verdict.finalOutcome(new RestockPass.Result<>(outcome, Optional.ofNullable(missing))),
                RestockPass.Attempt.startedOrder());
    }

    private static List<RestockOutcome> outcomes(List<RestockPass.Result<String>> results) {
        return results.stream().map(RestockPass.Result::outcome).toList();
    }

    @Test
    void aStartedRowDefersEveryLaterOrderingRow() {
        FakeRow a = starting();
        FakeRow b = starting();
        FakeRow c = starting();
        List<RestockPass.Result<String>> results = RestockPass.run(List.of(a, b, c));
        assertEquals(List.of(RestockOutcome.ORDERED, RestockOutcome.DEFERRED, RestockOutcome.DEFERRED),
                outcomes(results));
        assertEquals(1, a.starts);
        assertEquals(0, b.starts);
        assertEquals(0, c.starts);
    }

    @Test
    void aRefusedRowHandsTheTurnOn() {
        FakeRow a = refusing(RestockOutcome.STATION_TOO_SMALL);
        FakeRow b = starting();
        List<RestockPass.Result<String>> results = RestockPass.run(List.of(a, b));
        assertEquals(List.of(RestockOutcome.STATION_TOO_SMALL, RestockOutcome.ORDERED), outcomes(results));
        assertEquals(1, a.starts);
        assertEquals(1, b.starts);
    }

    @Test
    void aFinalVerdictIsNeverAttempted() {
        FakeRow a = finalRow(RestockOutcome.NO_PATTERN, null);
        FakeRow b = starting();
        List<RestockPass.Result<String>> results = RestockPass.run(List.of(a, b));
        assertEquals(List.of(RestockOutcome.NO_PATTERN, RestockOutcome.ORDERED), outcomes(results));
        assertEquals(0, a.starts);
        assertEquals(1, b.starts);
    }

    @Test
    void refusalsAndFinalsAreKeptAfterAStart() {
        FakeRow a = starting();
        FakeRow b = finalRow(RestockOutcome.WAITING_FOR_FLUID, "water_bucket");
        FakeRow c = starting();
        List<RestockPass.Result<String>> results = RestockPass.run(List.of(a, b, c));
        assertEquals(List.of(RestockOutcome.ORDERED, RestockOutcome.WAITING_FOR_FLUID, RestockOutcome.DEFERRED),
                outcomes(results));
        assertEquals(Optional.of("water_bucket"), results.get(1).missing());
        assertEquals(0, c.starts);
    }

    @Test
    void rowsOfBothKindsKeepTheirOwnOutcomes() {
        // A fluid row above an item row: both would order, the fluid row is asked first and starts, the item row
        // is deferred, and each result stays at its own row's index.
        FakeRow fluidRow = starting();
        FakeRow itemRow = starting();
        List<RestockPass.Result<String>> results = RestockPass.run(List.of(fluidRow, itemRow));
        assertEquals(RestockOutcome.ORDERED, results.get(0).outcome());
        assertEquals(RestockOutcome.DEFERRED, results.get(1).outcome());
        assertEquals(1, fluidRow.starts);
        assertEquals(0, itemRow.starts);
    }

    @Test
    void emptyListGivesEmptyResults() {
        assertTrue(RestockPass.run(List.<RestockPass.Row<String>>of()).isEmpty());
    }

    @Test
    void decideIsCalledOncePerRow() {
        FakeRow a = refusing(RestockOutcome.NO_FLUID_BAY);
        FakeRow b = finalRow(RestockOutcome.SATISFIED, null);
        FakeRow c = starting();
        FakeRow d = starting();
        RestockPass.run(List.of(a, b, c, d));
        for (FakeRow row : List.of(a, b, c, d))
            assertEquals(1, row.decides);
    }

    @Test
    void resultsKeepAMissingKeyOnlyWhenTheOutcomeNamesOne() {
        assertEquals(Optional.of("dirt"),
                new RestockPass.Result<>(RestockOutcome.WAITING_FOR_INGREDIENTS, Optional.of("dirt")).missing());
        assertFalse(new RestockPass.Result<>(RestockOutcome.NO_TANK_CRANE, Optional.of("dirt")).missing().isPresent());
    }

    @Test
    void anOrderingOutcomeIsNeverAFinalVerdictOrARefusal() {
        assertThrows(IllegalArgumentException.class,
                () -> RestockPass.Verdict.finalOutcome(RestockPass.Result.<String>of(RestockOutcome.ORDERED)));
        assertThrows(IllegalArgumentException.class,
                () -> RestockPass.Verdict.finalOutcome(RestockPass.Result.<String>of(RestockOutcome.DEFERRED)));
        assertThrows(IllegalArgumentException.class,
                () -> RestockPass.Attempt.refused(RestockPass.Result.<String>of(RestockOutcome.ORDERED)));
        assertThrows(IllegalArgumentException.class,
                () -> RestockPass.Attempt.refused(RestockPass.Result.<String>of(RestockOutcome.DEFERRED)));
        assertTrue(RestockPass.Verdict.<String>ordering().wouldOrder());
        assertFalse(RestockPass.Verdict.finalOutcome(RestockPass.Result.<String>of(RestockOutcome.SATISFIED))
                .wouldOrder());
    }
}
