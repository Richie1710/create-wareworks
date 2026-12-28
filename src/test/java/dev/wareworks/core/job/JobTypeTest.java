package dev.wareworks.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The flags of every {@link JobType}, with the tank trips of issue #77 (ADR-094). */
class JobTypeTest {
    private static Set<JobType> where(java.util.function.Predicate<JobType> flag) {
        Set<JobType> result = EnumSet.noneOf(JobType.class);
        for (JobType type : JobType.values()) {
            if (flag.test(type))
                result.add(type);
        }
        return result;
    }

    @Test
    void everyTankTypeCarriesFluid() {
        assertEquals(EnumSet.of(JobType.POUR, JobType.TANK_COLLECT, JobType.TANK_DELIVER, JobType.TANK_RECLAIM),
                where(JobType::carriesFluid));
    }

    @Test
    void onlyDeliverCarriesARequestAndWaits() {
        Set<JobType> serving = EnumSet.of(JobType.RETRIEVE, JobType.SUPPLY, JobType.FILL, JobType.POUR,
                JobType.TANK_DELIVER);
        assertEquals(serving, where(JobType::mayCarryRequestId));
        assertEquals(serving, where(JobType::waitsAtAFullTarget));
        assertFalse(JobType.TANK_COLLECT.mayCarryRequestId());
        assertFalse(JobType.TANK_RECLAIM.waitsAtAFullTarget());
    }

    @Test
    void tankTypesBringNoItemsIn() {
        assertEquals(EnumSet.of(JobType.STORE, JobType.COLLECT), where(JobType::bringsItemsIn));
    }

    @Test
    void namesRoundTripAndUnknownIsEmpty() {
        for (JobType type : JobType.values())
            assertEquals(Optional.of(type), JobType.byName(type.name()));
        assertEquals(Optional.empty(), JobType.byName("TANK_FOO"));
        assertEquals(Optional.empty(), JobType.byName(null));
    }
}
