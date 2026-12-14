package com.daniel.sentinel.diagnosis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static com.daniel.sentinel.diagnosis.SlowdownTracker.Event.ACTIVE;
import static com.daniel.sentinel.diagnosis.SlowdownTracker.Event.ENDED;
import static com.daniel.sentinel.diagnosis.SlowdownTracker.Event.NONE;
import static com.daniel.sentinel.diagnosis.SlowdownTracker.Event.STARTED;
import static org.assertj.core.api.Assertions.assertThat;

class SlowdownTrackerTest {

    private static final Instant START = Instant.parse("2026-12-11T19:54:09Z");

    private SlowdownTracker tracker;

    @BeforeEach
    void setUp() {
        tracker = new SlowdownTracker(Duration.ofMinutes(3));
    }

    private static Instant after(int seconds) {
        return START.plusSeconds(seconds);
    }

    @Test
    void normalQueriesAreNotASlowdown() {
        assertThat(tracker.onTick(START, Problem.LEAK)).isEqualTo(NONE);
    }

    @Test
    void slowForLessThanTheTimeLimitIsNotReportedYet() {
        tracker.onTick(after(0), Problem.SLOW_QUERIES);

        assertThat(tracker.onTick(after(150), Problem.SLOW_QUERIES)).isEqualTo(NONE);
    }

    @Test
    void slowForTheTimeLimitStartsASlowdownOnce() {
        tracker.onTick(after(0), Problem.SLOW_QUERIES);

        assertThat(tracker.onTick(after(180), Problem.SLOW_QUERIES)).isEqualTo(STARTED);
        assertThat(tracker.onTick(after(210), Problem.SLOW_QUERIES)).isEqualTo(ACTIVE);
    }

    @Test
    void aNormalTickBeforeTheTimeLimitStartsTheCountAgain() {
        tracker.onTick(after(0), Problem.SLOW_QUERIES);
        tracker.onTick(after(120), Problem.LEAK);
        tracker.onTick(after(150), Problem.SLOW_QUERIES);

        assertThat(tracker.onTick(after(180), Problem.SLOW_QUERIES)).isEqualTo(NONE);
        assertThat(tracker.onTick(after(330), Problem.SLOW_QUERIES)).isEqualTo(STARTED);
    }

    @Test
    void aNormalTickEndsAReportedSlowdown() {
        tracker.onTick(after(0), Problem.SLOW_QUERIES);
        tracker.onTick(after(180), Problem.SLOW_QUERIES);

        assertThat(tracker.onTick(after(210), Problem.LEAK)).isEqualTo(ENDED);
        assertThat(tracker.onTick(after(240), Problem.LEAK)).isEqualTo(NONE);
    }

    @Test
    void missingDataNeitherStartsNorEndsASlowdown() {
        tracker.onTick(after(0), Problem.SLOW_QUERIES);
        tracker.onTick(after(180), Problem.SLOW_QUERIES);

        assertThat(tracker.onTick(after(210), Problem.UNKNOWN)).isEqualTo(ACTIVE);
        assertThat(new SlowdownTracker(Duration.ofMinutes(3)).onTick(START, Problem.UNKNOWN)).isEqualTo(NONE);
    }

    @Test
    void queriesCountAsSlowOnlyWhileASlowdownIsReported() {
        assertThat(tracker.isSlow()).isFalse();
        tracker.onTick(after(0), Problem.SLOW_QUERIES);
        assertThat(tracker.isSlow()).isFalse();

        tracker.onTick(after(180), Problem.SLOW_QUERIES);
        assertThat(tracker.isSlow()).isTrue();

        tracker.onTick(after(210), Problem.LEAK);
        assertThat(tracker.isSlow()).isFalse();
    }

    @Test
    void missingDataDoesNotResetTheCount() {
        tracker.onTick(after(0), Problem.SLOW_QUERIES);
        tracker.onTick(after(90), Problem.UNKNOWN);

        assertThat(tracker.onTick(after(180), Problem.SLOW_QUERIES)).isEqualTo(STARTED);
    }
}
