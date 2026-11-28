package com.aiassistant.learning.common.util;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class Sm2SchedulerTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 10, 0);

    @Test
    void goodRatingsFollowClassicSm2ProgressionAndReachMastered() {
        Sm2Scheduler.State state = new Sm2Scheduler.State(Sm2Scheduler.DEFAULT_EASE_FACTOR, 0, 0, 0);

        Sm2Scheduler.ScheduleResult r1 = Sm2Scheduler.schedule(state, 3, NOW);
        assertEquals(1, r1.intervalDays());
        assertEquals(1, r1.repetitions());
        assertEquals(0, r1.lapses());
        assertEquals(NOW.plusDays(1), r1.nextReviewAt());
        assertEquals("ACTIVE", r1.status());

        Sm2Scheduler.ScheduleResult r2 = Sm2Scheduler.schedule(
                new Sm2Scheduler.State(r1.easeFactor(), r1.intervalDays(), r1.repetitions(), r1.lapses()), 3, NOW);
        assertEquals(6, r2.intervalDays());
        assertEquals(2, r2.repetitions());

        Sm2Scheduler.ScheduleResult r3 = Sm2Scheduler.schedule(
                new Sm2Scheduler.State(r2.easeFactor(), r2.intervalDays(), r2.repetitions(), r2.lapses()), 3, NOW);
        assertTrue(r3.intervalDays() >= 14);
        assertEquals(3, r3.repetitions());

        Sm2Scheduler.ScheduleResult r4 = Sm2Scheduler.schedule(
                new Sm2Scheduler.State(r3.easeFactor(), r3.intervalDays(), r3.repetitions(), r3.lapses()), 3, NOW);
        Sm2Scheduler.ScheduleResult r5 = Sm2Scheduler.schedule(
                new Sm2Scheduler.State(r4.easeFactor(), r4.intervalDays(), r4.repetitions(), r4.lapses()), 3, NOW);
        assertEquals(5, r5.repetitions());
        assertTrue(r5.intervalDays() >= 21);
        assertEquals("MASTERED", r5.status());
    }

    @Test
    void againRatingResetsRepetitionsIncrementsLapsesAndClampsEaseFactor() {
        Sm2Scheduler.State lowEfState = new Sm2Scheduler.State(new BigDecimal("1.35"), 15, 4, 2);
        Sm2Scheduler.ScheduleResult result = Sm2Scheduler.schedule(lowEfState, 1, NOW);

        assertEquals(0, result.intervalDays());
        assertEquals(0, result.repetitions());
        assertEquals(3, result.lapses());
        assertEquals(NOW.plusMinutes(10), result.nextReviewAt());
        assertEquals(Sm2Scheduler.MIN_EASE_FACTOR, result.easeFactor());
        assertEquals("ACTIVE", result.status());
    }

    @Test
    void easyRatingAcceleratesIntervalAndIncreasesEaseFactor() {
        Sm2Scheduler.State initial = new Sm2Scheduler.State(Sm2Scheduler.DEFAULT_EASE_FACTOR, 0, 0, 0);
        Sm2Scheduler.ScheduleResult result = Sm2Scheduler.schedule(initial, 4, NOW);

        assertEquals(4, result.intervalDays());
        assertEquals(1, result.repetitions());
        assertTrue(result.easeFactor().compareTo(Sm2Scheduler.DEFAULT_EASE_FACTOR) > 0);
    }

    @Test
    void retentionDecaysOverElapsedTime() {
        int fresh = Sm2Scheduler.estimateRetentionPercent(6, 2, NOW, NOW, NOW);
        int afterThreeDays = Sm2Scheduler.estimateRetentionPercent(6, 2, NOW, NOW, NOW.plusDays(3));
        int afterTwentyDays = Sm2Scheduler.estimateRetentionPercent(6, 2, NOW, NOW, NOW.plusDays(20));

        assertEquals(100, fresh);
        assertTrue(afterThreeDays < fresh && afterThreeDays > afterTwentyDays);
        assertTrue(afterTwentyDays >= 5);
    }

    @Test
    void rejectsOutOfRangeRating() {
        assertThrows(IllegalArgumentException.class, () -> Sm2Scheduler.schedule(null, 0, NOW));
        assertThrows(IllegalArgumentException.class, () -> Sm2Scheduler.schedule(null, 5, NOW));
    }
}
