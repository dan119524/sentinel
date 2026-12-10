package com.daniel.sentinel.scoring;

import com.daniel.sentinel.storage.Outcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ScoringTest {

    private static final Instant MADE_AT = Instant.parse("2026-12-09T10:00:00Z");
    private static final Instant PREDICTED = MADE_AT.plusSeconds(600);

    private static Optional<Outcome> failedAfter(long seconds) {
        return Scoring.score(MADE_AT, PREDICTED, Optional.of(MADE_AT.plusSeconds(seconds)), MADE_AT.plusSeconds(seconds));
    }

    @Test
    void aFailureNearThePredictedTimeIsCorrect() {
        assertThat(failedAfter(540)).contains(Outcome.CORRECT);
    }

    @Test
    void theEdgesOfTheTwentyFivePercentWindowAreCorrect() {
        assertThat(failedAfter(450)).contains(Outcome.CORRECT);
        assertThat(failedAfter(750)).contains(Outcome.CORRECT);
    }

    @Test
    void justOutsideTheWindowIsInaccurate() {
        assertThat(failedAfter(449)).contains(Outcome.INACCURATE);
        assertThat(failedAfter(751)).contains(Outcome.INACCURATE);
    }

    @Test
    void aFailureUpToTwiceThePredictedTimeIsInaccurate() {
        assertThat(failedAfter(1200)).contains(Outcome.INACCURATE);
    }

    @Test
    void aFailureLessThanASixthOfTheWindowAfterTheWarningIsMissed() {
        assertThat(failedAfter(99)).contains(Outcome.MISSED);
        assertThat(failedAfter(0)).contains(Outcome.MISSED);
    }

    @Test
    void exactlyASixthOfTheWindowIsNotMissed() {
        assertThat(failedAfter(100)).contains(Outcome.INACCURATE);
    }

    @Test
    void noFailureYetBeforeTheDeadlineIsUndecided() {
        assertThat(Scoring.score(MADE_AT, PREDICTED, Optional.empty(), MADE_AT.plusSeconds(1199))).isEmpty();
    }

    @Test
    void noFailureByTwiceThePredictedTimeIsAFalseAlarm() {
        assertThat(Scoring.score(MADE_AT, PREDICTED, Optional.empty(), MADE_AT.plusSeconds(1200)))
                .contains(Outcome.FALSE_ALARM);
    }

    @Test
    void aWarningWithNoTimeLeftIsMissedNotAFalseAlarm() {
        assertThat(Scoring.score(MADE_AT, MADE_AT, Optional.empty(), MADE_AT.plusSeconds(30)))
                .contains(Outcome.MISSED);
        assertThat(Scoring.score(MADE_AT, MADE_AT, Optional.of(MADE_AT), MADE_AT))
                .contains(Outcome.MISSED);
    }

    @Test
    void yesterdaysLeakTestIsCorrect() {
        Instant madeAt = Instant.parse("2026-12-08T23:56:17.114Z");
        Instant predicted = Instant.parse("2026-12-09T00:05:57.965Z");
        Instant failure = Instant.parse("2026-12-09T00:04:34Z");

        assertThat(Scoring.score(madeAt, predicted, Optional.of(failure), failure)).contains(Outcome.CORRECT);
    }
}
