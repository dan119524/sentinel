package com.daniel.sentinel.forecast;

import com.daniel.sentinel.forecast.WarningTracker.Event;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;

class WarningTrackerTest {

    private static final OptionalDouble SOON = OptionalDouble.of(8);
    private static final OptionalDouble LATER = OptionalDouble.of(15);
    private static final OptionalDouble STABLE = OptionalDouble.empty();

    private WarningTracker tracker;

    @BeforeEach
    void setUp() {
        tracker = new WarningTracker(Duration.ofMinutes(10));
    }

    @Test
    void noWarningWhileFailureIsFarAway() {
        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.NONE);
        assertThat(tracker.onForecast(STABLE)).isEqualTo(Event.NONE);
    }

    @Test
    void warnsOnceThenStaysActive() {
        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.STARTED);
        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.ACTIVE);
        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.ACTIVE);
    }

    @Test
    void exactlyTheThresholdCountsAsAWarning() {
        assertThat(tracker.onForecast(OptionalDouble.of(10))).isEqualTo(Event.STARTED);
    }

    @Test
    void staysActiveForTwoClearTicksAndClearsOnTheThird() {
        tracker.onForecast(SOON);

        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.CLEARING);
        assertThat(tracker.clearTicks()).isEqualTo(1);
        assertThat(tracker.onForecast(STABLE)).isEqualTo(Event.CLEARING);
        assertThat(tracker.clearTicks()).isEqualTo(2);
        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.CLEARED);
    }

    @Test
    void aWarningTickResetsTheClearCount() {
        tracker.onForecast(SOON);
        tracker.onForecast(LATER);
        tracker.onForecast(LATER);

        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.ACTIVE);
        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.CLEARING);
        assertThat(tracker.clearTicks()).isEqualTo(1);
    }

    @Test
    void aResumedWarningDoesNotWarnAgain() {
        tracker.resume();

        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.ACTIVE);
    }

    @Test
    void aScoredWarningIsNotRaisedAgainWhileTheFailureGoesOn() {
        tracker.onForecast(SOON);
        tracker.end();

        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.HELD);
        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.HELD);
    }

    @Test
    void aScoredWarningRearmsAfterThreeClearTicks() {
        tracker.onForecast(SOON);
        tracker.end();
        tracker.onForecast(SOON);

        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.HELD);
        assertThat(tracker.onForecast(STABLE)).isEqualTo(Event.HELD);
        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.NONE);
        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.STARTED);
    }

    @Test
    void aBadForecastWhileHeldRestartsTheClearCount() {
        tracker.onForecast(SOON);
        tracker.end();
        tracker.onForecast(LATER);
        tracker.onForecast(LATER);
        tracker.onForecast(SOON);

        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.HELD);
        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.HELD);
        assertThat(tracker.onForecast(LATER)).isEqualTo(Event.NONE);
    }

    @Test
    void warnsAgainAfterClearing() {
        tracker.onForecast(SOON);
        tracker.onForecast(LATER);
        tracker.onForecast(LATER);
        tracker.onForecast(LATER);

        assertThat(tracker.onForecast(SOON)).isEqualTo(Event.STARTED);
    }
}
