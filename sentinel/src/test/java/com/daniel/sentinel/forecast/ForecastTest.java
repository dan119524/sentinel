package com.daniel.sentinel.forecast;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ForecastTest {

    @Test
    void aRisingPoolGivesTheMinutesUntilItIsFull() {
        assertThat(Forecast.minutesLeft(6, 10, 0.5)).hasValueCloseTo(8.0, within(1e-9));
    }

    @Test
    void aFlatPoolIsStable() {
        assertThat(Forecast.minutesLeft(6, 10, 0)).isEmpty();
    }

    @Test
    void aFallingPoolIsStable() {
        assertThat(Forecast.minutesLeft(6, 10, -0.1)).isEmpty();
    }

    @Test
    void aFullPoolHasNoMinutesLeft() {
        assertThat(Forecast.minutesLeft(10, 10, 0.5)).hasValueCloseTo(0.0, within(1e-9));
    }
}
