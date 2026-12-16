package com.daniel.sentinel.forecast;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ForecastTest {

    private static final Duration NO_LAG = Duration.ZERO;
    private static final Duration TWO_MINUTES = Duration.ofMinutes(2);

    @Test
    void aRisingPoolGivesTheMinutesUntilItIsFull() {
        assertThat(Forecast.minutesLeft(6, 10, 0.5, NO_LAG)).hasValueCloseTo(8.0, within(1e-9));
    }

    @Test
    void theLowPointLagIsTakenOffTheMinutesLeft() {
        assertThat(Forecast.minutesLeft(6, 10, 0.5, TWO_MINUTES)).hasValueCloseTo(6.0, within(1e-9));
    }

    @Test
    void minutesLeftNeverGoBelowZero() {
        assertThat(Forecast.minutesLeft(9.5, 10, 0.5, TWO_MINUTES)).hasValueCloseTo(0.0, within(1e-9));
    }

    @Test
    void aFlatPoolIsStable() {
        assertThat(Forecast.minutesLeft(6, 10, 0, TWO_MINUTES)).isEmpty();
    }

    @Test
    void aFallingPoolIsStable() {
        assertThat(Forecast.minutesLeft(6, 10, -0.1, TWO_MINUTES)).isEmpty();
    }

    @Test
    void aFullPoolHasNoMinutesLeft() {
        assertThat(Forecast.minutesLeft(10, 10, 0.5, NO_LAG)).hasValueCloseTo(0.0, within(1e-9));
    }

    @Test
    void whileQueriesAreSlowTheQueueGetsAFifthMoreTimeThanTheFullPool() {
        assertThat(Forecast.slowQueryMinutesLeft(6, 10, 0.5)).hasValueCloseTo(9.6, within(1e-9));
    }

    @Test
    void aFlatSlowPoolIsStable() {
        assertThat(Forecast.slowQueryMinutesLeft(6, 10, 0)).isEmpty();
    }
}
